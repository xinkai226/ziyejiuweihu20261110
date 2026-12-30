package com.ziyete.jiuwei.item;

import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;

/** 两本附魔书的等级查询工具 */
public final class QuickBooks {

    private QuickBooks() {}

    public static int quickRescueLevel(ItemStack stack) {
        if (stack.isEmpty()) {
            return 0;
        }
        return EnchantmentHelper.getItemEnchantmentLevel(JiuweiMod.QUICK_RESCUE.get(), stack);
    }

    public static int quickReloadLevel(ItemStack stack) {
        if (stack.isEmpty()) {
            return 0;
        }
        return EnchantmentHelper.getItemEnchantmentLevel(JiuweiMod.QUICK_RELOAD.get(), stack);
    }

    /** 铭刻了快速救援书，或身上任一护甲带“快速救援”附魔，都算有 */
    public static boolean hasQuickRescue(Player player) {
        if (player instanceof net.minecraft.server.level.ServerPlayer sp
                && com.ziyete.jiuwei.link.ArmorPlates.hasQuickRescue(sp)) {
            return true;
        }
        for (ItemStack stack : player.getArmorSlots()) {
            if (quickRescueLevel(stack) > 0) {
                return true;
            }
        }
        return quickRescueLevel(player.getMainHandItem()) > 0
                || quickRescueLevel(player.getOffhandItem()) > 0;
    }

    public static boolean hasQuickReload(Player player) {
        return quickReloadLevel(player.getMainHandItem()) > 0;
    }
}
