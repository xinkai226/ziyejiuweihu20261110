package com.ziyete.jiuwei.enchant;

import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentCategory;

/**
 * 齐射：只给 RPG / 火箭筒这类发射器用。
 * 1 级 2 发、2 级 3 发、3 级 4 发（最高 3 级）。
 * 装在 tacz 的枪上（tacz 的枪都带耐久，用 BREAKABLE 分类兜住），真正开火逻辑见 item/RpgSalvo。
 */
public class SalvoEnchantment extends Enchantment {

    public SalvoEnchantment() {
        super(Rarity.VERY_RARE, EnchantmentCategory.BREAKABLE,
                new EquipmentSlot[]{EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND});
    }

    @Override
    public int getMaxLevel() {
        return 3;
    }

    @Override
    public int getMinCost(int level) {
        return 14 + (level - 1) * 12;
    }

    @Override
    public int getMaxCost(int level) {
        return getMinCost(level) + 40;
    }

    @Override
    public boolean isTreasureOnly() {
        return false;
    }

    /** 只认枪械（tacz 的 GunItem）；别的装备不给附 */
    @Override
    public boolean canEnchant(ItemStack stack) {
        return isLauncher(stack) && super.canEnchant(stack);
    }

    @Override
    public boolean canApplyAtEnchantingTable(ItemStack stack) {
        return isLauncher(stack);
    }

    /** 判断是不是"发射器"：tacz 枪械，且枪械 ID 里带 rpg / rocket / launcher / rl 这类字样 */
    public static boolean isLauncher(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        // tacz 所有枪共用一个物品，真实 ID 要走 IGun.getGunId
        net.minecraft.resources.ResourceLocation gunId = com.ziyete.jiuwei.item.TaczShop.gunIdOf(stack);
        if (gunId == null) {
            return false;
        }
        String low = gunId.toString().toLowerCase(java.util.Locale.ROOT);
        return low.contains("rpg") || low.contains("rocket") || low.contains("launcher")
                || low.contains("_rl") || low.endsWith("rl");
    }

    /** 齐射发数：0 级 1 发（不齐射），1/2/3 级 = 2/3/4 发 */
    public static int shots(int level) {
        return level <= 0 ? 1 : Math.min(4, level + 1);
    }
}
