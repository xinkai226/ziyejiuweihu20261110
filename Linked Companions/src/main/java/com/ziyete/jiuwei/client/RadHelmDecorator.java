package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.enchant.RadGuardEnchantment;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraftforge.client.IItemDecorator;

/**
 * 头盔图标上的防毒时长条：画在护甲自带耐久条上面一格，蓝条。
 * 只有带「防毒」附魔的头盔才画，时长取 NBT jiuwei:rad_charge，满值 = 等级对应秒数。
 */
public final class RadHelmDecorator implements IItemDecorator {

    public static final RadHelmDecorator INSTANCE = new RadHelmDecorator();
    private static final int COLOR = 0xFF4FC3FF;
    private static final int BACK = 0xB0101010;
    private static final String TAG_CHARGE = "jiuwei:rad_charge";

    private RadHelmDecorator() {}

    @Override
    public boolean render(GuiGraphics g, Font font, ItemStack stack, int x, int y) {
        int level = EnchantmentHelper.getItemEnchantmentLevel(JiuweiMod.RAD_GUARD.get(), stack);
        if (level <= 0) {
            return false;
        }
        int max = RadGuardEnchantment.secondsForLevel(level);
        if (max <= 0) {
            return false;
        }
        int charge = max;
        if (stack.getTag() != null && stack.getTag().contains(TAG_CHARGE)) {
            charge = Math.max(0, stack.getTag().getInt(TAG_CHARGE));
        }
        float frac = Math.min(1.0F, charge / (float) max);
        int w = Math.round(11.0F * frac);
        g.fill(x + 2, y + 11, x + 13, y + 13, BACK);
        if (w > 0) {
            g.fill(x + 2, y + 11, x + 2 + w, y + 13, COLOR);
        }
        return false;
    }
}
