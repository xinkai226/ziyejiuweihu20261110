package com.ziyete.jiuwei.skill;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.link.Downed;
import com.ziyete.jiuwei.link.LinkState;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.Optional;

/**
 * 九尾链接形态的技能实现（全部跑在服务端）。
 */
public final class JiuweiSkills {

    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();

    /** 天气模式：0 晴 1 雨 2 雷雨 3 下雪 */
    public static int weatherMode = 0;
    public static long snowUntilGameTime = -1L;

    public static final String[] WEATHER_NAMES = {"晴天", "雨天", "雷雨天", "下雪"};

    private JiuweiSkills() {}

    /** 天罚：对视线里的目标落雷；放出去之后天气自动转下一档 */
    public static void castSmite(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        int mode = advanceWeather(level);
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        Vec3 end = eye.add(look.scale(48.0D));

        AABB search = player.getBoundingBox().expandTowards(look.scale(48.0D)).inflate(3.0D);
        Optional<LivingEntity> found = level.getEntitiesOfClass(LivingEntity.class, search,
                        e -> e != player && e.isAlive()
                                && !(e instanceof com.ziyete.jiuwei.entity.JiuweiFoxEntity fox
                                        && player.getUUID().equals(fox.getOwnerUUID())))
                .stream()
                .filter(e -> e.getBoundingBox().inflate(0.6D).clip(eye, end).isPresent())
                .min(Comparator.comparingDouble(e -> e.distanceToSqr(player)));

        if (found.isEmpty()) {
            if (Boolean.getBoolean("jiuwei.autotest")) {
                LOGGER.info("[自测] 天罚：视线内没有目标");
            }
            player.displayClientMessage(Component.literal("天罚：视线内没有目标（天气转为" + WEATHER_NAMES[mode] + "）")
                    .withStyle(ChatFormatting.GRAY), true);
            return;
        }
        LivingEntity target = found.get();
        if (Boolean.getBoolean("jiuwei.autotest")) {
            LOGGER.info("[自测] 天罚命中：{} 距离 {} 格", target.getName().getString(),
                    String.format("%.1f", Math.sqrt(target.distanceToSqr(player))));
        }

        LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(level);
        if (bolt != null) {
            bolt.moveTo(target.position());
            bolt.setVisualOnly(true);
            level.addFreshEntity(bolt);
        }
        target.hurt(level.damageSources().lightningBolt(), 24.0F);
        target.setSecondsOnFire(4);
        target.addEffect(new MobEffectInstance(JiuweiMod.PARALYSIS.get(), 100, 0), player);
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, target.getX(), target.getY() + 1.0D, target.getZ(),
                60, 0.6D, 1.0D, 0.6D, 0.2D);
        level.playSound(null, target.blockPosition(), SoundEvents.LIGHTNING_BOLT_THUNDER,
                SoundSource.PLAYERS, 1.0F, 1.0F);
        player.displayClientMessage(Component.literal("天罚降临 · 天气转为" + WEATHER_NAMES[mode])
                .withStyle(ChatFormatting.AQUA), true);
    }

    /** 发射冰弹 */
    public static void castIceShard(ServerPlayer player, int element) {
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }
        var shard = new com.ziyete.jiuwei.entity.IceShardEntity(level, player, element);
        shard.setPos(player.getX(), player.getEyeY() - 0.15D, player.getZ());
        Vec3 look = player.getLookAngle();
        shard.shoot(look.x * 2.0D, look.y * 2.0D + 0.05D, look.z * 2.0D, 1.6F, 1.0F);
        level.addFreshEntity(shard);
        level.playSound(null, player.blockPosition(), SoundEvents.SNOWBALL_THROW,
                SoundSource.PLAYERS, 1.0F, 1.2F);
        if (Boolean.getBoolean("jiuwei.autotest")) {
            LOGGER.info("[自测] 冰弹发射，属性={}", LinkState.ELEMENT_NAMES[element]);
        }
        player.displayClientMessage(Component.literal("冰弹 · " + LinkState.ELEMENT_NAMES[element])
                .withStyle(ChatFormatting.AQUA), true);
    }

    /** 切换天气 */
    public static void castWeather(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        int mode = advanceWeather(level);
        level.playSound(null, player.blockPosition(), SoundEvents.AMBIENT_CAVE.get(),
                SoundSource.PLAYERS, 0.8F, 1.0F);
        player.displayClientMessage(Component.literal("天气转换：" + WEATHER_NAMES[mode])
                .withStyle(ChatFormatting.AQUA), false);
    }

    /** 天气转下一档（晴 → 雨 → 雷雨 → 雪），返回新档位；天罚和 X 键共用 */
    private static int advanceWeather(ServerLevel level) {
        weatherMode = (weatherMode + 1) % 4;
        switch (weatherMode) {
            case 0 -> {
                level.setWeatherParameters(6000, 0, false, false);
                snowUntilGameTime = -1L;
            }
            case 1 -> {
                level.setWeatherParameters(0, 6000, true, false);
                snowUntilGameTime = -1L;
            }
            case 2 -> {
                level.setWeatherParameters(0, 6000, true, true);
                snowUntilGameTime = -1L;
            }
            default -> {
                level.setWeatherParameters(0, 6000, true, false);
                snowUntilGameTime = level.getGameTime() + 6000L;
            }
        }
        return weatherMode;
    }

    /** 开始吟唱复活 */
    public static void startChant(ServerPlayer player) {
        CompoundTag data = player.getPersistentData();
        if (data.getInt(LinkState.TAG_CHANT) > 0) {
            player.displayClientMessage(Component.literal("吟唱中……"), true);
            return;
        }
        data.putInt(LinkState.TAG_CHANT, 100);
        player.displayClientMessage(Component.literal("开始吟唱复活（5 秒）").withStyle(ChatFormatting.LIGHT_PURPLE), true);
    }

    /** 每 tick 的服务端驱动：吟唱进度、下雪粒子 */
    public static void tick(ServerLevel level) {
        // 下雪
        if (snowUntilGameTime > 0 && level.getGameTime() > snowUntilGameTime) {
            snowUntilGameTime = -1L;
        }
        if (snowUntilGameTime > 0 && level.getGameTime() % 4 == 0) {
            for (ServerPlayer player : level.players()) {
                level.sendParticles(ParticleTypes.SNOWFLAKE,
                        player.getX() + (level.random.nextDouble() - 0.5D) * 16.0D,
                        player.getY() + 8.0D + level.random.nextDouble() * 4.0D,
                        player.getZ() + (level.random.nextDouble() - 0.5D) * 16.0D,
                        6, 0.2D, 0.2D, 0.2D, 0.02D);
            }
        }

        // 吟唱
        for (ServerPlayer player : level.players()) {
            CompoundTag data = player.getPersistentData();
            int chant = data.getInt(LinkState.TAG_CHANT);
            if (chant <= 0) {
                continue;
            }
            if (!LinkState.isLinked(player)) {
                data.remove(LinkState.TAG_CHANT);
                continue;
            }
            chant--;
            data.putInt(LinkState.TAG_CHANT, chant);
            if (chant % 20 == 0 && chant > 0) {
                player.displayClientMessage(Component.literal("吟唱复活 " + (chant / 20) + " 秒")
                        .withStyle(ChatFormatting.LIGHT_PURPLE), true);
            }
            if (chant <= 0) {
                // 吟唱完成：只补满自身血量 + 救同队队友，不再给"下次致命伤原地复活"的锚点
                player.setHealth(player.getMaxHealth());
                // 统一加一条：补 2 格护甲板（每格 150 点，溢出按上限截断）
                int plates = com.ziyete.jiuwei.link.ArmorPlates.getCurrent(player);
                int cap = com.ziyete.jiuwei.link.ArmorPlates.getMax(player)
                        * com.ziyete.jiuwei.link.ArmorPlates.PER_PLATE;
                com.ziyete.jiuwei.link.ArmorPlates.setCurrent(player,
                        Math.min(cap, plates + 2 * com.ziyete.jiuwei.link.ArmorPlates.PER_PLATE));
                int mates = 0;
                net.minecraft.world.scores.PlayerTeam myTeam = com.ziyete.jiuwei.link.SquadTeams.teamOf(player);
                for (ServerPlayer other : level.getServer().getPlayerList().getPlayers()) {
                    if (other != player && other.level() == level && Downed.isDowned(other)
                            && other.distanceTo(player) <= Downed.FOX_REVIVE_RANGE
                            && myTeam != null
                            && com.ziyete.jiuwei.link.SquadTeams.teamOf(other) == myTeam) {
                        Downed.revive(other, 0.5F);
                        mates++;
                        other.displayClientMessage(Component.literal(
                                        player.getName().getString() + " 的吟唱把你拉了起来")
                                .withStyle(ChatFormatting.GOLD), false);
                    }
                }
                if (mates > 0) {
                    com.mojang.logging.LogUtils.getLogger().info(
                            "[吟唱] {} 的吟唱拉起 {} 名倒地队友（100 格内）", player.getName().getString(), mates);
                    player.displayClientMessage(Component.literal("吟唱感召：拉起 " + mates + " 名倒地队友（100 格内）")
                            .withStyle(ChatFormatting.AQUA), false);
                }
                level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING,
                        player.getX(), player.getY() + 1.0D, player.getZ(), 80, 0.6D, 1.0D, 0.6D, 0.3D);
                level.playSound(null, player.blockPosition(), SoundEvents.BEACON_ACTIVATE,
                        SoundSource.PLAYERS, 1.0F, 1.2F);
                player.displayClientMessage(Component.literal("吟唱完成 —— 血量已补满，护甲板 +2 格")
                        .withStyle(ChatFormatting.GOLD), false);
            }
        }
    }

    /** 致命伤时尝试用锚点复活，成功返回 true */
    public static boolean tryRevive(ServerPlayer player) {
        if (!LinkState.isLinked(player) || !LinkState.hasReviveAnchor(player)) {
            return false;
        }
        CompoundTag data = player.getPersistentData();
        double x = data.getDouble(LinkState.TAG_REVIVE_X);
        double y = data.getDouble(LinkState.TAG_REVIVE_Y);
        double z = data.getDouble(LinkState.TAG_REVIVE_Z);
        String dim = data.getString(LinkState.TAG_REVIVE_DIM);
        LinkState.consumeReviveAnchor(player);

        ServerLevel level = player.serverLevel();
        if (dim.equals(level.dimension().location().toString())) {
            player.teleportTo(x, y, z);
        }
        player.setHealth(player.getMaxHealth());
        player.invulnerableTime = 60;
        player.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 200, 2, true, true, true));
        player.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 200, 2, true, true, true));
        level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING,
                player.getX(), player.getY() + 1.0D, player.getZ(), 100, 0.8D, 1.2D, 0.8D, 0.3D);
        level.playSound(null, player.blockPosition(), SoundEvents.TOTEM_USE, SoundSource.PLAYERS, 1.5F, 1.0F);
        player.displayClientMessage(Component.literal("复活吟唱生效，你从死亡边缘被拉回来了")
                .withStyle(ChatFormatting.GOLD), false);
        return true;
    }
}
