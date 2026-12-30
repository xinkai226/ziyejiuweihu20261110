package com.ziyete.jiuwei.link;

import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.server.level.ServerPlayer;

/**
 * 0.6.16：玩家真死后的「重生倒计时」。
 * <p>
 * 主世界 5 秒、辐射维度 60 秒；这段时间点重生生不进去（拦截 PERFORM_RESPAWN），
 * 到点服务端主动帮他重生，不需要玩家一直点按钮。
 * <p>
 * 累计减秒：沿用九尾复活同一套来源（每杀 3 只怪 -3 秒、击杀敌对玩家 -5~10 秒、完成任务 -5 秒），
 * 存活期间攒成额度（最多抵 60 秒），真死时一次性抵扣，扣到 0 就秒回。
 */
public final class PlayerRevive {

    public static final String TAG_AT = "jiuwei:player_revive_at";
    /** 存活期攒下来的减秒额度（tick），死亡时抵扣一次 */
    public static final String TAG_CREDIT = "jiuwei:player_revive_credit";

    public static final long DELAY = 100L;
    public static final long DELAY_RAD = 1200L;
    public static final long CREDIT_CAP = 1200L;
    /** 每杀 N 只怪 -3 秒 */
    public static final long CREDIT_MOB_STEP = 60L;
    /** 击杀敌对玩家 -5~10 秒 */
    public static final long CREDIT_PVP_MIN = 100L;
    public static final long CREDIT_PVP_MAX = 200L;
    /** 完成任务 -5 秒 */
    public static final long CREDIT_QUEST = 100L;
    public static final String TAG_MOB_COUNT = "jiuwei:player_revive_mob";

    private PlayerRevive() {
    }

    /** 死亡维度决定基础秒数：辐射维度 60 秒，其余 5 秒 */
    public static long baseTicks(ServerPlayer player) {
        if (player == null || player.level() == null) {
            return DELAY;
        }
        return player.level().dimension().location().getPath().equals("radiation_zone") ? DELAY_RAD : DELAY;
    }

    public static int secondsOf(long ticks) {
        return (int) Math.max(0L, (ticks + 19L) / 20L);
    }

    /** 真死这一下开倒计时（快速复苏顶掉死亡时不会走到这里） */
    public static void onDeath(ServerPlayer player) {
        CompoundTag data = player.getPersistentData();
        long base = baseTicks(player);
        long credit = Math.min(Math.max(0L, data.getLong(TAG_CREDIT)), base);
        long now = player.level().getGameTime();
        data.putLong(TAG_AT, now + base - credit);
        data.putLong(TAG_CREDIT, 0L);
        data.remove(TAG_MOB_COUNT);
        com.mojang.logging.LogUtils.getLogger().info(
                "[玩家重生] {} 真死，{} 秒后可重生（基础 {} 秒，抵 {} 秒）",
                player.getName().getString(), secondsOf(base - credit), secondsOf(base), secondsOf(credit));
        player.displayClientMessage(Component.literal(
                "重生冷却 " + secondsOf(base - credit) + " 秒").withStyle(ChatFormatting.DARK_RED), false);
    }

    /** 还在冷却里（这次重生请求要挡掉） */
    public static boolean blocked(ServerPlayer player) {
        CompoundTag data = player.getPersistentData();
        long at = data.getLong(TAG_AT);
        if (at <= 0L || player.level() == null) {
            return false;
        }
        return player.level().getGameTime() < at;
    }

    public static int secondsLeft(ServerPlayer player) {
        CompoundTag data = player.getPersistentData();
        long at = data.getLong(TAG_AT);
        if (at <= 0L || player.level() == null) {
            return 0;
        }
        return secondsOf(at - player.level().getGameTime());
    }

    public static void clear(ServerPlayer player) {
        player.getPersistentData().remove(TAG_AT);
    }

    /** 被挡下时给一句提示（死亡界面上能看到 actionbar） */
    public static void notifyWait(ServerPlayer player) {
        int left = secondsLeft(player);
        player.displayClientMessage(Component.literal("重生冷却中 · 还差 " + left + " 秒")
                .withStyle(ChatFormatting.RED), true);
    }

    /** 存活的每一 tick：到点就主动重生；顺手每秒刷一次倒计时提示 */
    public static void tick(ServerPlayer player) {
        CompoundTag data = player.getPersistentData();
        long at = data.getLong(TAG_AT);
        if (at <= 0L) {
            return;
        }
        if (player.isAlive()) {
            // 第三方模组原地复活了：冷却作废
            clear(player);
            return;
        }
        long now = player.level() == null ? 0L : player.level().getGameTime();
        if (now < at) {
            if (now % 20L == 0L) {
                notifyWait(player);
            }
            return;
        }
        clear(player);
        com.mojang.logging.LogUtils.getLogger().info(
                "[玩家重生] {} 冷却结束，自动重生", player.getName().getString());
        if (player.connection != null) {
            player.connection.handleClientCommand(
                    new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
        }
    }

    // ---- 累计减秒（存活期攒，死亡时抵） ----

    public static void addCredit(ServerPlayer player, long ticks, String why) {
        if (player == null || ticks <= 0L) {
            return;
        }
        CompoundTag data = player.getPersistentData();
        long cur = Math.max(0L, data.getLong(TAG_CREDIT));
        long next = Math.min(CREDIT_CAP, cur + ticks);
        data.putLong(TAG_CREDIT, next);
        player.displayClientMessage(Component.literal(
                "重生冷却额度 +" + secondsOf(ticks) + " 秒（" + why + "）· 当前 "
                        + secondsOf(next) + " 秒").withStyle(ChatFormatting.AQUA), true);
    }

    /** 杀一只敌对生物：每 3 只 -3 秒 */
    public static void onMobKilled(ServerPlayer player) {
        CompoundTag data = player.getPersistentData();
        int n = data.getInt(TAG_MOB_COUNT) + 1;
        if (n >= 3) {
            data.putInt(TAG_MOB_COUNT, n - 3);
            addCredit(player, CREDIT_MOB_STEP, "杀怪 3 只");
        } else {
            data.putInt(TAG_MOB_COUNT, n);
        }
    }

    /** 击杀敌对玩家：-5~10 秒 */
    public static void onPvpKilled(ServerPlayer player) {
        long cut = CREDIT_PVP_MIN + player.getRandom().nextInt((int) (CREDIT_PVP_MAX - CREDIT_PVP_MIN + 1L));
        addCredit(player, cut, "击杀敌对玩家");
    }

    /** 完成任务：-5 秒 */
    public static void onQuestDone(ServerPlayer player) {
        addCredit(player, CREDIT_QUEST, "完成任务");
    }
}
