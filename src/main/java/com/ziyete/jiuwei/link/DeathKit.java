package com.ziyete.jiuwei.link;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * 死亡补给：每次真正死掉（走重生）之后发一套"重新起步"的东西，
 * 免得一条命没了就彻底裸奔。口径（2026-12 需求）：
 * 随机一把 TACZ 枪 + 少量护甲板 + 少量随机食物。
 */
public final class DeathKit {

    private static final int PLATE_MIN = 1;
    private static final int PLATE_MAX = 3;

    private DeathKit() {}

    /** 真死过的玩家（UUID → 时间）：重生事件在"首次进游戏"也会触发，靠这张表区分 */
    private static final java.util.Map<java.util.UUID, Long> PENDING = new java.util.concurrent.ConcurrentHashMap<>();

    /** 死亡时登记一笔，等重生再发 */
    public static void markDeath(ServerPlayer player) {
        PENDING.put(player.getUUID(), System.currentTimeMillis());
    }

    /** 重生时发：没登记就什么都不做（首次进世界不会白嫖一套） */
    public static void giveIfPending(ServerPlayer player) {
        Long at = PENDING.remove(player.getUUID());
        if (at == null) {
            return;
        }
        // 登记超过 10 分钟的（死了直接退服、没走重生）直接作废，避免下次登录白送
        if (System.currentTimeMillis() - at > 10L * 60L * 1000L) {
            return;
        }
        give(player);
    }

    public static void give(ServerPlayer player) {
        net.minecraft.util.RandomSource rand = player.getRandom();

        // 1) 随机枪械（不放加特林；没有 TACZ 或抽空时退化成铁剑，保证不是空手）
        ItemStack gun;
        try {
            gun = com.ziyete.jiuwei.item.TaczShop.randomGunNoMinigun();
        } catch (Throwable t) {
            gun = ItemStack.EMPTY;
        }
        if (gun == null || gun.isEmpty()) {
            gun = new ItemStack(Items.IRON_SWORD);
        }
        // 弹药：枪内虚拟备弹 64 发（不占格）+ 一组物品弹药兜底
        int group = 0;
        String ammoId = null;
        try {
            ammoId = com.ziyete.jiuwei.item.TaczLink.ammoIdOf(gun);
            if (ammoId != null && gun.getItem() != Items.IRON_SWORD) {
                int dummy = com.ziyete.jiuwei.item.TaczLink.dummySupplyTarget(0);
                com.ziyete.jiuwei.item.TaczLink.setMaxDummyAmmo(gun, dummy);
                com.ziyete.jiuwei.item.TaczLink.setDummyAmmo(gun, dummy);
                group = Math.max(1, com.ziyete.jiuwei.item.TaczLink.ammoStackSize(ammoId));
            }
        } catch (Throwable ignored) {
        }
        put(player, gun);
        if (group > 0 && ammoId != null) {
            try {
                com.ziyete.jiuwei.item.TaczLink.giveAmmo(player, ammoId, group);
            } catch (Throwable ignored) {
            }
        }

        // 2) 少量护甲板
        int plates = PLATE_MIN + rand.nextInt(PLATE_MAX - PLATE_MIN + 1);
        try {
            put(player, new ItemStack(com.ziyete.jiuwei.JiuweiMod.ARMOR_PLATE.get(), plates));
        } catch (Throwable ignored) {
        }

        // 3) 少量随机食物
        ItemStack[] foods = {
                new ItemStack(Items.BREAD, 2 + rand.nextInt(2)),
                new ItemStack(Items.COOKED_BEEF, 2 + rand.nextInt(2)),
                new ItemStack(Items.BAKED_POTATO, 2 + rand.nextInt(2)),
                new ItemStack(Items.GOLDEN_CARROT, 1 + rand.nextInt(2)),
                new ItemStack(Items.COOKED_CHICKEN, 2 + rand.nextInt(2)),
        };
        ItemStack food = foods[rand.nextInt(foods.length)];
        put(player, food);

        player.displayClientMessage(net.minecraft.network.chat.Component.literal(
                        "死亡补给：一把随机枪 + " + plates + " 块护甲板 + 一点吃的")
                .withStyle(net.minecraft.ChatFormatting.AQUA), false);
        com.mojang.logging.LogUtils.getLogger().info(
                "[重生] 死亡补给发放：枪={} 弹={} 备弹={} 板={} 食物={}",
                gun.getItem().builtInRegistryHolder().key().location(), ammoId, group, plates,
                food.getItem().builtInRegistryHolder().key().location());
    }

    private static void put(ServerPlayer player, ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        if (!player.getInventory().add(stack)) {
            player.drop(stack, false);
        }
    }
}
