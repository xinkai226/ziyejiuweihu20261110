package com.ziyete.jiuwei.client;

import java.util.List;

/** 队伍状态（服务端 SquadSyncPacket 写进来）：面板画成员、HUD 画/画不出四个人、收到邀请提示 */
public final class SquadClientState {

    private static volatile String leader = "";
    private static volatile List<String> members = List.of();
    private static volatile List<com.ziyete.jiuwei.network.JiuweiNetwork.SquadRow> rows = List.of();
    private static volatile int max = 4;
    private static volatile String inviteFrom = "";
    private static volatile int inviteSeconds = 0;

    private SquadClientState() {}

    public static void apply(String leaderName, List<com.ziyete.jiuwei.network.JiuweiNetwork.SquadRow> r,
                             int maxSize, String from, int seconds) {
        leader = leaderName == null ? "" : leaderName;
        rows = r == null ? List.of() : r;
        java.util.List<String> names = new java.util.ArrayList<>(rows.size());
        for (com.ziyete.jiuwei.network.JiuweiNetwork.SquadRow row : rows) {
            names.add(row.name);
        }
        members = names;
        max = Math.max(1, maxSize);
        inviteFrom = from == null ? "" : from;
        inviteSeconds = seconds;
    }

    /** 退队 / 退出世界时整块清掉，左下角那条名单立刻消失 */
    public static void clear() {
        leader = "";
        members = List.of();
        rows = List.of();
        inviteFrom = "";
        inviteSeconds = 0;
    }

    public static boolean hasSquad() {
        return !members.isEmpty();
    }

    public static String leader() {
        return leader;
    }

    public static List<String> members() {
        return members;
    }

    public static int max() {
        return max;
    }

    public static boolean isLeader(String myName) {
        return myName != null && myName.equalsIgnoreCase(leader);
    }

    /** 收到的邀请来自谁（空 = 没有邀请） */
    public static String inviteFrom() {
        return inviteFrom;
    }

    public static int inviteSeconds() {
        return inviteSeconds;
    }

    /** 左下角最多显示 4 个，超出的只靠身上蓝框认 */
    public static List<String> hudMembers() {
        List<String> m = members;
        return m.size() <= 4 ? m : m.subList(0, 4);
    }

    /** 左下角要画的 4 行数据（名字 + 血量 + 护甲板，都是服务端采的） */
    public static List<com.ziyete.jiuwei.network.JiuweiNetwork.SquadRow> hudRows() {
        List<com.ziyete.jiuwei.network.JiuweiNetwork.SquadRow> r = rows;
        return r.size() <= 4 ? r : r.subList(0, 4);
    }
}
