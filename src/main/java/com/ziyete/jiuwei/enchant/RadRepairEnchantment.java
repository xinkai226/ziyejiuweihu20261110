package com.ziyete.jiuwei.enchant;

import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentCategory;

/**
 * 防毒修复：只能附在头盔上，最高 2 级。
 *
 * <p>作用只有一个 —— 人不在辐射圈里的时候，把防护池（护甲板面板上那条蓝条）慢慢补回来。
 * <p>1 级每 5 秒补 1 秒，2 级每 3 秒补 1 秒，上限还是 300 秒。
 * <p>光有「防毒」没有「防毒修复」，出圈之后这条蓝条只掉不回。
 */
public class RadRepairEnchantment extends Enchantment {

    public RadRepairEnchantment() {
        super(Rarity.UNCOMMON, EnchantmentCategory.ARMOR_HEAD, new EquipmentSlot[]{EquipmentSlot.HEAD});
    }

    @Override
    public int getMaxLevel() {
        return 2;
    }

    @Override
    public int getMinCost(int level) {
        return 8 + (level - 1) * 10;
    }

    @Override
    public int getMaxCost(int level) {
        return getMinCost(level) + 20;
    }

    @Override
    public boolean isTreasureOnly() {
        return false;
    }
}
