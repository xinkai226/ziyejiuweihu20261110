package com.ziyete.jiuwei.enchant;

import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentCategory;

/**
 * 防毒：只能附在头盔上，最高 4 级。
 * 每顶头盔按等级自带一段防护时长（1 级 60 秒 / 2 级 120 / 3 级 180 / 4 级 240），
 * 时长记在这顶头盔自己的 NBT 上，扣到 0 这顶头盔直接报废（哪怕耐久还是满的）。
 */
public class RadGuardEnchantment extends Enchantment {

    public RadGuardEnchantment() {
        super(Rarity.RARE, EnchantmentCategory.ARMOR_HEAD, new EquipmentSlot[]{EquipmentSlot.HEAD});
    }

    @Override
    public int getMaxLevel() {
        return 4;
    }

    @Override
    public int getMinCost(int level) {
        return 5 + (level - 1) * 8;
    }

    @Override
    public int getMaxCost(int level) {
        return getMinCost(level) + 20;
    }

    @Override
    public boolean isTreasureOnly() {
        return false;
    }

    /** 这个等级给这顶头盔多少秒防护 */
    public static int secondsForLevel(int level) {
        return Math.max(0, level) * 60;
    }
}
