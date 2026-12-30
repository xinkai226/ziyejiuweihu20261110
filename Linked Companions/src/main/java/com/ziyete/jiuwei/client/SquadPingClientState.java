package com.ziyete.jiuwei.client;

import java.util.ArrayList;
import java.util.List;

/**
 * 队伍标注（客户端这一侧的缓存）。
 *
 * 服务端 PingSyncPacket 整份发过来，这里只存"谁标的、什么类型、在哪 / 跟着哪个实体"。
 * 敌人标注带 entityId：每帧按实体当前位置画，怪跑了标注跟着跑。
 */
public final class SquadPingClientState {

    public static final int TYPE_POINT = 0;
    public static final int TYPE_ENEMY = 1;

    /** owner = 标的人；x/y/z 是标记时的位置；entityId 0 = 纯地点 */
    public record Mark(String owner, double x, double y, double z, int type, int entityId) {}

    private static volatile List<Mark> marks = List.of();

    private SquadPingClientState() {}

    public static void apply(List<com.ziyete.jiuwei.link.SquadPings.Ping> pings) {
        List<Mark> out = new ArrayList<>(pings == null ? 0 : pings.size());
        if (pings != null) {
            for (com.ziyete.jiuwei.link.SquadPings.Ping p : pings) {
                out.add(new Mark(p.owner(), p.x(), p.y(), p.z(), p.type(), p.entityNetId()));
            }
        }
        marks = out;
    }

    public static List<Mark> marks() {
        return marks;
    }

    public static void clear() {
        marks = List.of();
    }
}
