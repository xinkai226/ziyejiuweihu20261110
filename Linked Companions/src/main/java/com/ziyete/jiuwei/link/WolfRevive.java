package com.ziyete.jiuwei.link;

import com.ziyete.jiuwei.entity.FrostwolfEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * 霜风狼的复活（0.6.41 新增，和九尾 {@link FoxRevive} 同一套口径）。
 *
 * 时间口径：主世界 100 tick（5 秒）/ 辐射维度 1200 tick（60 秒），按**主人所在维度**算。
 * 读秒期间杀怪、杀敌对玩家、做任务都能减时间。
 *
 * 三条用户已锁定的规则：
 * 1. 换伙伴不冻表 —— 狼被换下去、九尾上场，狼的倒计时照样走；
 * 2. 到点但玩家还躺着 / 玩家在旁观 / 当前上场是九尾 / 狼被收着 → 转"待放"，**不重读秒**；
 * 3. 条件一满足（活着 + 非旁观 + 是当前上场 + 没被收）立刻放出来，不补第二只。
 */
public final class WolfRevive {

    /** 到点复活的时间戳 */
    public static final String TAG_REVIVE_AT = "jiuwei:wolf_revive_at";
    /** 到点但条件不满足，挂在这里等（不重读秒） */
    public static final String TAG_PENDING = "jiuwei:wolf_revive_pend";
    /** 读秒期间累计的怪物击杀数（每 3 只减 1 秒） */
    public static final String TAG_MOB_COUNT = "jiuwei:wolf_revive_mob";
    /** 0.6.51：连续多少次（每秒 1 次）都摸不到才认定狼真没了，避免区块卸载被误判成死亡 */
    public static final int MISS_CONFIRM = 3;
    private static final java.util.Map<java.util.UUID, Integer> MISS =
            new java.util.concurrent.ConcurrentHashMap<>();

    public static final long DELAY = FoxRevive.DELAY;
    public static final long DELAY_RAD = FoxRevive.DELAY_RAD;
    public static final int MOB_KILLS_PER_STEP = FoxRevive.MOB_KILLS_PER_STEP;
    public static final long DELAY_MOB_STEP = FoxRevive.DELAY_MOB_STEP;
    public static final long DELAY_PVP_MIN = FoxRevive.DELAY_PVP_MIN;
    public static final long DELAY_PVP_MAX = FoxRevive.DELAY_PVP_MAX;
    public static final long DELAY_QUEST = FoxRevive.DELAY_QUEST;

    private WolfRevive() {}

    /** 绑定的霜风狼死了：给主人挂倒计时（天降的临时巨狼没主人，走不到这里） */
    public static void onBoundWolfDied(FrostwolfEntity wolf) {
        if (wolf == null || wolf.isUltWolf() || !wolf.isTame() || wolf.getOwnerUUID() == null) {
            return;
        }
        net.minecraft.server.MinecraftServer server = wolf.getServer();
        if (server == null) {
            return;
        }
        ServerPlayer owner = server.getPlayerList().getPlayer(wolf.getOwnerUUID());
        if (owner == null) {
            return;
        }
        // 复活满血（死亡瞬间 health 已经是 0，不能拿它当存档血量）
        owner.getPersistentData().putFloat(FrostwolfLink.TAG_WOLF_HEALTH, wolf.getMaxHealth());
        startCountdown(owner, "霜风狼倒下了");
    }

    public static void startCountdown(ServerPlayer player, String why) {
        if (player == null || player.level() == null) {
            return;
        }
        long at = player.level().getGameTime() + FoxRevive.baseTicks(player);
        long old = player.getPersistentData().getLong(TAG_REVIVE_AT);
        if (old > 0L) {
            at = Math.min(at, old);
        }
        player.getPersistentData().putLong(TAG_REVIVE_AT, at);
        player.getPersistentData().putBoolean(TAG_PENDING, false);
        player.getPersistentData().remove(TAG_MOB_COUNT);
        long left = at - player.level().getGameTime();
        com.mojang.logging.LogUtils.getLogger().info(
                "[复活] 霜风狼死亡，{} 秒后归位：{}",
                FoxRevive.secondsOf(left), player.getName().getString());
        player.displayClientMessage(Component.literal(why + " · " + FoxRevive.secondsOf(left) + " 秒后归位")
                .withStyle(ChatFormatting.AQUA), true);
    }

    /** 表还在走（还没到点） */
    public static boolean counting(ServerPlayer player) {
        if (player == null || player.level() == null) {
            return false;
        }
        long at = player.getPersistentData().getLong(TAG_REVIVE_AT);
        return at > 0L && at > player.level().getGameTime();
    }

    /** 还没归位（正在读秒 或 已到点但条件不满足而挂着） */
    public static boolean pending(ServerPlayer player) {
        if (player == null) {
            return false;
        }
        return counting(player) || player.getPersistentData().getBoolean(TAG_PENDING);
    }

    public static int secondsLeft(ServerPlayer player) {
        if (player == null || player.level() == null) {
            return 0;
        }
        long at = player.getPersistentData().getLong(TAG_REVIVE_AT);
        if (at <= 0L) {
            return 0;
        }
        return FoxRevive.secondsOf(at - player.level().getGameTime());
    }

    /** 减时间：只在读秒期间有效，减到 0 就当场归位 */
    public static void reduce(ServerPlayer player, long ticks, String why) {
        if (!counting(player)) {
            return;
        }
        long now = player.level().getGameTime();
        long at = player.getPersistentData().getLong(TAG_REVIVE_AT) - Math.max(0L, ticks);
        if (at < now) {
            at = now;
        }
        player.getPersistentData().putLong(TAG_REVIVE_AT, at);
        com.mojang.logging.LogUtils.getLogger().info(
                "[复活] 霜风狼减时间 {} tick（{}）：{} 现在剩 {} 秒",
                ticks, why, player.getName().getString(), FoxRevive.secondsOf(at - now));
        player.displayClientMessage(Component.literal(
                        "霜风狼复活 -" + FoxRevive.secondsOf(ticks) + " 秒 · 还差 "
                                + FoxRevive.secondsOf(at - now) + " 秒")
                .withStyle(ChatFormatting.AQUA), true);
    }

    public static void onMobKilled(ServerPlayer player) {
        if (!counting(player)) {
            return;
        }
        int n = player.getPersistentData().getInt(TAG_MOB_COUNT) + 1;
        if (n >= MOB_KILLS_PER_STEP) {
            player.getPersistentData().putInt(TAG_MOB_COUNT, n - MOB_KILLS_PER_STEP);
            reduce(player, DELAY_MOB_STEP, "杀怪 " + MOB_KILLS_PER_STEP + " 只");
        } else {
            player.getPersistentData().putInt(TAG_MOB_COUNT, n);
        }
    }

    public static void onPvpKilled(ServerPlayer player) {
        if (!counting(player)) {
            return;
        }
        long cut = DELAY_PVP_MIN
                + player.getRandom().nextInt((int) (DELAY_PVP_MAX - DELAY_PVP_MIN + 1L));
        reduce(player, cut, "击杀敌对玩家");
    }

    public static void onQuestDone(ServerPlayer player) {
        reduce(player, DELAY_QUEST, "完成任务");
    }

    /** 每 tick：读秒到点 → 转待放；待放 → 条件满足就放 */
    public static void tick(ServerPlayer player) {
        if (player == null || player.level() == null) {
            return;
        }
        long at = player.getPersistentData().getLong(TAG_REVIVE_AT);
        if (at > 0L && player.level().getGameTime() >= at) {
            player.getPersistentData().remove(TAG_REVIVE_AT);
            player.getPersistentData().putBoolean(TAG_PENDING, true);
        }
        if (player.getPersistentData().getBoolean(TAG_PENDING)) {
            release(player);
        }
    }

    /**
     * 到点就放。四个条件缺一不可：玩家活着、不是旁观、霜风狼是当前上场、没被收着。
     * 缺任何一个都继续挂"待放"，不重读秒。
     *
     * @return 这次有没有真的放出来
     */
    public static boolean release(ServerPlayer player) {
        if (player == null || player.level() == null) {
            return false;
        }
        if (!player.isAlive() || player.isSpectator()) {
            return false;
        }
        if (!Companions.isWolf(player)) {
            return false;   // 当前上场是九尾：等切过来再放
        }
        if (WolfPark.isParked(player)) {
            return false;   // 被收着：等玩家回来
        }
        FrostwolfEntity bound = FrostwolfLink.findBound(player);
        if (bound != null && bound.isAlive()) {
            // 世界里已经有一只活着的了，不补第二只
            player.getPersistentData().remove(TAG_PENDING);
            player.getPersistentData().remove(TAG_REVIVE_AT);
            return true;
        }
        player.getPersistentData().remove(TAG_PENDING);
        player.getPersistentData().remove(TAG_REVIVE_AT);
        FrostwolfEntity wolf = FrostwolfLink.spawnAndBind(player);
        if (wolf == null) {
            // 召不出来就挂回待放，下一 tick 再试，别把玩家晾成"没有伙伴"
            player.getPersistentData().putBoolean(TAG_PENDING, true);
            return false;
        }
        player.displayClientMessage(Component.literal("霜风狼归位")
                .withStyle(ChatFormatting.AQUA), true);
        com.mojang.logging.LogUtils.getLogger().info(
                "[复活] 霜风狼已归位：{}", player.getName().getString());
        return true;
    }

    // ------------------------------------------------------------ 0.6.51：异常丢失直接补回

    /**
     * 每秒调一次：绑定还在，但全维度都摸不到活的狼 → 连续 {@link #MISS_CONFIRM} 次就
     * **当场补回一只**，不进复活读秒（用户口径：丢失不等于死亡，只有真死才读秒）。
     *
     * <p>几件会让人误以为"丢了"的事先排掉：正在读秒（真死）、待放、被收起（换伙伴）、
     * 刚跨维度搬家（实体表空的假象）。
     */
    public static void checkMissing(ServerPlayer player) {
        if (player == null || player.level() == null) {
            return;
        }
        java.util.UUID id = player.getUUID();
        if (!FrostwolfLink.hasBound(player)
                || !Companions.isWolf(player)
                || counting(player)
                || player.getPersistentData().getBoolean(TAG_PENDING)
                || WolfPark.isParked(player)
                || WolfFollow.justTransferred()) {
            if (MISS.remove(id) != null) {
                com.mojang.logging.LogUtils.getLogger().info(
                        "[霜风狼丢失] 前置条件不成立，清空计数 bound={} isWolf={} counting={} pending={} parked={} transferred={}",
                        FrostwolfLink.hasBound(player), Companions.isWolf(player), counting(player),
                        player.getPersistentData().getBoolean(TAG_PENDING),
                        WolfPark.isParked(player), WolfFollow.justTransferred());
            }
            return;
        }
        if (WolfFollow.locate(player) != null) {
            if (MISS.remove(id) != null) {
                com.mojang.logging.LogUtils.getLogger().info("[霜风狼丢失] 又摸到了，清空计数");
            }
            return;
        }
        int n = MISS.merge(id, 1, Integer::sum);
        com.mojang.logging.LogUtils.getLogger().info("[霜风狼丢失] 摸不到 第 {} 次（阈值 {}）", n, MISS_CONFIRM);
        if (n < MISS_CONFIRM) {
            return;
        }
        MISS.remove(id);
        boolean ok = respawnAt(player);
        com.mojang.logging.LogUtils.getLogger().info("[霜风狼丢失] 补回结果 = {}", ok);
        if (ok) {
            player.displayClientMessage(Component.literal("霜风狼走散，已补回")
                    .withStyle(ChatFormatting.AQUA), true);
        }
    }

    /** 登录时兜底：先交给停放判定（离线太久就收着），再看狼在不在 —— 找不到同样走补回 */
    public static void checkOnLogin(ServerPlayer player) {
        WolfPark.onLogin(player);
        if (WolfPark.isParked(player)) {
            return;
        }
        if (!FrostwolfLink.hasBound(player)) {
            return;
        }
        if (WolfFollow.locate(player) != null) {
            return;
        }
        MISS.merge(player.getUUID(), MISS_CONFIRM - 1, Integer::sum);
    }

    /**
     * 立刻把狼弄回玩家身边，**不挂倒计时**：
     * 先全维度找一遍（找得到就搬回来，绝不补成两只），真没有才按玩家存档快照重建。
     */
    public static boolean respawnAt(ServerPlayer player) {
        if (player == null || !(player.level() instanceof net.minecraft.server.level.ServerLevel)) {
            return false;
        }
        if (WolfFollow.justTransferred()) {
            return false;
        }
        FrostwolfEntity anywhere = WolfFollow.locate(player);
        if (anywhere != null && anywhere.isAlive()) {
            WolfFollow.pull(player, false);
            return true;
        }
        FrostwolfEntity fresh = WolfFollow.spawnFromSnapshot(player);
        if (fresh == null) {
            // 快照也没有（从没存过）：退回按存档血量当场召一只
            fresh = FrostwolfLink.spawnAndBind(player);
        }
        if (fresh == null) {
            return false;
        }
        WolfFollow.pruneDuplicates(player);
        com.mojang.logging.LogUtils.getLogger().info(
                "[霜风狼跟随] 异常丢失已补回（不走读秒）：{}", player.getName().getString());
        return true;
    }

    /**
     * 合体态链接生命值被打空：不是玩家阵亡，是霜风狼替你倒下。
     * 流程照九尾 {@code foxSacrifice}：立刻解除合体 → 让本体真死一次（触发读秒）→ 到点归位。
     */
    public static boolean wolfSacrifice(ServerPlayer player) {
        // 0.6.65：伙伴还在读秒（没复活）—— 不再挡刀，这一下直接进倒地
        if (counting(player) || pending(player)) {
            return false;
        }
        if (player == null || !FrostwolfLink.isLinked(player)) {
            return false;
        }
        FrostwolfEntity wolf = WolfFollow.locate(player);
        // 变回宠物态（展出本体、关飞行、放回玩家皮）
        FrostwolfLink.setLinked(player, false);
        // 0.6.63：与九尾同一口径 —— 解合后玩家一次性回满；伙伴已倒下，
        // 之后没有挡刀的，再被致命一击才进倒地。
        player.getPersistentData().remove("jiuwei:hp_pin_until");
        player.setHealth(player.getMaxHealth());
        FoxRevive.markRefillWindow(player);
        com.mojang.logging.LogUtils.getLogger().info(
                "[挡刀] 霜风狼解合完成：{} 解合后血 {}/{} 读秒={}",
                player.getName().getString(), (int) player.getHealth(),
                (int) player.getMaxHealth(), counting(player) || pending(player));
        player.displayClientMessage(Component.literal("链接生命值见底 · 霜风狼替你倒下，"
                        + FoxRevive.secondsOf(FoxRevive.baseTicks(player)) + " 秒后归位")
                .withStyle(ChatFormatting.AQUA), false);
        if (player.level() instanceof net.minecraft.server.level.ServerLevel level) {
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.SNOWFLAKE,
                    player.getX(), player.getY() + 1.0D, player.getZ(), 40, 0.5D, 0.8D, 0.5D, 0.02D);
            level.playSound(null, player.blockPosition(), net.minecraft.sounds.SoundEvents.ENDER_DRAGON_HURT,
                    net.minecraft.sounds.SoundSource.PLAYERS, 0.8F, 0.7F);
        }
        if (wolf != null) {
            wolf.setInvisible(false);
            wolf.setParked(false);
            wolf.setNoAi(false);
            net.minecraft.world.damagesource.DamageSource src = wolf.damageSources().genericKill();
            wolf.hurt(src, Float.MAX_VALUE);
            if (wolf.isAlive()) {
                wolf.setHealth(0.0F);
                wolf.die(src);
            }
            if (wolf.isAlive()) {
                // 0.6.64：还有别的地方在拦死亡（未链接无敌 / 第三方守护）→ 直接抹掉实体，
                // 保证头像变灰 + 倒计时，不出现"人回满了、伙伴却还活着没进读秒"
                wolf.discard();
            }
            if (!counting(player) && !pending(player)) {
                startCountdown(player, "霜风狼替你倒下");
            }
            com.mojang.logging.LogUtils.getLogger().info(
                    "[挡刀] 霜风狼替死：{} 解合后血 {} 上限 {} · 伙伴={} 读秒={}",
                    player.getName().getString(), (int) player.getHealth(),
                    (int) player.getMaxHealth(), wolf.isAlive() ? "仍在" : "已死",
                    counting(player) || pending(player));
        } else {
            // 本体找不到：直接挂读秒，到点补生成一只
            startCountdown(player, "霜风狼替你倒下");
        }
        com.mojang.logging.LogUtils.getLogger().info("[复活] 链接生命值耗尽：霜风狼挡刀阵亡，已挂倒计时");
        return true;
    }
}
