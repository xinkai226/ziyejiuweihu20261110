package com.ziyete.jiuwei.link;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;

/**
 * 「找回九尾蛋」这条补办服务什么时候该出现：
 *
 *   只有"真的没了"才给买 ——
 *   · 已经绑定过九尾（有狐狸了，不需要再补蛋）        -> 不出现
 *   · 背包里已经有这个蛋                              -> 不出现
 *   · 蛋丢出去还在世界里躺地上（能捡回来）            -> 不出现
 *
 * 三条都不成立才算丢了，才让行商卖补办蛋。
 */
public final class EggRestock {

    private EggRestock() {}

    public static boolean alreadyLinked(ServerPlayer player) {
        return FoxBinding.getBoundUUID(player) != null;
    }

    public static boolean inInventory(ServerPlayer player) {
        var inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (!stack.isEmpty() && stack.is(com.ziyete.jiuwei.JiuweiMod.JIUWEI_FOX_SPAWN_EGG.get())) {
                return true;
            }
        }
        return false;
    }

    /** 全维度扫一遍：地上还有一枚九尾蛋（被丢出去没消失，随时能捡回来） */
    public static boolean anyOnGround(ServerPlayer player) {
        var server = player.getServer();
        if (server == null) {
            return false;
        }
        for (ServerLevel level : server.getAllLevels()) {
            for (Entity entity : level.getAllEntities()) {
                if (entity instanceof ItemEntity item && item.isAlive()) {
                    ItemStack stack = item.getItem();
                    if (!stack.isEmpty()
                            && stack.is(com.ziyete.jiuwei.JiuweiMod.JIUWEI_FOX_SPAWN_EGG.get())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** 现在能不能买补办蛋 */
    public static boolean canRestock(ServerPlayer player) {
        return !alreadyLinked(player) && !inInventory(player) && !anyOnGround(player);
    }

    /** 不能买时给玩家看的原因 */
    public static String denyReason(ServerPlayer player) {
        if (alreadyLinked(player)) {
            return "你已经有一只九尾了，不用再补蛋";
        }
        if (inInventory(player)) {
            return "你背包里还有九尾蛋，先用那一枚";
        }
        if (anyOnGround(player)) {
            return "你丢出去的蛋还在，去捡回来吧";
        }
        return "";
    }
}
