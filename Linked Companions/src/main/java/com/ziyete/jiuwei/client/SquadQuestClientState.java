package com.ziyete.jiuwei.client;

import java.util.ArrayList;
import java.util.List;

/**
 * "队友在做什么任务"的客户端缓存。
 *
 * 服务端把队友接的任务通过 SquadQuestPacket 广播过来，这里按主人名去重，
 * 每条 120 秒过期（任务卡本来也是临时的，别一直挂在屏幕上）。
 */
public final class SquadQuestClientState {

    /** 一条队友任务 */
    public record Entry(String owner, String title, String line, int kills, int target, long expireAt) {
        public String progress() {
            if (target <= 0) {
                return line;
            }
            return line.isEmpty() ? (kills + "/" + target) : (line + " · " + kills + "/" + target);
        }
    }

    private static final long LIFE_MS = 120_000L;
    private static final int MAX = 3;
    private static volatile List<Entry> entries = List.of();

    private SquadQuestClientState() {}

    public static void apply(String owner, String title, String line, int kills, int target) {
        if (owner == null || owner.isEmpty()) {
            return;
        }
        // 空标题 = 任务结束 / 取消：把这个人那条从 HUD 上摘掉
        if (title == null || title.isEmpty()) {
            List<Entry> cut = new ArrayList<>(entries);
            if (cut.removeIf(e -> e.owner().equalsIgnoreCase(owner))) {
                entries = List.copyOf(cut);
            }
            return;
        }
        long expire = System.currentTimeMillis() + LIFE_MS;
        List<Entry> next = new ArrayList<>(entries);
        next.removeIf(e -> e.owner().equalsIgnoreCase(owner));
        next.add(new Entry(owner, title, line == null ? "" : line, kills, target, expire));
        while (next.size() > MAX) {
            next.remove(0);
        }
        entries = List.copyOf(next);
    }

    /** 当前还有效的队友任务（顺手清过期） */
    public static List<Entry> active() {
        List<Entry> all = entries;
        if (all.isEmpty()) {
            return List.of();
        }
        long now = System.currentTimeMillis();
        List<Entry> live = new ArrayList<>(all.size());
        boolean changed = false;
        for (Entry e : all) {
            if (e.expireAt() > now) {
                live.add(e);
            } else {
                changed = true;
            }
        }
        if (changed) {
            entries = List.copyOf(live);
        }
        return live;
    }

    public static void clear() {
        entries = List.of();
    }
}
