package com.ziyete.jiuwei.worldgen;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * 哪些东西吃下去能给防护池加秒（原版物品这一层，抗辐射药自己在他的物品类里加）。
 * 数值按你定的：金苹果 60、附魔金苹果 60、金胡萝卜 30、金西瓜 30。
 */
public final class RadConsumables {

    private RadConsumables() {}

    public static int secondsFor(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return 0;
        }
        Item item = stack.getItem();
        if (item == Items.GOLDEN_APPLE || item == Items.ENCHANTED_GOLDEN_APPLE) {
            return 60;
        }
        if (item == Items.GOLDEN_CARROT) {
            return 30;
        }
        if (item == Items.GLISTERING_MELON_SLICE) {
            return 30;
        }
        return 0;
    }
}
