package com.ziyete.jiuwei.client;

import net.minecraft.core.BlockPos;

/** 当前该在哪个坐标立一根任务光柱（由服务端推过来，客户端自己画） */
public final class ClientBeaconState {

    private static boolean on;
    private static BlockPos pos = BlockPos.ZERO;

    private ClientBeaconState() {}

    public static void set(boolean onIn, BlockPos posIn) {
        on = onIn;
        if (posIn != null) {
            pos = posIn;
        }
    }

    public static void clear() {
        on = false;
    }

    public static boolean isOn() {
        return on;
    }

    public static BlockPos getPos() {
        return pos;
    }
}
