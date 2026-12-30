package com.ziyete.jiuwei.skill;

import com.ziyete.jiuwei.link.ArmorPlates;
import com.ziyete.jiuwei.link.SquadTeams;
import com.ziyete.jiuwei.link.TrueDamage;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 两条区域技能的运行时（服务端）。
 *
 * 暴风雪·域（冰）：半径 110 / 35 秒
 *   - 圈内敌对玩家每秒 +3 冷冻值（水里 ×2），3 格内热源按距离倒扣
 *   - 冷冻值 ≥10% 起每 3 秒结算一次：10% 起跳、+1%/3s；≥20% 改 +2%/3s；≥50% 改 +5%/3s；封顶 33%
 *   - 伤害先扣护甲板（ArmorPlates），护甲归零后才掉血；装备耐久不动
 *   - 施放后第 5 秒（100 tick）把那一瞬间圈内敌对玩家护甲值直接归 0（每次施放只清一次）
 *   - 敌对生物：冻住 3 秒后直接死；不满 3 秒就离开的改吃 50% 最大生命
 *   - 友军免疫，非链接态额外给滑铲距离加成
 *
 * 雷爆区（紫）：半径 110 / 30 秒
 *   - 每 2 秒最多 1 发落雷，同一目标 5 秒内不重复
 *   - 落点固定（选点后 0.5 秒劈下，跑开就躲掉），不加预警圈
 *   - 敌对生物 100% 真伤 + 点燃 4 秒（Boss 类封 50%）；敌对玩家 20% 生命（先扣护甲板）+ 点燃 4 秒
 *   - 友军头顶不落雷；施放时给同队同维度 110 格内所有人补 Q/E 储存、X 充满并 +1 储存、冷却清零（自己只充 X）
 */
public final class AreaZones {

    public static final int TYPE_BLIZZARD = 0;
    public static final int TYPE_THUNDER = 1;

    /** 半径 110 格 */
    public static final double RADIUS = 110.0D;
    public static final int BLIZZARD_TICKS = 35 * 20;
    public static final int THUNDER_TICKS = 30 * 20;

    /** 冻伤结算间隔：3 秒一跳 */
    public static final int DMG_INTERVAL = 60;
    /** 首跳 10%，封顶 33%（450 护甲 = 3 下扣完 / 100 血 = 3 下扣完） */
    public static final float DMG_START = 0.10F;
    public static final float DMG_CAP = 0.33F;
    /** 冷冻值：满 100，每秒 +3（水里 ×2） */
    public static final float FROST_FULL = 100.0F;
    public static final float FROST_PER_SEC = 3.0F;
    /** 进入伤害阶段的门槛：冷冻值 ≥10% */
    public static final float FROST_GATE = 10.0F;
    /** 施放后第 5 秒碎甲 */
    public static final int ARMOR_BREAK_AT = 100;
    /** 敌对生物：冻住 3 秒后死 */
    public static final int MOB_FREEZE_SECONDS = 3;

    /** 落雷节奏：每 2 秒最多 1 发，同目标 5 秒内不重复，选点后 0.5 秒落地 */
    public static final int THUNDER_INTERVAL = 40;
    public static final int THUNDER_DELAY = 10;
    public static final int THUNDER_NO_REPEAT = 100;
    public static final double THUNDER_R = 3.0D;
    /** 玩家落雷：20% 最大生命；生物：100%（Boss 封 50%） */
    public static final float THUNDER_PLAYER_PCT = 0.20F;

    /** 热源半径：每个 3 格 */
    public static final int HEAT_RADIUS = 3;

    private static final String TAG_FROST = "jiuwei:frost";
    private static final String TAG_ACC = "jiuwei:frost_acc";
    private static final String TAG_OUT = "jiuwei:frost_out";
    private static final String TAG_SLIDE = "jiuwei:blizzard_slide_until";
    private static final String TAG_OLD_NOAI = "jiuwei:area_old_noai";
    /** 上一次冻伤结算的 tick：两圈重叠时同一跳不重复扣血 */
    private static final String TAG_LAST_HIT = "jiuwei:frost_hit";

    private AreaZones() {}

    /** 一个正在生效的区域 */
    private static final class Zone {
        final ServerLevel level;
        final int type;
        final Vec3 center;
        final long start;
        final long end;
        final UUID owner;
        final String ownerName;
        boolean armorBroken;
        /** 敌对生物的冻结计时（秒），离开就按 50% 结算并移除 */
        final Map<UUID, Integer> freeze = new HashMap<>();
        /** 上次落雷的时间（同目标 5 秒内不重复） */
        final Map<UUID, Long> struck = new HashMap<>();

        Zone(ServerLevel level, int type, Vec3 center, long start, long end, UUID owner, String ownerName) {
            this.level = level;
            this.type = type;
            this.center = center;
            this.start = start;
            this.end = end;
            this.owner = owner;
            this.ownerName = ownerName;
        }

        boolean contains(Entity e) {
            return e.level() == level && e.position().distanceToSqr(center) <= RADIUS * RADIUS;
        }
    }

    /** 待落地的雷（落点已锁定，到点才劈） */
    private static final class Strike {
        final Zone zone;
        final Vec3 point;
        final long due;

        Strike(Zone zone, Vec3 point, long due) {
            this.zone = zone;
            this.point = point;
            this.due = due;
        }
    }

    private static final List<Zone> ZONES = new ArrayList<>();
    private static final List<Strike> STRIKES = new ArrayList<>();

    // ------------------------------------------------------------------ 施放

    /** 冰九尾：暴风雪（区域版） */
    public static boolean castBlizzard(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        Vec3 center = player.position();
        long now = level.getGameTime();
        Zone zone = new Zone(level, TYPE_BLIZZARD, center, now, now + BLIZZARD_TICKS,
                player.getUUID(), player.getName().getString());
        ZONES.add(zone);
        // 视觉：脚下的雪环 + 一声闷响
        ring(level, center, 12.0D, 3);
        level.sendParticles(ParticleTypes.SNOWFLAKE, center.x, center.y + 1.0D, center.z,
                120, 14.0D, 1.5D, 14.0D, 0.15D);
        level.playSound(null, player.blockPosition(), SoundEvents.POWDER_SNOW_BREAK,
                SoundSource.PLAYERS, 1.6F, 0.6F);
        player.displayClientMessage(Component.literal("暴风雪 · 半径 110 格 · 持续 35 秒")
                .withStyle(ChatFormatting.AQUA), true);
        return true;
    }

    /** 紫夜：雷爆区 */
    public static boolean castThunderZone(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        Vec3 center = player.position();
        long now = level.getGameTime();
        Zone zone = new Zone(level, TYPE_THUNDER, center, now, now + THUNDER_TICKS,
                player.getUUID(), player.getName().getString());
        ZONES.add(zone);
        ring(level, center, 12.0D, 3);
        level.playSound(null, player.blockPosition(), SoundEvents.LIGHTNING_BOLT_THUNDER,
                SoundSource.PLAYERS, 1.4F, 0.8F);
        player.displayClientMessage(Component.literal("雷爆区 · 半径 110 格 · 持续 30 秒")
                .withStyle(ChatFormatting.LIGHT_PURPLE), true);
        chargeAllies(level, player, center);
        return true;
    }

    /** 友军充能：同队同维度且 110 格内，全部 Q/E 补满储存 + 清冷却，X 能量充满并 +1 储存；自己只充 X */
    private static void chargeAllies(ServerLevel level, ServerPlayer caster, Vec3 center) {
        int n = 0;
        java.util.List<ServerPlayer> mates = new ArrayList<>();
        mates.add(caster);
        for (ServerPlayer other : level.players()) {
            if (other == caster) {
                continue;
            }
            if (!SquadTeams.isAlly(caster, other)) {
                continue;
            }
            if (other.position().distanceToSqr(center) > RADIUS * RADIUS) {
                continue;
            }
            mates.add(other);
        }
        for (ServerPlayer p : mates) {
            SkillKit.areaCharge(p, p == caster);
            if (p != caster) {
                p.displayClientMessage(Component.literal("雷爆充能 · 技能已补满")
                        .withStyle(ChatFormatting.LIGHT_PURPLE), true);
                n++;
            }
        }
        if (n > 0) {
            caster.displayClientMessage(Component.literal("雷爆充能 · 给 " + n + " 名队友补了技能")
                    .withStyle(ChatFormatting.AQUA), true);
        }
    }

    // ------------------------------------------------------------------ 每 tick 驱动

    public static void tick(ServerLevel level) {
        long now = level.getGameTime();
        Iterator<Zone> it = ZONES.iterator();
        while (it.hasNext()) {
            Zone z = it.next();
            if (z.level != level) {
                continue;
            }
            if (now > z.end) {
                finish(z);
                it.remove();
                continue;
            }
            tickZone(z, now);
        }
        // 落雷结算（落点固定，跑开就空）
        if (!STRIKES.isEmpty()) {
            Iterator<Strike> si = STRIKES.iterator();
            while (si.hasNext()) {
                Strike s = si.next();
                if (s.zone.level != level) {
                    continue;
                }
                if (now >= s.due) {
                    si.remove();
                    land(s);
                }
            }
        }
        // 每秒一次：冷冻值全局衰减 + HUD 全量同步。
        // 之前 HUD 只在"有圈时"按圈同步、冷冻衰减也靠圈驱动，导致
        // 圈结束后冷冻条卡住、天空一直是压暗的（客户端以为还在圈里）。
        if (now % 20L == 0L) {
            for (ServerPlayer p : level.players()) {
                if (!insideAnyBlizzard(level, p)) {
                    decayOutside(p);
                }
            }
            syncHudAll(level);
        }
    }

    /** 这个玩家是否还站在某个暴风雪圈里（有圈在，冷冻值就归圈算，不衰减） */
    private static boolean insideAnyBlizzard(ServerLevel level, ServerPlayer p) {
        for (Zone z : ZONES) {
            if (z.type == TYPE_BLIZZARD && z.level == level && z.contains(p)) {
                return true;
            }
        }
        return false;
    }

    /** 每秒把每个玩家的"圈型 / 剩余秒 / 冷冻值"整体推一次（不在圈里就推 -1） */
    private static void syncHudAll(ServerLevel level) {
        for (ServerPlayer p : level.players()) {
            int type = -1;
            int sec = 0;
            for (Zone z : ZONES) {
                if (z.level == level && z.contains(p) && !allyTo(z, p)) {
                    type = z.type;
                    sec = (int) Math.max(0L, (z.end - z.level.getGameTime() + 19L) / 20L);
                    break;
                }
            }
            com.ziyete.jiuwei.network.JiuweiNetwork.sendAreaHud(p, type, sec,
                    (int) Math.round(p.getPersistentData().getFloat(TAG_FROST)));
        }
    }

    private static void tickZone(Zone z, long now) {
        long age = now - z.start;
        ServerLevel level = z.level;

        // 每秒：冷冻值 / 冻结计时 / 友军滑铲标记（HUD 统一在 tick() 里全量推，不再按圈推）
        if (age % 20L == 0L) {
            if (z.type == TYPE_BLIZZARD) {
                perSecondBlizzard(z);
            } else {
                perSecondThunder(z);
            }
        }

        if (z.type == TYPE_BLIZZARD) {
            // 每 3 秒冻伤结算
            if (age > 0 && age % DMG_INTERVAL == 0L) {
                damageTick(z);
            }
            // 第 5 秒：整圈碎甲（只清一次）
            if (!z.armorBroken && age >= ARMOR_BREAK_AT) {
                z.armorBroken = true;
                breakArmor(z);
            }
            // 雪幕：每 4 tick 在圈内玩家周围撒雪
            if (now % 4L == 0L) {
                snowAroundPlayers(z);
            }
        } else {
            // 每 2 秒最多 1 发（第一发从第 2 秒开始，不是落地即劈）
            if (age > 0 && age % THUNDER_INTERVAL == 0L) {
                pickStrike(z, now);
            }
        }
    }

    // ------------------------------------------------------------------ 暴风雪

    private static void perSecondBlizzard(Zone z) {
        ServerLevel level = z.level;
        for (ServerPlayer p : level.players()) {
            if (!z.contains(p) || !p.isAlive()) {
                continue;
            }
            if (allyTo(z, p)) {
                // 自己 / 队友：不吃冻伤、不碎甲（damageTick / breakArmor 各自判 allyTo 免疫）。
                // 0.6.48：天气照样冷 —— 冷冻值照常累积，只是不受伤，
                // 这样施法方自己站在暴风雪里，状态栏那条淡蓝冷冻条也能看见（之前恒为 0）。
                if (!com.ziyete.jiuwei.link.LinkState.isLinked(p)) {
                    p.getPersistentData().putLong(TAG_SLIDE, z.end);
                }
            }
            var data = p.getPersistentData();
            float gain = FROST_PER_SEC;
            if (p.isEyeInFluid(FluidTags.WATER) || p.isInWater()) {
                gain *= 2.0F;   // 水里翻倍
            }
            float heat = heatAt(level, p);
            float frost = data.getFloat(TAG_FROST);
            frost = Math.max(0.0F, Math.min(FROST_FULL, frost + gain - heat));
            data.putFloat(TAG_FROST, frost);
            data.putInt(TAG_OUT, 0);
        }
        // 圈外的冷冻值衰减交给 tick() 里的全局扫描，这里不再重复扣
        // 敌对生物：冻住 3 秒后死
        freezeMobs(z);
    }

    /** 圈外衰减：3 秒清空冷冻值，增量每秒 -1%（回到 10% 基线） */
    private static void decayOutside(ServerPlayer p) {
        var data = p.getPersistentData();
        float frost = data.getFloat(TAG_FROST);
        if (frost <= 0.0F && data.getFloat(TAG_ACC) <= 0.0F) {
            return;
        }
        int out = data.getInt(TAG_OUT) + 1;
        data.putInt(TAG_OUT, out);
        float acc = data.getFloat(TAG_ACC);
        data.putFloat(TAG_ACC, Math.max(0.0F, acc - 0.01F));
        if (out >= 3) {
            data.putFloat(TAG_FROST, 0.0F);
            if (out >= 6) {
                data.putFloat(TAG_ACC, 0.0F);
            }
        }
        // HUD 由同一 tick 里的 syncHudAll 统一推，这里不再单独发
    }

    /** 热源：3 格内，每个按距离倒扣（熔炉类要燃烧，火把/灯笼不算） */
    private static float heatAt(ServerLevel level, ServerPlayer p) {
        BlockPos base = p.blockPosition();
        float total = 0.0F;
        for (BlockPos pos : BlockPos.betweenClosed(base.offset(-HEAT_RADIUS, -2, -HEAT_RADIUS),
                base.offset(HEAT_RADIUS, 2, HEAT_RADIUS))) {
            BlockState st = level.getBlockState(pos);
            if (level.getFluidState(pos).is(FluidTags.LAVA)) {
                total += rate(Math.sqrt(pos.distSqr(base)));
                continue;
            }
            if (st.is(Blocks.MAGMA_BLOCK)) {
                total += rate(Math.sqrt(pos.distSqr(base)));
                continue;
            }
            if (st.is(Blocks.FIRE) || st.is(Blocks.SOUL_FIRE) || st.is(Blocks.LAVA)) {
                total += rate(Math.sqrt(pos.distSqr(base)));
                continue;
            }
            if (st.getBlock() instanceof AbstractFurnaceBlock && st.hasProperty(AbstractFurnaceBlock.LIT)
                    && st.getValue(AbstractFurnaceBlock.LIT)) {
                total += rate(Math.sqrt(pos.distSqr(base)));
                continue;
            }
            if ((st.is(Blocks.CAMPFIRE) || st.is(Blocks.SOUL_CAMPFIRE))
                    && st.hasProperty(CampfireBlock.LIT) && st.getValue(CampfireBlock.LIT)) {
                total += rate(Math.sqrt(pos.distSqr(base)));
                continue;
            }
            if (st.is(Blocks.TORCH) || st.is(Blocks.WALL_TORCH) || st.is(Blocks.LANTERN)
                    || st.is(Blocks.SOUL_LANTERN) || st.is(Blocks.SOUL_TORCH)
                    || st.is(Blocks.SOUL_WALL_TORCH)) {
                continue;   // 照明类不算热源
            }
        }
        return Math.min(8.0F, total);
    }

    private static float rate(double dist) {
        if (dist <= 1.0D) {
            return 4.0F;
        }
        if (dist <= 2.0D) {
            return 2.5F;
        }
        if (dist <= 3.0D) {
            return 1.5F;
        }
        return 0.0F;
    }

    /** 每 3 秒一跳：冷冻值 ≥10% 才掉血，先扣护甲板 */
    private static void damageTick(Zone z) {
        ServerPlayer owner = z.owner == null ? null : z.level.getServer().getPlayerList().getPlayer(z.owner);
        for (ServerPlayer p : z.level.players()) {
            if (!z.contains(p) || !p.isAlive() || allyTo(z, p)) {
                continue;
            }
            var data = p.getPersistentData();
            float frost = data.getFloat(TAG_FROST);
            if (frost < FROST_GATE) {
                continue;
            }
            // 两圈重叠时，同一个 3 秒跳只算一次（取先到的那一圈，不叠加）
            long now = z.level.getGameTime();
            if (now - data.getLong(TAG_LAST_HIT) < DMG_INTERVAL - 5L) {
                continue;
            }
            data.putLong(TAG_LAST_HIT, now);
            float acc = data.getFloat(TAG_ACC);
            float pct = Math.min(DMG_CAP, DMG_START + acc);
            float step = frost >= 50.0F ? 0.05F : (frost >= 20.0F ? 0.02F : 0.01F);
            data.putFloat(TAG_ACC, Math.min(DMG_CAP - DMG_START, acc + step));
            float amount = Math.max(1.0F, p.getMaxHealth() * pct);
            float left = ArmorPlates.absorb(p, amount);
            if (left > 0.5F) {
                p.hurt(p.damageSources().indirectMagic(owner, owner), left);
            }
            p.displayClientMessage(Component.literal("冻伤 · " + (int) Math.round(pct * 100) + "%")
                    .withStyle(ChatFormatting.AQUA), true);
        }
    }

    /** 第 5 秒整圈碎甲：那一瞬间在圈内的敌对玩家护甲值直接归 0 */
    private static void breakArmor(Zone z) {
        for (ServerPlayer p : z.level.players()) {
            if (!z.contains(p) || !p.isAlive() || allyTo(z, p)) {
                continue;
            }
            if (ArmorPlates.getCurrent(p) <= 0) {
                continue;
            }
            ArmorPlates.setCurrent(p, 0);
            p.displayClientMessage(Component.literal("护甲板被冻碎！")
                    .withStyle(ChatFormatting.RED), true);
            z.level.sendParticles(ParticleTypes.CRIT, p.getX(), p.getY() + 1.0D, p.getZ(),
                    40, 0.5D, 0.7D, 0.5D, 0.3D);
            z.level.playSound(null, p.blockPosition(), SoundEvents.SHIELD_BREAK,
                    SoundSource.PLAYERS, 1.2F, 0.7F);
        }
    }

    /** 敌对生物：冻住 3 秒就死；中途离开的按 50% 最大生命结算 */
    private static void freezeMobs(Zone z) {
        ServerLevel level = z.level;
        Set<UUID> inside = new HashSet<>();
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class,
                new AABB(z.center, z.center).inflate(RADIUS), AreaZones::isHostileMob)) {
            if (!z.contains(e)) {
                continue;
            }
            UUID id = e.getUUID();
            inside.add(id);
            int sec = z.freeze.getOrDefault(id, 0) + 1;
            if (sec >= MOB_FREEZE_SECONDS) {
                killMob(z, e);
                z.freeze.remove(id);
                restoreAi(e);
            } else {
                z.freeze.put(id, sec);
                freezeMob(e);
            }
        }
        // 中途离开圈的：按 50% 最大生命结算
        if (!z.freeze.isEmpty()) {
            Iterator<Map.Entry<UUID, Integer>> it = z.freeze.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<UUID, Integer> en = it.next();
                if (inside.contains(en.getKey())) {
                    continue;
                }
                Entity e = level.getEntities().get(en.getKey());
                it.remove();
                if (e instanceof LivingEntity living && living.isAlive()) {
                    restoreAi(living);
                    hitHalf(z, living);
                }
            }
        }
    }

    private static boolean isHostileMob(LivingEntity e) {
        return e instanceof Enemy && !e.isSpectator()
                && !(e instanceof ArmorStand)
                && !(e instanceof com.ziyete.jiuwei.entity.JiuweiFoxEntity);
    }

    private static void freezeMob(LivingEntity e) {
        e.setTicksFrozen(Math.max(e.getTicksFrozen(), 160));
        e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 200, 6, false, false, false));
        if (e instanceof Mob mob) {
            if (!mob.getPersistentData().contains(TAG_OLD_NOAI)) {
                mob.getPersistentData().putBoolean(TAG_OLD_NOAI, mob.isNoAi());
            }
            mob.setNoAi(true);
            mob.getNavigation().stop();
            mob.setTarget(null);
        }
        e.setDeltaMovement(0.0D, 0.0D, 0.0D);
    }

    private static void restoreAi(LivingEntity e) {
        if (e instanceof Mob mob && mob.getPersistentData().contains(TAG_OLD_NOAI)) {
            mob.setNoAi(mob.getPersistentData().getBoolean(TAG_OLD_NOAI));
            mob.getPersistentData().remove(TAG_OLD_NOAI);
        }
    }

    /** 冻满 3 秒：直接死（口径就是"冻住 3 秒后直接死亡"，不分 Boss） */
    private static void killMob(Zone z, LivingEntity e) {
        ServerPlayer owner = z.owner == null ? null : z.level.getServer().getPlayerList().getPlayer(z.owner);
        net.minecraft.world.damagesource.DamageSource src = z.level.damageSources().indirectMagic(owner, owner);
        TrueDamage.hardKill(e, src);
        z.level.sendParticles(ParticleTypes.SNOWFLAKE, e.getX(), e.getY() + 0.8D, e.getZ(),
                24, 0.5D, 0.6D, 0.5D, 0.1D);
    }

    private static void hitHalf(Zone z, LivingEntity e) {
        ServerPlayer owner = z.owner == null ? null : z.level.getServer().getPlayerList().getPlayer(z.owner);
        float amount = Math.max(1.0F, e.getMaxHealth() * 0.5F);
        TrueDamage.hit(e, amount, z.level.damageSources().indirectMagic(owner, owner));
    }

    /** 雪幕：圈内玩家头顶撒雪（客户端视距内可见） */
    private static void snowAroundPlayers(Zone z) {
        for (ServerPlayer p : z.level.players()) {
            if (!z.contains(p)) {
                continue;
            }
            z.level.sendParticles(ParticleTypes.SNOWFLAKE,
                    p.getX() + (z.level.random.nextDouble() - 0.5D) * 18.0D,
                    p.getY() + 6.0D + z.level.random.nextDouble() * 4.0D,
                    p.getZ() + (z.level.random.nextDouble() - 0.5D) * 18.0D,
                    8, 0.2D, 0.2D, 0.2D, 0.02D);
        }
    }

    // ------------------------------------------------------------------ 雷爆区

    private static void perSecondThunder(Zone z) {
        // 友军：头顶不落雷（选点时已经过滤），这里只做"离开圈就忘掉上次命中"的清理
        if (z.struck.size() > 64) {
            z.struck.clear();
        }
    }

    /** 每 2 秒挑一个目标，落点现在就锁定 */
    private static void pickStrike(Zone z, long now) {
        ServerLevel level = z.level;
        List<LivingEntity> candidates = new ArrayList<>();
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class,
                new AABB(z.center, z.center).inflate(RADIUS),
                e -> e.isAlive() && !allyTo(z, e))) {
            if (!z.contains(e)) {
                continue;
            }
            boolean okType = e instanceof ServerPlayer || isHostileMob(e);
            if (!okType) {
                continue;
            }
            Long last = z.struck.get(e.getUUID());
            if (last != null && now - last < THUNDER_NO_REPEAT) {
                continue;   // 同一目标 5 秒内不重复
            }
            candidates.add(e);
        }
        if (candidates.isEmpty()) {
            return;
        }
        LivingEntity pick = candidates.get(level.random.nextInt(candidates.size()));
        z.struck.put(pick.getUUID(), now);
        Vec3 point = new Vec3(pick.getX(), pick.getY(), pick.getZ());
        STRIKES.add(new Strike(z, point, now + THUNDER_DELAY));
    }

    /** 落地：落点固定，跑开就空 */
    private static void land(Strike s) {
        Zone z = s.zone;
        ServerLevel level = z.level;
        ServerPlayer owner = z.owner == null ? null : level.getServer().getPlayerList().getPlayer(z.owner);
        LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(level);
        if (bolt != null) {
            bolt.moveTo(s.point);
            bolt.setVisualOnly(true);
            level.addFreshEntity(bolt);
        }
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, s.point.x, s.point.y + 1.0D, s.point.z,
                60, 1.6D, 0.8D, 1.6D, 0.2D);
        level.playSound(null, BlockPos.containing(s.point), SoundEvents.LIGHTNING_BOLT_IMPACT,
                SoundSource.PLAYERS, 1.4F, 1.0F);
        var src = level.damageSources().indirectMagic(owner, owner);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class,
                new AABB(s.point, s.point).inflate(THUNDER_R + 1.0D),
                e -> e.isAlive() && !allyTo(z, e))) {
            if (e.position().distanceToSqr(s.point) > THUNDER_R * THUNDER_R) {
                continue;   // 已经跑出落点：劈空
            }
            if (e instanceof ServerPlayer p) {
                float amount = Math.max(1.0F, p.getMaxHealth() * THUNDER_PLAYER_PCT);
                float left = ArmorPlates.absorb(p, amount);
                if (left > 0.5F) {
                    p.hurt(src, left);
                }
                p.setSecondsOnFire(4);
                p.displayClientMessage(Component.literal("落雷 · 20% 生命")
                        .withStyle(ChatFormatting.LIGHT_PURPLE), true);
            } else {
                TrueDamage.hardKill(e, src);   // 100% 真伤 = 直接死
                e.setSecondsOnFire(4);
            }
        }
    }

    // ------------------------------------------------------------------ 收尾 / 同步

    private static void finish(Zone z) {
        // 剩下的冻结计时按"不满 3 秒 → 50% 最大生命"收尾
        for (Map.Entry<UUID, Integer> en : z.freeze.entrySet()) {
            Entity e = z.level.getEntities().get(en.getKey());
            if (e instanceof LivingEntity living && living.isAlive()) {
                restoreAi(living);
                hitHalf(z, living);
            }
        }
        z.freeze.clear();
        // 圈一结束就把圈里这些人的冷冻值清零：不然冷冻条会一直挂在血条上，
        // 下次施法还会接着这次的增量继续往上跳（这里不再吃"3 秒清空"的延迟）
        for (ServerPlayer p : z.level.players()) {
            if (!z.contains(p)) {
                continue;
            }
            var data = p.getPersistentData();
            data.putFloat(TAG_FROST, 0.0F);
            data.putFloat(TAG_ACC, 0.0F);
            data.putInt(TAG_OUT, 0);
        }
        // 滑铲加成标记到期自然失效（存的是 end tick），这里不用清
    }

    /** 这个目标对施法者算不算友军（自己 / 队友 / 队友的九尾 / 自己的九尾） */
    private static boolean allyTo(Zone z, LivingEntity e) {
        ServerPlayer owner = z.owner == null ? null : z.level.getServer().getPlayerList().getPlayer(z.owner);
        if (owner == null) {
            return false;
        }
        return SquadTeams.isAlly(owner, e);
    }

    /** 客户端 HUD 显示用：玩家当前的冷冻值（0 = 不画） */
    public static int frostOf(ServerPlayer p) {
        return (int) Math.round(p.getPersistentData().getFloat(TAG_FROST));
    }

    private static void ring(ServerLevel level, Vec3 center, double radius, int rings) {
        for (int i = 0; i < rings; i++) {
            double rr = radius * (i + 1) / rings;
            int count = 40 + i * 16;
            for (int k = 0; k < count; k++) {
                double a = (Math.PI * 2.0D / count) * k;
                level.sendParticles(ParticleTypes.SNOWFLAKE,
                        center.x + Math.cos(a) * rr, center.y + 0.6D, center.z + Math.sin(a) * rr,
                        1, 0.1D, 0.15D, 0.1D, 0.02D);
            }
        }
    }
}
