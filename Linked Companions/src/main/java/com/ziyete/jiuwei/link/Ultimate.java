package com.ziyete.jiuwei.link;

import com.ziyete.jiuwei.entity.FrostwolfEntity;
import com.ziyete.jiuwei.entity.HorrorMobs;
import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import com.ziyete.jiuwei.network.JiuweiNetwork;
import com.ziyete.jiuwei.skill.FrostwolfSkills;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 终极轮盘（K）：击杀 30 只敌对生物充能 -> 选"究极巨化"或"核弹" -> 10 秒读秒 -> 落地。
 *
 * 数据全在玩家 NBT 上，所以换维度、退出重进都还在：
 * jiuwei:ult_kills   已攒击杀（满 30 可放）
 * jiuwei:ult_kind    正在读秒的技能（0 巨化 / 1 核弹）
 * jiuwei:ult_end     读秒结束的 gameTime
 *
 * 两个选项的效果一样：把周围所有敌对生物无条件抹除（走 TrueDamage.hardKill，
 * 免伤/无敌/机制怪都挡不住），区别只在表现：巨化会把九尾模型放大并召雷，核弹是爆炸扭曲。
 * 不破坏地形（和爆炸弹药的口径一致），只杀人。
 */
public final class Ultimate {

    public static final int NEED_KILLS = 30;
    /** 读秒 200 tick = 10 秒 */
    public static final int COUNTDOWN_TICKS = 200;
    public static final byte KIND_GIANT = 0;
    public static final byte KIND_NUKE = 1;

    private static final String TAG_KILLS = "jiuwei:ult_kills";
    private static final String TAG_KIND = "jiuwei:ult_kind";
    private static final String TAG_END = "jiuwei:ult_end";
    /** 正在执行（这一瞬间打死的不该再充能，否则核弹一放就又满 30） */
    private static final String TAG_FIRING = "jiuwei:ult_firing";

    /** 巨化抹除半径 48 格，核弹 72 格 */
    private static final double GIANT_RADIUS = 48.0D;
    private static final double NUKE_RADIUS = 72.0D;
    /** 究极巨化持续时间 12 秒（240 tick） */
    private static final int GIANT_TICKS = 240;

    // ---------------------------------------------------------------- 天降巨狼（0.6.41，霜风狼上场时）

    /** 天降巨狼的渲染倍率（只放大画面，不动碰撞箱） */
    private static final float DROP_SCALE = 2.6F;
    /** 从多高处落下 */
    private static final double DROP_HEIGHT = 45.0D;
    /** 落地结算半径 */
    private static final double DROP_RADIUS = 20.0D;
    /** 落地后巨狼站多久再消散 */
    private static final int DROP_HOLD_TICKS = 40;
    /** 随机爆炸点：3~6 个，环带 10~40 格，TNT 原值 power 4.0，不炸方块 */
    private static final int BLAST_MIN = 3;
    private static final int BLAST_MAX = 6;
    private static final double BLAST_RING_MIN = 10.0D;
    private static final double BLAST_RING_MAX = 40.0D;
    private static final float BLAST_POWER = 4.0F;

    /** 正在进行的演出（按玩家 UUID） */
    private static final java.util.Map<java.util.UUID, Drop> DROPS =
            new java.util.concurrent.ConcurrentHashMap<>();

    private Ultimate() {}

    public static int kills(ServerPlayer player) {
        return Math.min(NEED_KILLS, player.getPersistentData().getInt(TAG_KILLS));
    }

    /** 敌对生物被玩家 / 九尾打死：+1 充能（满 30 封顶） */
    public static void addKill(ServerPlayer player) {
        if (player == null) {
            return;
        }
        if (player.getPersistentData().getBoolean(TAG_FIRING)) {
            return;
        }
        int now = Math.min(NEED_KILLS, player.getPersistentData().getInt(TAG_KILLS) + 1);
        player.getPersistentData().putInt(TAG_KILLS, now);
        // 技能栏大招：击杀敌对生物 +1 点充能
        com.ziyete.jiuwei.skill.SkillKit.addKill(player);
        sync(player);
    }

    /** 能不能放：攒满 30 且当前没有在读秒 */
    public static boolean ready(ServerPlayer player) {
        return kills(player) >= NEED_KILLS && player.getPersistentData().getLong(TAG_END) <= 0L;
    }

    public static int activeKind(ServerPlayer player) {
        return player.getPersistentData().getLong(TAG_END) > 0L
                ? player.getPersistentData().getInt(TAG_KIND) : -1;
    }

    public static int activeTicks(ServerPlayer player) {
        long end = player.getPersistentData().getLong(TAG_END);
        if (end <= 0L) {
            return 0;
        }
        long remain = end - player.level().getGameTime();
        return (int) Math.max(0L, remain);
    }

    /** 客户端按 K 选了某一项 */
    public static boolean cast(ServerPlayer player, int kind) {
        if (player == null || !player.isAlive()) {
            return false;
        }
        if (kind != KIND_GIANT && kind != KIND_NUKE) {
            return false;
        }
        if (player.getPersistentData().getLong(TAG_END) > 0L) {
            player.displayClientMessage(Component.literal("终极轮盘还在读秒"), true);
            return false;
        }
        int have = kills(player);
        if (have < NEED_KILLS) {
            player.displayClientMessage(Component.literal("终极技能还没充能：还差 "
                    + (NEED_KILLS - have) + " 只").withStyle(net.minecraft.ChatFormatting.GRAY), true);
            return false;
        }
        long now = player.level().getGameTime();
        player.getPersistentData().putInt(TAG_KILLS, 0);
        player.getPersistentData().putInt(TAG_KIND, kind);
        player.getPersistentData().putLong(TAG_END, now + COUNTDOWN_TICKS);
        if (player.level() instanceof ServerLevel level) {
            // 核战警报：10 秒读秒 = 10 秒警报，跟着倒数一起响
            com.ziyete.jiuwei.JiuweiSounds.playSiren(level, player.getX(), player.getY(), player.getZ(),
                    kind == KIND_NUKE ? 1.4F : 1.0F, kind == KIND_NUKE ? 1.15F : 1.15F);
            level.playSound(null, player.blockPosition(),
                    kind == KIND_NUKE ? SoundEvents.WITHER_SPAWN : SoundEvents.RAID_HORN.get(),
                    SoundSource.PLAYERS, 1.0F, kind == KIND_NUKE ? 0.8F : 0.6F);
            // 霜风狼上场：读秒一开始就把巨狼挂到高空蓄势，整段演出跟读秒同步，
            // 读秒结束只是"放手让它砸下去"，不是从那一刻才开始生成。
            if (kind == KIND_GIANT && Companions.isWolf(player)) {
                spawnDropWolf(player, level, true);
            }
        }
        player.displayClientMessage(Component.literal(kind == KIND_NUKE
                ? "核弹已发射 · 10 秒后落地" : "究极巨化 · 10 秒后降下天罚"), true);
        sync(player);
        com.mojang.logging.LogUtils.getLogger().info("[终极] {} 选择 {}，读秒 {} tick",
                player.getName().getString(), kind == KIND_NUKE ? "核弹" : "究极巨化", COUNTDOWN_TICKS);
        return true;
    }

    /** 服务端每 tick：到点就执行 */
    public static void tick(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            long end = player.getPersistentData().getLong(TAG_END);
            if (end <= 0L) {
                // 每 5 秒补一次充能状态，重进世界 / 换维度后客户端不用等击杀才刷新
                if (server.getTickCount() % 100 == 0) {
                    sync(player);
                }
                continue;
            }
            if (player.level().getGameTime() < end) {
                continue;
            }
            int kind = player.getPersistentData().getInt(TAG_KIND);
            player.getPersistentData().remove(TAG_END);
            player.getPersistentData().remove(TAG_KIND);
            execute(player, kind);
            sync(player);
        }
        tickDrops(server);
    }

    private static void execute(ServerPlayer player, int kind) {
        if (!(player.level() instanceof ServerLevel level) || !player.isAlive()) {
            return;
        }
        // 读秒期间换了伙伴（狼被换下）：天上那只悬着的直接收掉，别让它挂到超时
        if (kind == KIND_GIANT && !com.ziyete.jiuwei.link.Companions.isWolf(player)) {
            Drop stale = DROPS.remove(player.getUUID());
            if (stale != null) {
                if (stale.wolf != null && !stale.wolf.isRemoved()) {
                    stale.wolf.discard();
                }
                finishDrop(stale);
            }
        }
        // 霜风狼上场：究极巨化格改走"随机 TNT 爆炸 + 天降巨狼 + 落地秒杀"的分帧演出，
        // 不在这里一次性结算（结算挪到落地那一下），所以不进下面的 try/finally。
        if (kind == KIND_GIANT && com.ziyete.jiuwei.link.Companions.isWolf(player)) {
            Drop live = DROPS.get(player.getUUID());
            if (live != null && live.phase == 0) {
                // 读秒走完：高空那只就是刚才蓄势的那只，放手让它砸下去
                live.phase = 1;
                live.tick = 0;
                live.fall = 0.35D;
                blastAround(player, live.level);
                com.mojang.logging.LogUtils.getLogger().info("[终极] 天降巨狼进入落体（读秒结束）");
            } else {
                spawnDropWolf(player, level, false);
            }
            return;
        }
        player.getPersistentData().putBoolean(TAG_FIRING, true);
        try {
            JiuweiFoxEntity fox = foxOf(player);
            if (kind == KIND_GIANT && fox != null) {
                fox.setGiantTicks(GIANT_TICKS);
            }
            double radius = kind == KIND_NUKE ? NUKE_RADIUS : GIANT_RADIUS;
            AABB area = player.getBoundingBox().inflate(radius);
            // 注意扫的是 Entity 而不是 LivingEntity：虚假的治疗那类怪压根不是活体实体。
            // 判定也换了：不再只认恐怖名单，改成"只放过无害物"，范围外的怪也会被收掉。
            List<net.minecraft.world.entity.Entity> targets = level.getEntities(player, area,
                    e -> HorrorMobs.isPurgeable(e, player));
            int killed = 0;
            StringBuilder ids = new StringBuilder();
            for (net.minecraft.world.entity.Entity target : targets) {
                String id = net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES
                        .getKey(target.getType()).toString();
                if (ids.length() < 400) {
                    ids.append(ids.length() == 0 ? "" : ", ").append(id);
                }
                TrueDamage.hardKillAny(target, player.damageSources().playerAttack(player));
                killed++;
            }
            if (killed == 0) {
                // 一只都没扫到：把附近的实体全打出来，下次一眼就能看出那只怪的真实 ID
                StringBuilder near = new StringBuilder();
                for (net.minecraft.world.entity.Entity e : level.getEntities(player,
                        player.getBoundingBox().inflate(radius), e -> e != player)) {
                    if (near.length() < 600) {
                        near.append(near.length() == 0 ? "" : ", ")
                                .append(net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES
                                        .getKey(e.getType())).append("(活体=")
                                .append(e instanceof LivingEntity)
                                .append(", 距离=").append((int) e.distanceTo(player)).append(")");
                    }
                }
                com.mojang.logging.LogUtils.getLogger().info(
                        "[终极] 半径内没有可抹除目标，附近实体清单：{}",
                        near.length() == 0 ? "空" : near.toString());
            } else {
                com.mojang.logging.LogUtils.getLogger().info("[终极] 抹除清单：{}", ids);
            }
            // 视觉雷：每只目标头顶落一道（setVisualOnly，不点火不劈人）
            int bolts = 0;
            for (net.minecraft.world.entity.Entity target : targets) {
                if (bolts >= 24) {
                    break;
                }
                spawnVisualBolt(level, target.getX(), target.getY(), target.getZ());
                bolts++;
            }
            if (kind == KIND_NUKE) {
                spawnNukeVisual(level, player, radius);
                if (bolts == 0) {
                    spawnVisualBolt(level, player.getX(), player.getY(), player.getZ());
                }
            } else {
                spawnGiantVisual(level, player, radius);
            }
            // 客户端表现：闪白 + 镜头抖动 + 正中大字
            JiuweiNetwork.sendUltimateBoom(player, kind);
            sendTitle(player, kind);
            player.displayClientMessage(Component.literal((kind == KIND_NUKE ? "核弹落地" : "天罚降临")
                    + " · 抹除 " + killed + " 只敌对生物"), true);
            com.mojang.logging.LogUtils.getLogger().info("[终极] {} 结束：{} · 抹除 {} 只 · 雷 {} 道 · 半径 {}",
                    player.getName().getString(), kind == KIND_NUKE ? "核弹" : "究极巨化",
                    killed, bolts, radius);
        } catch (Throwable t) {
            com.mojang.logging.LogUtils.getLogger().warn("[终极] 执行失败", t);
        } finally {
            player.getPersistentData().remove(TAG_FIRING);
        }
    }

    // ---------------------------------------------------------------- 天降巨狼实现

    /** 一次天降演出的状态（按玩家 UUID 存，落地演完就删） */
    private static final class Drop {
        UUID owner;
        ServerLevel level;
        double x;
        double y;
        double z;
        FrostwolfEntity wolf;
        /** 0 = 读秒期间的悬停蓄势，1 = 落体，2 = 落地站立（等动作播完才消散） */
        int phase;
        int tick;
        /** 当前每 tick 下落速度（起手慢、后段加速，砸下来才有重量感） */
        double fall;
        /** 落地动作剩余 tick：没播完就算站立时间到了也要等 */
        int landAnim;
        int hold;
    }

    /** 悬停蓄势最长多久（读秒 200 + 兜底 120），超了就收场，不会留一只狼挂天上 */
    private static final int HOVER_MAX = COUNTDOWN_TICKS + 120;
    /** 悬停时上下浮动幅度 */
    private static final double HOVER_BOB = 1.6D;
    /** 落体最后能加速到的每 tick 格数 */
    private static final double FALL_MAX = 2.4D;
    /** 落地动作长度（ANIM_FLICK 40 tick），没播完不许消散 */
    private static final int LAND_ANIM_TICKS = 40;

    /**
     * 生成天降巨狼。
     * hover=true：读秒阶段就把狼挂到高空蓄势，跟着读秒一起演（砸下来的是同一只）；
     * hover=false：读秒结束后兜底生成并直接落体。
     * 伤害结算全部留到落地那一下，避免一次技能结算多次。
     */
    private static void spawnDropWolf(ServerPlayer player, ServerLevel level, boolean hover) {
        if (DROPS.containsKey(player.getUUID())) {
            return;
        }
        Drop drop = new Drop();
        drop.owner = player.getUUID();
        drop.level = level;
        dropPoint(player, level, drop);
        // 天降期间拦住充能（这一下打死的不该再回填 30 杀）
        player.getPersistentData().putBoolean(TAG_FIRING, true);
        DROPS.put(drop.owner, drop);
        if (!hover) {
            blastAround(player, level);
        }
        FrostwolfEntity ult = com.ziyete.jiuwei.JiuweiMod.FROSTWOLF.get().create(level);
        if (ult == null) {
            finishDrop(drop);
            DROPS.remove(drop.owner);
            return;
        }
        ult.setUltWolf(true);
        ult.setRenderScale(DROP_SCALE);
        ult.setNoAi(true);
        ult.setInvulnerable(true);
        ult.setNoGravity(true);
        ult.setPersistenceRequired();
        // 脸朝玩家（从上往下砸）：朝向取玩家反向
        ult.moveTo(drop.x, drop.y + DROP_HEIGHT, drop.z, player.getYRot() + 180.0F, 0.0F);
        ult.setYHeadRot(player.getYRot() + 180.0F);
        ult.setTilt(-85.0F);
        drop.wolf = ult;
        drop.phase = hover ? 0 : 1;
        drop.fall = hover ? 0.0D : 0.35D;
        level.addFreshEntity(ult);
        level.playSound(null, player.blockPosition(), SoundEvents.RAID_HORN.get(),
                SoundSource.PLAYERS, 3.0F, 0.35F);
        player.displayClientMessage(Component.literal(hover
                ? "天降巨狼 · 蓄势中，读秒结束即落" : "天降巨狼 · 正在落下")
                .withStyle(net.minecraft.ChatFormatting.AQUA), true);
        com.mojang.logging.LogUtils.getLogger().info("[终极] {} 天降巨狼生成（{}）：落点 {} {} {}",
                player.getName().getString(), hover ? "悬停蓄势" : "直接落体",
                (int) drop.x, (int) drop.y, (int) drop.z);
    }

    /** 落点 = 玩家前方 8 格的地表（砸正脚下会糊满整个视野） */
    private static void dropPoint(ServerPlayer player, ServerLevel level, Drop drop) {
        double fx = player.getX() + player.getLookAngle().x * 8.0D;
        double fz = player.getZ() + player.getLookAngle().z * 8.0D;
        int groundY = level.getHeight(Heightmap.Types.MOTION_BLOCKING,
                (int) Math.floor(fx), (int) Math.floor(fz));
        drop.x = fx;
        drop.z = fz;
        drop.y = groundY > level.getMinBuildHeight() ? groundY : player.getY();
    }

    /**
     * 每 tick 推进三段：悬停蓄势（跟读秒同步）→ 落体 → 落地站立（等落地动作播完才消散）。
     */
    private static void tickDrops(MinecraftServer server) {
        if (DROPS.isEmpty()) {
            return;
        }
        Iterator<Map.Entry<UUID, Drop>> it = DROPS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Drop> entry = it.next();
            Drop drop = entry.getValue();
            ServerPlayer player = server.getPlayerList().getPlayer(drop.owner);
            FrostwolfEntity wolf = drop.wolf;
            if (player == null || !player.isAlive() || wolf == null || wolf.isRemoved()) {
                if (wolf != null && !wolf.isRemoved()) {
                    wolf.discard();
                }
                finishDrop(drop);
                it.remove();
                continue;
            }
            if (drop.phase == 0) {
                // 蓄势：狼跟着玩家走，始终悬在头顶斜前方 45 格
                drop.tick++;
                if (drop.tick % 5 == 0) {
                    dropPoint(player, drop.level, drop);
                }
                double bob = Math.sin(drop.tick * 0.12D) * HOVER_BOB;
                wolf.setPos(drop.x, drop.y + DROP_HEIGHT + bob, drop.z);
                wolf.setYRot(wolf.getYRot() + 6.0F);
                wolf.setYHeadRot(wolf.getYRot() + 180.0F);
                if (drop.tick % 15 == 0) {
                    wolf.setAnimState(FrostwolfEntity.ANIM_FLICK, 20);
                }
                if (drop.tick >= HOVER_MAX) {
                    // 读秒被取消 / 卡住：收场，别留一只狼在天上
                    wolf.discard();
                    finishDrop(drop);
                    it.remove();
                }
                continue;
            }
            if (drop.phase == 1) {
                drop.fall = Math.min(FALL_MAX, drop.fall + 0.06D);
                double next = wolf.getY() - drop.fall;
                if (next <= drop.y + 0.6D) {
                    wolf.setPos(drop.x, drop.y + 0.55D, drop.z);
                    wolf.setTilt(0.0F);
                    wolf.setAnimState(FrostwolfEntity.ANIM_FLICK, LAND_ANIM_TICKS);
                    drop.phase = 2;
                    drop.hold = DROP_HOLD_TICKS;
                    drop.landAnim = LAND_ANIM_TICKS;
                    settle(player, drop, wolf);
                } else {
                    wolf.setPos(wolf.getX(), next, wolf.getZ());
                }
                continue;
            }
            // 站立：站立时间到了但落地动作还没播完，就一直等到播完
            if (drop.landAnim > 0) {
                drop.landAnim--;
            }
            if (drop.hold > 0) {
                drop.hold--;
            }
            if (drop.hold <= 0 && drop.landAnim <= 0) {
                wolf.discard();
                finishDrop(drop);
                it.remove();
            }
        }
    }

    /** 落地：半径 20 结算，最后没死的如实报免疫并单独补刀 */
    private static void settle(ServerPlayer player, Drop drop, FrostwolfEntity wolf) {
        ServerLevel level = drop.level;
        double cx = drop.x;
        double cy = drop.y + 1.0D;
        double cz = drop.z;
        // 落地演出：雪尘 + 冰晶 + 冲击波音效
        level.sendParticles(ParticleTypes.FLASH, cx, cy, cz, 1, 0.0D, 0.0D, 0.0D, 0.0D);
        level.sendParticles(ParticleTypes.SNOWFLAKE, cx, cy + 0.5D, cz, 260,
                DROP_RADIUS * 0.35D, 1.2D, DROP_RADIUS * 0.35D, 0.22D);
        level.sendParticles(ParticleTypes.END_ROD, cx, cy + 1.0D, cz, 90,
                3.0D, 2.0D, 3.0D, 0.06D);
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, cx, cy, cz, 1, 0.0D, 0.0D, 0.0D, 0.0D);
        level.playSound(null, player.blockPosition(), SoundEvents.GENERIC_EXPLODE,
                SoundSource.PLAYERS, 3.0F, 0.5F);
        level.playSound(null, player.blockPosition(), SoundEvents.WITHER_DEATH,
                SoundSource.PLAYERS, 2.0F, 0.55F);

        int killed = 0;
        int scanned = 0;
        StringBuilder immune = new StringBuilder();
        AABB area = new AABB(cx - DROP_RADIUS, cy - DROP_RADIUS, cz - DROP_RADIUS,
                cx + DROP_RADIUS, cy + DROP_RADIUS, cz + DROP_RADIUS);
        for (Entity entity : level.getEntities(player, area, e -> e != player)) {
            if (!(entity instanceof LivingEntity living) || !living.isAlive()) {
                continue;
            }
            scanned++;
            if (!ultTarget(player, living)) {
                continue;
            }
            if (living instanceof ServerPlayer enemy) {
                // 敌方玩家走正常死亡：只 hurt，不 discard（不掉东西、不消失）
                enemy.hurt(player.damageSources().playerAttack(player), 2000.0F);
            } else if (living instanceof FrostwolfEntity enemyWolf) {
                // 敌方玩家的霜风狼：固定 200，不秒杀（它没有我们的复活机制，真死就没了）
                TrueDamage.hit(enemyWolf, 200.0F, player.damageSources().playerAttack(player));
            } else {
                TrueDamage.hardKill(living, player.damageSources().playerAttack(player));
            }
            if (!living.isAlive() || living.isRemoved()) {
                killed++;
            } else {
                String id = net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES
                        .getKey(living.getType()).toString();
                immune.append(immune.length() == 0 ? "" : ", ").append(id);
            }
        }
        // 视觉雷跟着落点来几道
        for (int i = 0; i < 8; i++) {
            double a = (Math.PI * 2.0D / 8.0D) * i;
            spawnVisualBolt(level, cx + Math.cos(a) * 6.0D, cy, cz + Math.sin(a) * 6.0D);
        }
        JiuweiNetwork.sendUltimateBoom(player, KIND_GIANT);
        player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket(
                4, 45, 12));
        player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket(
                Component.literal("霜风狼落地 · 秒杀 " + killed + " 个")));
        player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket(
                Component.literal("天降巨狼").withStyle(s -> s.withColor(0x8FD8FF).withBold(true))));
        player.displayClientMessage(Component.literal("天降巨狼 · 秒杀 " + killed + " 个"
                + (immune.length() == 0 ? "" : " · 免疫：" + immune))
                .withStyle(net.minecraft.ChatFormatting.AQUA), true);
        com.mojang.logging.LogUtils.getLogger().info("[终极] 天降巨狼落地：半径内活体 {} 个，秒杀 {} 个{}",
                scanned, killed, immune.length() == 0 ? "" : "，免疫 " + immune);
    }

    /** 天降的打击面：自己人全排除，敌方玩家照打，敌怪与敌方玩家宠物照打，中立小动物放过 */
    private static boolean ultTarget(ServerPlayer player, LivingEntity living) {
        if (living == player) {
            return false;
        }
        if (FrostwolfSkills.isFriendly(player, living)) {
            return false;
        }
        if (living instanceof ServerPlayer enemy) {
            return !com.ziyete.jiuwei.dialogue.QuestTeam.sameTeam(player, enemy);
        }
        if (HorrorMobs.isPurgeable(living, player)) {
            return true;
        }
        // 敌方玩家的驯服宠物（含敌方霜风狼已被 isFriendly 判为"别人家的"，这里放行）
        return living instanceof TamableAnimal tame && tame.getOwner() instanceof ServerPlayer;
    }

    /** 随机 TNT：3~6 个点，环带 10~40 格，原版 power 4.0，不炸方块 */
    private static void blastAround(ServerPlayer player, ServerLevel level) {
        // 自己人的血量先记一份，炸完原样还回去（爆炸 API 没法逐个排除实体）
        Map<UUID, Float> allyHealth = new HashMap<>();
        AABB allyArea = player.getBoundingBox().inflate(BLAST_RING_MAX + 12.0D);
        for (LivingEntity ally : level.getEntitiesOfClass(LivingEntity.class, allyArea,
                e -> FrostwolfSkills.isFriendly(player, e))) {
            allyHealth.put(ally.getUUID(), ally.getHealth());
        }
        int count = BLAST_MIN + player.getRandom().nextInt(BLAST_MAX - BLAST_MIN + 1);
        for (int i = 0; i < count; i++) {
            double angle = player.getRandom().nextDouble() * Math.PI * 2.0D;
            double dist = BLAST_RING_MIN + player.getRandom().nextDouble() * (BLAST_RING_MAX - BLAST_RING_MIN);
            double bx = player.getX() + Math.cos(angle) * dist;
            double bz = player.getZ() + Math.sin(angle) * dist;
            int by = level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(bx), (int) Math.floor(bz));
            if (by <= level.getMinBuildHeight()) {
                by = (int) player.getY();
            }
            level.explode(null, player.damageSources().explosion(player, player), null,
                    bx, by + 1.0D, bz, BLAST_POWER, false, Level.ExplosionInteraction.NONE);
        }
        for (LivingEntity ally : level.getEntitiesOfClass(LivingEntity.class, allyArea,
                e -> allyHealth.containsKey(e.getUUID()))) {
            ally.setHealth(Math.min(allyHealth.get(ally.getUUID()), ally.getMaxHealth()));
        }
    }

    /** 演出结束：清 FIRING，恢复充能 */
    private static void finishDrop(Drop drop) {
        ServerPlayer player = drop.level.getServer() == null ? null
                : drop.level.getServer().getPlayerList().getPlayer(drop.owner);
        if (player != null) {
            player.getPersistentData().remove(TAG_FIRING);
            sync(player);
        }
    }

    /** 视觉雷：setVisualOnly 之后不点火、不伤任何东西，纯特效 */
    private static void spawnVisualBolt(ServerLevel level, double x, double y, double z) {
        try {
            net.minecraft.world.entity.LightningBolt bolt =
                    net.minecraft.world.entity.EntityType.LIGHTNING_BOLT.create(level);
            if (bolt == null) {
                return;
            }
            bolt.moveTo(x, y, z);
            bolt.setVisualOnly(true);
            level.addFreshEntity(bolt);
        } catch (Throwable ignored) {
        }
    }

    private static void spawnNukeVisual(ServerLevel level, ServerPlayer player, double radius) {
        double cx = player.getX();
        double cy = player.getY() + 1.0D;
        double cz = player.getZ();
        level.sendParticles(ParticleTypes.FLASH, cx, cy, cz, 1, 0.0D, 0.0D, 0.0D, 0.0D);
        // 三层爆炸云，越往外越稀
        for (int ring = 0; ring < 3; ring++) {
            double r = radius * (0.22D + ring * 0.24D);
            int count = 14 - ring * 3;
            for (int i = 0; i < count; i++) {
                double a = (Math.PI * 2.0D / count) * i + ring * 0.4D;
                level.sendParticles(ParticleTypes.EXPLOSION_EMITTER,
                        cx + Math.cos(a) * r, cy + 1.5D, cz + Math.sin(a) * r,
                        1, 0.0D, 0.0D, 0.0D, 0.0D);
            }
        }
        level.sendParticles(ParticleTypes.CLOUD, cx, cy, cz, 200,
                radius * 0.3D, 1.0D, radius * 0.3D, 0.35D);
        level.sendParticles(ParticleTypes.LARGE_SMOKE, cx, cy + 6.0D, cz, 120,
                radius * 0.2D, 5.0D, radius * 0.2D, 0.15D);
        level.sendParticles(ParticleTypes.LAVA, cx, cy, cz, 60,
                radius * 0.2D, 1.0D, radius * 0.2D, 0.05D);
        level.playSound(null, player.blockPosition(), SoundEvents.GENERIC_EXPLODE,
                SoundSource.PLAYERS, 3.0F, 0.45F);
        level.playSound(null, player.blockPosition(), SoundEvents.LIGHTNING_BOLT_THUNDER,
                SoundSource.PLAYERS, 3.0F, 0.5F);
        level.playSound(null, player.blockPosition(), SoundEvents.WITHER_SPAWN,
                SoundSource.PLAYERS, 2.0F, 0.6F);
    }

    private static void spawnGiantVisual(ServerLevel level, ServerPlayer player, double radius) {
        double cx = player.getX();
        double cy = player.getY() + 1.0D;
        double cz = player.getZ();
        level.sendParticles(ParticleTypes.FLASH, cx, cy + 3.0D, cz, 1, 0.0D, 0.0D, 0.0D, 0.0D);
        level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, cx, cy, cz, 220,
                radius * 0.12D, 1.0D, radius * 0.12D, 0.45D);
        level.sendParticles(ParticleTypes.SOUL, cx, cy + 2.0D, cz, 150,
                2.5D, 3.0D, 2.5D, 0.05D);
        level.sendParticles(ParticleTypes.END_ROD, cx, cy + 1.0D, cz, 120,
                4.0D, 3.0D, 4.0D, 0.02D);
        level.playSound(null, player.blockPosition(), SoundEvents.LIGHTNING_BOLT_THUNDER,
                SoundSource.PLAYERS, 2.5F, 0.8F);
        level.playSound(null, player.blockPosition(), SoundEvents.WITHER_DEATH,
                SoundSource.PLAYERS, 1.5F, 0.6F);
    }

    /** 屏幕正中的大字标题（核弹落地 / 天罚降临） */
    private static void sendTitle(ServerPlayer player, int kind) {
        try {
            String text = kind == KIND_NUKE ? "核弹落地" : "天罚降临";
            int color = kind == KIND_NUKE ? 0xFF3B30 : 0xB36CFF;
            player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket(
                    4, 45, 12));
            player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket(
                    Component.literal(kind == KIND_NUKE ? "所有敌对生物已抹除" : "九尾巨化 · 雷罚清场")));
            player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket(
                    Component.literal(text).withStyle(s -> s.withColor(color).withBold(true))));
        } catch (Throwable ignored) {
        }
    }

    private static JiuweiFoxEntity foxOf(ServerPlayer player) {
        List<JiuweiFoxEntity> list = player.level().getEntitiesOfClass(JiuweiFoxEntity.class,
                player.getBoundingBox().inflate(96.0D),
                f -> f.getOwnerUUID() != null && f.getOwnerUUID().equals(player.getUUID()));
        return list.isEmpty() ? null : list.get(0);
    }

    /** 把充能 / 读秒状态同步给客户端（HUD 与轮盘都读这个） */
    public static void sync(ServerPlayer player) {
        if (player == null) {
            return;
        }
        try {
            JiuweiNetwork.sendUltimate(player, kills(player), activeKind(player), activeTicks(player));
        } catch (Throwable ignored) {
        }
    }
}
