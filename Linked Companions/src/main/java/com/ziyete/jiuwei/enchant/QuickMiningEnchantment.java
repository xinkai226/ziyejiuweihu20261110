package com.ziyete.jiuwei.enchant;

import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentCategory;

/** 快速挖掘：最高 1 级，挖掘速度 +80%（只对镐 / 锹 / 斧这类挖掘工具生效） */
public class QuickMiningEnchantment extends Enchantment {

    public QuickMiningEnchantment() {
        super(Rarity.UNCOMMON, EnchantmentCategory.DIGGER, new EquipmentSlot[]{EquipmentSlot.MAINHAND});
    }

    @Override
    public int getMaxLevel() {
        return 1;
    }

    @Override
    public int getMinCost(int level) {
        return 5 + (level - 1) * 14;
    }

    @Override
    public int getMaxCost(int level) {
        return getMinCost(level) + 22;
    }

    @Override
    public boolean isTreasureOnly() {
        return false;
    }
}
