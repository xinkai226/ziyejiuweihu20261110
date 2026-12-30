package com.ziyete.jiuwei.client;

/**
 * 取消投票在客户端的镜像：只为了背包面板那颗按钮知道"我投过没有"。
 *
 * 没投过 → 按钮写「取消任务」；投过 → 按钮变绿写「撤销同意」，再点一下就是撤自己那一票。
 * 票数本身也一起同步，按钮上顺带显示"已同意 x/y（需 n）"。
 */
public final class QuestVoteClientState {

    private static boolean voted;
    private static int yes;
    private static int total;
    private static int required;

    private QuestVoteClientState() {}

    public static void apply(boolean votedIn, int yesIn, int totalIn, int requiredIn) {
        voted = votedIn;
        yes = yesIn;
        total = totalIn;
        required = requiredIn;
    }

    public static void clear() {
        apply(false, 0, 0, 0);
    }

    /** 我这一票算不算已经投了 */
    public static boolean isVoted() {
        return voted;
    }

    /** 队伍里正在投票（单人任务、红衣学姐任务都不算） */
    public static boolean inProgress() {
        return total > 1 && required > 1;
    }

    public static int yesCount() {
        return yes;
    }

    public static int totalCount() {
        return total;
    }

    public static int requiredCount() {
        return required;
    }
}
