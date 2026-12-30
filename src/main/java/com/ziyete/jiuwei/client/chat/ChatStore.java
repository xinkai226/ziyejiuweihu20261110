package com.ziyete.jiuwei.client.chat;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraftforge.client.event.ClientChatReceivedEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 自绘聊天面板的消息缓存。
 *
 * 不碰原版 ChatComponent 的内部状态：原版只负责收包和发消息，显示层整体换成我们自己的。
 * 分两个频道桶：
 *  - ALL  公共聊天 + 系统消息 + 游戏信息
 *  - TEAM 同队玩家的发言 + 含队伍关键词的系统播报
 */
public class ChatStore {

    public static final int MAX_LINES = 200;

    public enum Channel { ALL, TEAM }

    public static class Line {
        public final String text;
        public final int color;
        public final boolean team;
        public final long time;
        public final boolean system;

        public Line(String text, int color, boolean team, boolean system) {
            this.text = text;
            this.color = color;
            this.team = team;
            this.system = system;
            this.time = System.currentTimeMillis();
        }
    }

    private static final List<Line> ALL_LINES = new ArrayList<>();
    private static final List<Line> TEAM_LINES = new ArrayList<>();

    /** 下一条"自己发的"消息该不该归到队伍频道：发之前由发送入口设置，收回来时用掉 */
    private static boolean selfNextTeam = false;

    public static synchronized void expectSelfTeam(boolean b) {
        selfNextTeam = b;
    }

    private static final String[] TEAM_WORDS = {
            "小队", "队伍", "队友", "组队", "队长", "入队", "退队"
    };

    public static synchronized void clear() {
        ALL_LINES.clear();
        TEAM_LINES.clear();
    }

    public static synchronized void push(String text, int color, boolean team, boolean system) {
        if (text == null) return;
        Line l = new Line(text, color, team, system);
        ALL_LINES.add(l);
        if (team) TEAM_LINES.add(l);
        trim(ALL_LINES);
        trim(TEAM_LINES);
    }

    private static void trim(List<Line> list) {
        while (list.size() > MAX_LINES) list.remove(0);
    }

    public static synchronized List<Line> lines(Channel ch) {
        return ch == Channel.TEAM ? new ArrayList<>(TEAM_LINES) : new ArrayList<>(ALL_LINES);
    }

    public static synchronized int size(Channel ch) {
        return ch == Channel.TEAM ? TEAM_LINES.size() : ALL_LINES.size();
    }

    public static boolean containsTeamWord(String s) {
        if (s == null) return false;
        for (String w : TEAM_WORDS) if (s.contains(w)) return true;
        return false;
    }

    // ------------------------------------------------------------- 事件入口

    public static void onChat(ClientChatReceivedEvent event) {
        if (event == null || event.getMessage() == null) return;
        String plain = event.getMessage().getString();
        if (plain == null || plain.isEmpty()) return;

        boolean system = event.getSender() == null;
        boolean team = false;

        UUID sender = event.getSender();
        if (sender != null) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null && mc.player.getUUID().equals(sender)) {
                // 自己发的：按发送时选的频道算，不再一律当队伍消息
                team = selfNextTeam;
                selfNextTeam = false;
            } else {
                team = sameTeam(sender);
            }
        }
        if (!team && system && inAnySquad() && containsTeamWord(plain)) {
            team = true;
        }

        int color = 0xFFFFFF;
        if (system) color = 0xAAAAAA;
        push(plain, color, team, system);
    }

    /**
     * 判断这个发消息的人是不是"自己人"。
     *
     * 以前只比计分板队伍名字，服务器一旦把所有玩家塞进同一个队伍（很多插件会这么做），
     * 队伍频道就变成"全部频道"，谁说话都能看见——玩家反馈的就是这个。
     * 现在按三级判定，越靠前越准：
     *   1) 九尾小队名单（服务端 SquadSyncPacket 同步过来的 members）
     *   2) config/jiuwei-squad.txt 白名单里双方都有名字
     *   3) 计分板同队，但只认九尾自己建的 "jw_" 队伍
     */
    private static boolean sameTeam(UUID sender) {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null || mc.level == null) return false;
            String name = nameOf(mc, sender);
            if (name.isEmpty()) return false;
            String me = mc.player.getName().getString();

            for (String m : com.ziyete.jiuwei.client.SquadClientState.members()) {
                if (m != null && m.equalsIgnoreCase(name)) return true;
            }

            try {
                if (com.ziyete.jiuwei.link.Squad.inWhitelist(me)
                        && com.ziyete.jiuwei.link.Squad.inWhitelist(name)) {
                    return true;
                }
            } catch (Exception ignored) {
            }

            var info = mc.getConnection() == null ? null : mc.getConnection().getPlayerInfo(sender);
            var myTeam = mc.player.getTeam();
            if (info != null && info.getTeam() != null && myTeam != null) {
                String a = myTeam.getName();
                String b = info.getTeam().getName();
                if (a != null && a.equals(b) && a.startsWith("jw_")) return true;
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    /** 自己有没有队伍：九尾小队，或自己在一个 jw_ 计分板队伍里 */
    public static boolean inAnySquad() {
        try {
            if (com.ziyete.jiuwei.client.SquadClientState.hasSquad()) return true;
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null) return false;
            var t = mc.player.getTeam();
            return t != null && t.getName() != null && t.getName().startsWith("jw_");
        } catch (Exception e) {
            return false;
        }
    }

    private static String nameOf(Minecraft mc, UUID id) {
        try {
            var info = mc.getConnection() == null ? null : mc.getConnection().getPlayerInfo(id);
            return info == null ? "" : info.getProfile().getName();
        } catch (Exception e) {
            return "";
        }
    }

    public static String plain(Component c) {
        return c == null ? "" : c.getString();
    }
}
