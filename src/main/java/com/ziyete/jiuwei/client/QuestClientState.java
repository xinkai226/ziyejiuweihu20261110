package com.ziyete.jiuwei.client;

import net.minecraft.core.BlockPos;

/**
 * 客户端这份"当前任务"的副本：服务端在任务开始 / 击杀 +1 / 阶段切换 / 取消 / 完成时推下来，
 * 打开背包时也会主动问一次。背包里的任务面板只认这里的数据。
 */
public final class QuestClientState {

    private static boolean active;
    private static int phase;
    private static int kills;
    private static int target;
    private static BlockPos clothes = BlockPos.ZERO;
    private static boolean canCancel;
    private static String owner = "";
    private static String title = "";
    private static String line1 = "";
    private static String line2 = "";
    private static String line3 = "";

    private QuestClientState() {}

    public static void apply(boolean activeIn, int phaseIn, int killsIn, int targetIn,
                             BlockPos posIn, boolean canCancelIn, String ownerIn) {
        apply(activeIn, phaseIn, killsIn, targetIn, posIn, canCancelIn, ownerIn, "", "", "", "");
    }

    public static void apply(boolean activeIn, int phaseIn, int killsIn, int targetIn,
                             BlockPos posIn, boolean canCancelIn, String ownerIn,
                             String titleIn, String l1, String l2, String l3) {
        title = titleIn == null ? "" : titleIn;
        line1 = l1 == null ? "" : l1;
        line2 = l2 == null ? "" : l2;
        line3 = l3 == null ? "" : l3;
        active = activeIn && targetIn > 0;
        phase = phaseIn;
        kills = killsIn;
        target = targetIn;
        clothes = posIn == null ? BlockPos.ZERO : posIn;
        canCancel = canCancelIn;
        owner = ownerIn == null ? "" : ownerIn;
    }

    public static void clear() {
        active = false;
        phase = 0;
        kills = 0;
        target = 0;
        clothes = BlockPos.ZERO;
        canCancel = false;
        owner = "";
        title = "";
        line1 = "";
        line2 = "";
        line3 = "";
    }

    public static boolean isActive() {
        return active;
    }

    public static int getPhase() {
        return phase;
    }

    public static int getKills() {
        return kills;
    }

    public static int getTarget() {
        return target;
    }

    public static BlockPos getClothes() {
        return clothes;
    }

    public static boolean canCancel() {
        return canCancel;
    }

    public static String getOwner() {
        return owner;
    }

    public static String getTitle() {
        return title;
    }

    public static String getLine1() {
        return line1;
    }

    public static String getLine2() {
        return line2;
    }

    public static String getLine3() {
        return line3;
    }
}

