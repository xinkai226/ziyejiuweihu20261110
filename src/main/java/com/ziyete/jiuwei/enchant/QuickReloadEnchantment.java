package com.ziyete.jiuwei.enchant;

import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentCategory;

/** 快速换弹：最高 3 级，每级 +20% 换弹 / 拉弓速度；可作用于 TACZ 枪、弓、弩 */
public class QuickReloadEnchantment extends Enchantment {

    public QuickReloadEnchantment() {
        super(Rarity.UNCOMMON, EnchantmentCategory.WEAPON, new EquipmentSlot[]{EquipmentSlot.MAINHAND});
    }

    @Override
    public int getMaxLevel() {
        return 3;
    }

    @Override
    public int getMinCost(int level) {
        return 5 + (level - 1) * 12;
    }

    @Override
    public int getMaxCost(int level) {
        return getMinCost(level) + 25;
    }

    @Override
    public boolean canEnchant(ItemStack stack) {
        return stack.getItem() instanceof BowItem
                || stack.getItem() instanceof CrossbowItem
                || com.ziyete.jiuwei.item.TaczShop.gunIdOf(stack) != null
                || super.canEnchant(stack);
    }

    @Override
    public boolean isTreasureOnly() {
        return false;
    }
}
