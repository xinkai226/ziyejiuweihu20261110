package com.ziyete.jiuwei.enchant;

import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.item.ShovelItem;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentCategory;

/**
 * 范围破坏：最高 1 级。
 * 镐 / 斧 / 铲 挖掉一格时，同一个筋方向的 3×3 面一起挖掉（潜行时不触发，方便精细作业）。
 * 真正干活的地方见 event/JiuweiToolEvents。
 */
public class AreaBreakEnchantment extends Enchantment {

    public AreaBreakEnchantment() {
        super(Rarity.RARE, EnchantmentCategory.DIGGER, new EquipmentSlot[]{EquipmentSlot.MAINHAND});
    }

    @Override
    public int getMaxLevel() {
        return 1;
    }

    @Override
    public int getMinCost(int level) {
        return 20;
    }

    @Override
    public int getMaxCost(int level) {
        return 50;
    }

    @Override
    public boolean canEnchant(ItemStack stack) {
        Item item = stack.getItem();
        return item instanceof PickaxeItem || item instanceof AxeItem || item instanceof ShovelItem
                || super.canEnchant(stack);
    }

    @Override
    public boolean isTreasureOnly() {
        return false;
    }
}
