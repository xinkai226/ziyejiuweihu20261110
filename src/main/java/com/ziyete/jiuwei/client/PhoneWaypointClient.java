package com.ziyete.jiuwei.client;

import net.minecraft.core.BlockPos;

import java.util.List;

/**
 * 客户端这份"话机坐标表"，由服务端 PhoneWaypointPacket 推过来。
 * 只有装了旅行地图（JourneyMap）时才真的去打路点，没装就只是存着，不影响任何玩法。
 */
public final class PhoneWaypointClient {

    private static String dimension = "minecraft:overworld";
    private static List<BlockPos> spots = List.of();

    private PhoneWaypointClient() {}

    public static void apply(String dim, List<BlockPos> list) {
        dimension = dim;
        spots = list;
        refresh();
    }

    public static String dimension() {
        return dimension;
    }

    public static List<BlockPos> spots() {
        return spots;
    }

    /** 通知旅行地图插件刷新路点（没装 JourneyMap 时直接跳过，不加载它的类） */
    public static void refresh() {
        if (!net.minecraftforge.fml.ModList.get().isLoaded("journeymap")) {
            return;
        }
        JourneyMapPhonePlugin.refresh();
    }
}
