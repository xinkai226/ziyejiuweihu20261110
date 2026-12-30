package com.ziyete.jiuwei.client;

import net.minecraft.world.item.ItemStack;

/**
 * 0.4.139：锻造台在客户端的显示状态（由 AnvilSyncPacket 刷新）。
 * 只用来画，不用来算——所有铁砧规则都在服务端的 AnvilMenu 里跑。
 */
public final class JiuweiAnvilState {

    public static ItemStack slot0 = ItemStack.EMPTY;
    public static ItemStack slot1 = ItemStack.EMPTY;
    public static ItemStack slot2 = ItemStack.EMPTY;
    public static int cost = 0;
    public static String name = "";
    public static boolean active = false;

    private JiuweiAnvilState() {
    }

    public static void apply(ItemStack s0, ItemStack s1, ItemStack s2, int cost, String name, boolean active) {
        slot0 = s0 == null ? ItemStack.EMPTY : s0;
        slot1 = s1 == null ? ItemStack.EMPTY : s1;
        slot2 = s2 == null ? ItemStack.EMPTY : s2;
        JiuweiAnvilState.cost = cost;
        JiuweiAnvilState.name = name == null ? "" : name;
        JiuweiAnvilState.active = active;
    }

    public static void clear() {
        slot0 = ItemStack.EMPTY;
        slot1 = ItemStack.EMPTY;
        slot2 = ItemStack.EMPTY;
        cost = 0;
        name = "";
        active = false;
    }
}
