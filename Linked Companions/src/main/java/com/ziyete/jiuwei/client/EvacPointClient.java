package com.ziyete.jiuwei.client;

import net.minecraft.client.Minecraft;

import java.util.List;

/**
 * 客户端这份"我的撤离点表"，由 EvacPointsPacket 推过来，服务端已经按可见性筛过：
 * 绿色的全服都有，黄色的只会有本人和同队的那几个点。
 */
public final class EvacPointClient {

    private static String dimension = "minecraft:overworld";
    private static List<int[]> points = List.of();

    private EvacPointClient() {}

    public static void apply(String dim, List<int[]> list) {
        dimension = dim;
        points = list;
        refresh();
    }

    public static String dimension() {
        return dimension;
    }

    public static List<int[]> points() {
        return points;
    }

    /** 附近（水平 + 高度一起算）最近的一个撤离点，超出 range 返回 null */
    public static int[] nearest(double range) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            return null;
        }
        if (!mc.level.dimension().location().toString().equals(dimension)) {
            return null;
        }
        int[] best = null;
        double bestSq = range * range;
        for (int[] p : points) {
            double dx = mc.player.getX() - (p[1] + 0.5D);
            double dy = mc.player.getY() - p[2];
            double dz = mc.player.getZ() - (p[3] + 0.5D);
            double d = dx * dx + dy * dy + dz * dz;
            if (d <= bestSq) {
                bestSq = d;
                best = p;
            }
        }
        return best;
    }

    /** 通知旅行地图插件重画撤离点图标（没装 JourneyMap 就跳过，不加载它的类） */
    public static void refresh() {
        if (!net.minecraftforge.fml.ModList.get().isLoaded("journeymap")) {
            return;
        }
        JourneyMapPhonePlugin.refreshEvac();
    }
}
