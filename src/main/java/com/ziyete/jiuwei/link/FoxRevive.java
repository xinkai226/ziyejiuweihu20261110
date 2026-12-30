package com.ziyete.jiuwei.link;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

/**
 * 绑定九尾的复活：死了不丢，按维度等一段时间后在玩家身边重新站起来
 * （主世界 5 秒 / 辐射维度 60 秒，倒地期间杀怪、击杀敌对玩家、做任务都能减时间）。
 *
 * 时间戳记在玩家 NBT（jiuwei:fox_revive_at），所以下线再上也照样补；
 * 复活的狐狸沿用原来的肤色，并重新绑回同一个玩家。
 */
public final class FoxRevive {

    public static final String TAG_REVIVE_AT = "jiuwei:fox_revive_at";
    public static final String TAG_VARIANT = "jiuwei:fox_revive_variant";
    /** 到点但条件不满足（玩家还躺着 / 旁观 / 当前上场是霜风狼 / 被收起）：挂在这里等，不重读秒 */
    public static final String TAG_PEND = "jiuwei:fox_revive_pend";

    /**
     * 死亡后到复活的间隔：按维度算。
     * 主世界 5 秒（100 tick）；辐射维度 60 秒（1200 tick）；其他维度按 5 秒。
     *
     * 倒地期间可以"赎时间"：每杀 3 只怪 -1 秒，杀一个敌对玩家随机 -5~10 秒，
     * 完成一个任务 -5 秒；一路减到 0 就当场归位，不设下限。
     */
    public static final long DELAY = 100L;
    public static final long DELAY_RAD = 1200L;
    /** 每杀 N 只怪减 1 秒 */
    public static final int MOB_KILLS_PER_STEP = 3;
    public static final long DELAY_MOB_STEP = 60L;
    /** 杀一个敌对玩家随机减 5~10 秒 */
    public static final long DELAY_PVP_MIN = 100L;
    public static final long DELAY_PVP_MAX = 200L;
    /** 完成一个任务减 5 秒 */
    public static final long DELAY_QUEST = 100L;
    /** 倒地期间累计的怪物击杀数（每 3 只结算一次） */
    public static final String TAG_MOB_COUNT = "jiuwei:fox_revive_mob";

    /** 连续多少次（每秒 1 次）都摸不到才认定九尾真没了，避免区块卸载被误判成死亡 */
    private static final int MISS_CONFIRM = 3;
    private static final java.util.Map<java.util.UUID, Integer> MISS = new java.util.concurrent.ConcurrentHashMap<>();


    private FoxRevive() {}

    /** 九尾死了：给主人挂个倒计时 */
    public static void onBoundFoxDied(JiuweiFoxEntity fox) {
        if (!fox.isTame() || fox.getOwnerUUID() == null) {
            return;
        }
        net.minecraft.server.MinecraftServer server = fox.getServer();
        if (server == null) {
            return;
        }
        ServerPlayer owner = server.getPlayerList().getPlayer(fox.getOwnerUUID());
        if (owner == null) {
            return;
        }
        startCountdown(owner, fox.getVariant(), "九尾倒下了");
    }

    /** 主世界 5 秒、辐射维度 60 秒、其他维度 5 秒 */
    public static long baseTicks(ServerPlayer player) {
        if (player == null || player.level() == null) {
            return DELAY;
        }
        return player.level().dimension().location().getPath().equals("radiation_zone") ? DELAY_RAD : DELAY;
    }

    public static int secondsOf(long ticks) {
        return (int) Math.max(0L, (ticks + 19L) / 20L);
    }

    /** 开一轮复活倒计时（重复调用按"取更短的那个"处理，避免越挂越长） */
    public static void startCountdown(ServerPlayer player, int variant, String why) {
        long now = player.level().getGameTime();
        long at = now + baseTicks(player);
        long old = player.getPersistentData().getLong(TAG_REVIVE_AT);
        // 0.6.58：只有"上一轮还在读秒"时才取更短的那个（防越挂越长）；
        // 上一轮已经过期 / 已归位 / 挂在待放，就按完整时长重新计时 ——
        // 以前 old 是过期时间点也照 min，第二次死亡只剩 1 秒，看起来像"一死就起来"，
        // 用户报的"没进入复活"就是这条压出来的。
        if (old > now) {
            at = Math.min(at, old);
        }
        player.getPersistentData().putLong(TAG_REVIVE_AT, at);
        player.getPersistentData().remove(TAG_PEND);
        player.getPersistentData().putInt(TAG_VARIANT, variant);
        player.getPersistentData().remove(TAG_MOB_COUNT);
        long left = at - player.level().getGameTime();
        com.mojang.logging.LogUtils.getLogger().info(
                "[复活] 绑定九尾死亡，{} 秒后在玩家身边重生：{}", secondsOf(left), player.getName().getString());
        player.displayClientMessage(Component.literal(why + " · " + secondsOf(left) + " 秒后归位")
                .withStyle(ChatFormatting.LIGHT_PURPLE), true);
    }

    /** 倒计时还在走（还没到点） */
    /** 0.6.65：挡刀解合后的 3 tick 回满校正窗标记（原版死亡流程那一帧可能把回满覆盖掉） */
    public static final String TAG_REFILL_UNTIL = "jiuwei:refill_until";

    public static void markRefillWindow(ServerPlayer player) {
        long until = (player.getServer() == null ? 0L : player.getServer().getTickCount()) + 3L;
        player.getPersistentData().putLong(TAG_REFILL_UNTIL, until);
    }

    public static boolean counting(ServerPlayer player) {
        long at = player.getPersistentData().getLong(TAG_REVIVE_AT);
        return at > 0L && player.level() != null && at > player.level().getGameTime();
    }

    /**
     * 还没归位：正在读秒，或已经到点但玩家还躺着 / 在旁观 / 当前上场是霜风狼 / 被收起，
     * 于是挂在"待放"里等（0.6.41）。
     */
    public static boolean pending(ServerPlayer player) {
        return counting(player) || player.getPersistentData().getBoolean(TAG_PEND);
    }

    public static int secondsLeft(ServerPlayer player) {
        long at = player.getPersistentData().getLong(TAG_REVIVE_AT);
        if (at <= 0L || player.level() == null) {
            return 0;
        }
        return secondsOf(at - player.level().getGameTime());
    }

    /**
     * 减时间：只在九尾倒地期间有效。
     * 减到 0（或负数）就把时间点挪到"现在"，下一个 tick 当场归位——不设下限。
     */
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
                "[复活] 减时间 {} tick（{}）：{} 现在剩 {} 秒",
                ticks, why, player.getName().getString(), secondsOf(at - now));
        player.displayClientMessage(Component.literal(
                        "九尾复活 -" + secondsOf(ticks) + " 秒 · 还差 " + secondsOf(at - now) + " 秒")
                .withStyle(ChatFormatting.AQUA), true);
    }

    /** 杀掉一只敌对生物：攒够 3 只减 1 秒 */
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

    /** 杀掉一个敌对玩家：随机减 5~10 秒 */
    public static void onPvpKilled(ServerPlayer player) {
        if (!counting(player)) {
            return;
        }
        long cut = DELAY_PVP_MIN + player.getRandom().nextInt((int) (DELAY_PVP_MAX - DELAY_PVP_MIN + 1L));
        reduce(player, cut, "击杀敌对玩家");
    }

    /** 完成一个任务：减 5 秒 */
    public static void onQuestDone(ServerPlayer player) {
        reduce(player, DELAY_QUEST, "完成任务");
    }

    /**
     * 每 tick 看一眼：到点了就在玩家身边重新生成。
     *
     * 0.6.41 拆成两段（用户口径）：
     * - 读秒那段不因为换伙伴而冻结：狼上场时九尾照样读完，读完挂"待放"，切回九尾再放；
     * - "丢了没"的兜底只在本伙伴上场时跑。狼上场时九尾是按快照收着的，去世界里找必然找不到，
     *   以前就是靠"狼上场就整体 return"挡住的；现在只挡兜底，不挡读秒。
     */
    public static void tick(ServerPlayer player) {
        long at = player.getPersistentData().getLong(TAG_REVIVE_AT);
        if (at <= 0L) {
            // 已到点但条件不满足，挂在这里等：条件一满足立刻放
            if (player.getPersistentData().getBoolean(TAG_PEND)) {
                releasePend(player);
                return;
            }
            // 没挂表：只有九尾是当前上场、玩家活着且非旁观，才做"丢了没"的兜底
            if (Companions.isWolf(player) || player.isSpectator() || !player.isAlive()) {
                return;
            }
            if (player.tickCount % 100 == 0) {
                FoxBinding.pruneDuplicates(player);
            }
            watchMissing(player);
            return;
        }
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }
        if (level.getGameTime() < at) {
            return;   // 读秒中：谁上场都照走，不冻结
        }
        player.getPersistentData().remove(TAG_REVIVE_AT);
        player.getPersistentData().putBoolean(TAG_PEND, true);
        releasePend(player);
    }

    /**
     * 到点后能不能真的放出来：玩家活着、非旁观、没被收起、九尾是当前上场伙伴。
     * 缺任何一条都继续挂"待放"，<b>不重读秒</b>（0.6.41）。
     */
    private static void releasePend(ServerPlayer player) {
        if (!player.isAlive() || player.isSpectator() || FoxPark.isParked(player)) {
            return;
        }
        if (Companions.isWolf(player)) {
            return;   // 当前上场是霜风狼：等切回九尾再放
        }
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }
        // 跨维度搬运刚完成：实体表还在刷新，这时候补生成必然多出一只
        if (FoxFollow.justTransferred()) {
            return;
        }
        player.getPersistentData().remove(TAG_PEND);
        // 世界里有活的就直接叫回来，没有才补新的（respawnAt 内部已按这个顺序处理）
        respawnAt(player);
    }


    /**
     * 兜底：绑定记录还在，但世界里的那只已经没了（/kill、被别的模组 discard、瞬间清除都走这条。
     * 这类清场不一定发 LivingDeathEvent，光靠死亡事件会漏），这里自己补 3 秒倒计时。
     */
    private static void watchMissing(ServerPlayer player) {
        if (player.tickCount % 20 != 0) {
            return;
        }
        // 0.6.16：主人离线满 60 秒 / 切旁观者 → 狐狸被主动移出世界，别当成"丢了"再补一只
        if (FoxPark.isParked(player)) {
            return;
        }
        java.util.UUID uuid = FoxBinding.getBoundUUID(player);
        if (uuid == null) {
            return;
        }
        // 跨维度搬运途中的"查不到"是假丢失，别在这里挂倒计时
        if (FoxFollow.justTransferred()) {
            return;
        }
        // 先按"最后已知坐标"把区块读起来真查一遍：区块卸载时实体表里没有它，
        // 但实体本身还在存档里 —— 以前这里直接当死亡，面板就一闪一闪地"九尾没了"
        if (FoxFollow.locate(player) != null) {
            MISS.remove(uuid);
            return;
        }
        if (FoxBinding.findAnywhere(player) != null) {
            MISS.remove(uuid);
            return;
        }
        // 连续 3 次（约 3 秒）都摸不到才算真丢，单次查不到可能只是区块还没回来
        int miss = MISS.merge(uuid, 1, Integer::sum);
        if (miss < MISS_CONFIRM) {
            return;
        }
        MISS.remove(uuid);
        com.mojang.logging.LogUtils.getLogger().info(
                "[复活] 绑定九尾不在世界里（可能是 /kill 或被别的模组清掉），开始按维度挂倒计时：{}",
                player.getName().getString());
        startCountdown(player, player.getPersistentData().getInt(TAG_VARIANT), "九尾不见了");
    }

    /** 登录时兜底：绑定记录还在，但那只已经不在了 */
    public static void checkOnLogin(ServerPlayer player) {
        // 0.6.16：先按"离线时长"决定要不要进入停放态，再看狐狸在不在
        FoxPark.onLogin(player);
        if (FoxPark.isParked(player)) {
            return;
        }
        if (FoxBinding.getBoundUUID(player) == null) {
            return;
        }
        if (FoxBinding.findAnywhere(player) != null) {
            return;
        }
        if (!player.getPersistentData().contains(TAG_REVIVE_AT)) {
            startCountdown(player, player.getPersistentData().getInt(TAG_VARIANT), "九尾暂时不在");
        }
    }

    /**
     * 链接生命值被打空：不是玩家阵亡，是九尾替玩家倒下。
     * 流程：立刻解除链接（变回玩家、还原链接前血量）-> 让本体真死一次（触发上面的 3 秒倒计时）-> 到点归位。
     */
    public static boolean foxSacrifice(ServerPlayer player) {
        // 0.6.65：伙伴还在读秒（没复活）—— 不再挡刀，这一下直接进倒地
        if (counting(player) || pending(player)) {
            return false;
        }
        if (!LinkState.isLinked(player)) {
            return false;
        }
        JiuweiFoxEntity fox = FoxBinding.getBound(player);
        if (fox == null) {
            fox = FoxBinding.findAnywhere(player);
        }
        // 变回玩家形态（setLinked(false) 会展出来、关飞行、还原链接前生命值，最低留 1 点）
        // 0.6.65：挡刀解合 —— 不还原链接前的血量，直接回满；当帧也不补回本体
        LinkState.detachForSacrifice(player);
        // 0.6.63：挡刀成功 = 玩家一次性回满（解合 -> 伙伴读秒 -> 人回满），
        // 不再压 20%，也不再加压血锁；伙伴已经倒下，之后再死才进倒地。
        player.getPersistentData().remove("jiuwei:hp_pin_until");
        player.setHealth(player.getMaxHealth());
        markRefillWindow(player);
        com.mojang.logging.LogUtils.getLogger().info(
                "[挡刀] 解合完成：{} 解合后血 {}/{} 读秒={}",
                player.getName().getString(), (int) player.getHealth(),
                (int) player.getMaxHealth(), counting(player) || pending(player));
        player.displayClientMessage(Component.literal("链接生命值见底 · 九尾替你倒下，"
                        + secondsOf(baseTicks(player)) + " 秒后归位")
                .withStyle(ChatFormatting.LIGHT_PURPLE), false);
        if (player.level() instanceof ServerLevel level) {
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.SOUL_FIRE_FLAME,
                    player.getX(), player.getY() + 1.0D, player.getZ(), 40, 0.5D, 0.8D, 0.5D, 0.02D);
            level.playSound(null, player.blockPosition(), net.minecraft.sounds.SoundEvents.ENDER_DRAGON_HURT,
                    net.minecraft.sounds.SoundSource.PLAYERS, 0.8F, 0.7F);
        }
        if (fox != null) {
            fox.setInvisible(false);
            fox.setNoAi(false);
            net.minecraft.world.damagesource.DamageSource src = fox.damageSources().genericKill();
            fox.hurt(src, Float.MAX_VALUE);
            if (fox.isAlive()) {
                fox.setHealth(0.0F);
                fox.die(src);
            }
            if (fox.isAlive()) {
                // 0.6.64：还有别的地方在拦死亡（未链接无敌 / 第三方守护）→ 直接抹掉实体，
                // 保证头像变灰 + 倒计时，不出现"人回满了、伙伴却还活着没进读秒"
                fox.discard();
            }
            if (!counting(player) && !pending(player)) {
                startCountdown(player, player.getPersistentData().getInt(TAG_VARIANT), "九尾替你倒下");
            }
            com.mojang.logging.LogUtils.getLogger().info(
                    "[挡刀] 九尾替死：{} 解合后血 {} 上限 {} · 伙伴={} 读秒={}",
                    player.getName().getString(), (int) player.getHealth(),
                    (int) player.getMaxHealth(), fox.isAlive() ? "仍在" : "已死",
                    counting(player) || pending(player));
        } else {
            // 本体找不到：直接挂倒计时，tick 到点会补生成一只
            startCountdown(player, player.getPersistentData().getInt(TAG_VARIANT), "九尾替你倒下");
        }
        com.mojang.logging.LogUtils.getLogger().info("[复活] 链接生命值耗尽：九尾挡刀阵亡，已挂倒计时");
        return true;
    }

    /** 立刻在玩家身边补一只（取消链接发现本体不见了时用） */
    public static void respawnAt(ServerPlayer player) {        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }
        if (FoxFollow.justTransferred()) {
            return;
        }
        // 全维度先找一遍：找得到就把它叫回来，别再补新体（补了就是两只）
        JiuweiFoxEntity anywhere = FoxBinding.findAnywhere(player);
        if (anywhere != null && anywhere.isAlive()) {
            FoxBinding.bind(player, anywhere);
            anywhere.setInvisible(false);
            anywhere.setNoAi(false);
            if (anywhere.level() != level) {
                FoxFollow.pull(player, false);
            } else {
                anywhere.teleportNear(player, 2.0D);
            }
            return;
        }
        FoxBinding.pruneDuplicates(player);
        int variant = player.getPersistentData().contains(TAG_VARIANT)
                ? player.getPersistentData().getInt(TAG_VARIANT) : 0;
        spawnNear(player, level, variant);
    }

    private static void spawnNear(ServerPlayer player, ServerLevel level, int variant) {
        BlockPos base = player.blockPosition();
        double x = player.getX();
        double y = player.getY();
        double z = player.getZ();
        // 找一个能站的两格高位置，找不到就落在脚下
        outer:
        for (int r = 0; r <= 3; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    BlockPos feet = base.offset(dx, 0, dz);
                    if (level.isEmptyBlock(feet) && level.isEmptyBlock(feet.above())
                            && level.getBlockState(feet.below()).isSolid()) {
                        x = feet.getX() + 0.5D;
                        y = feet.getY();
                        z = feet.getZ() + 0.5D;
                        break outer;
                    }
                }
            }
        }

        JiuweiFoxEntity fox = JiuweiMod.JIUWEI_FOX.get().create(level);
        if (fox == null) {
            return;
        }
        fox.moveTo(x, y, z, player.getYRot(), 0.0F);
        fox.setTame(true);
        fox.setOwnerUUID(player.getUUID());
        fox.setVariant(variant);
        fox.setPersistenceRequired();
        // 走"被拦也能强写"的入口：Desiderio 那类维度会把普通 addFreshEntity 直接取消
        if (!FoxFollow.forceAdd(level, fox)) {
            com.mojang.logging.LogUtils.getLogger().warn("[复活] 这一维度拒绝了九尾补生成（{}）",
                    level.dimension().location());
        }
        FoxBinding.bind(player, fox);

        // 玩家正处在合体形态时，这只本体同样要藏起来（不然会看到两只九尾）
        if (LinkState.isLinked(player)) {
            fox.setInvisible(true);
            fox.setNoAi(true);
        }

        // 吟唱归位：先响一段吟唱，再落灵魂火
        level.playSound(null, x, y, z, net.minecraft.sounds.SoundEvents.EVOKER_CAST_SPELL,
                net.minecraft.sounds.SoundSource.PLAYERS, 0.9F, 1.0F);
        level.playSound(null, x, y, z, net.minecraft.sounds.SoundEvents.BEACON_ACTIVATE,
                net.minecraft.sounds.SoundSource.PLAYERS, 0.8F, 1.4F);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.SOUL_FIRE_FLAME,
                x, y + 1.0D, z, 30, 0.4D, 0.6D, 0.4D, 0.02D);
        com.mojang.logging.LogUtils.getLogger().info("[复活] 九尾吟唱归位，回到 {} 身边，坐标 ({}, {}, {})", player.getName().getString(), x, y, z);
        player.displayClientMessage(Component.literal(LinkState.isLinked(player)
                        ? "九尾已归位（合体状态看不见，按 J 解除链接）"
                        : "九尾吟唱归位 · 已回到你身边")
                .withStyle(ChatFormatting.LIGHT_PURPLE), true);
    }

}
