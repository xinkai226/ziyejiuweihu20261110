package com.ziyete.jiuwei.enchant;

import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentCategory;

/**
 * 爆炸弹药：给狙击枪、手枪、弓、弩用（步枪 / 冲锋枪不给，免得一把枪全成榴弹发射器）。
 * 子弹照常消耗（还是这把枪自己的子弹），但打中目标时在弹着点炸开一发榴弹：
 * 0.3.66 起手枪与狙击枪数值统一——半径 6.0 格、满伤圈 3.5 格、边缘保底 70%、固定基数 12。
 *
 * 最高 1 级。实际炸开逻辑在 item/ExplosiveAmmo。
 */
public class ExplosiveAmmoEnchantment extends Enchantment {

    public ExplosiveAmmoEnchantment() {
        super(Rarity.RARE, EnchantmentCategory.BREAKABLE,
                new EquipmentSlot[]{EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND});
    }

    @Override
    public int getMaxLevel() {
        return 1;
    }

    @Override
    public int getMinCost(int level) {
        return 18;
    }

    @Override
    public int getMaxCost(int level) {
        return getMinCost(level) + 40;
    }

    @Override
    public boolean isTreasureOnly() {
        return false;
    }

    @Override
    public boolean canEnchant(ItemStack stack) {
        return isExplosiveGun(stack) && super.canEnchant(stack);
    }

    @Override
    public boolean canApplyAtEnchantingTable(ItemStack stack) {
        return isExplosiveGun(stack);
    }

    /** 手枪包里的 ID 白名单 + 名字关键词（枪包 category 读不到的兜底） */
    private static final java.util.Set<String> PISTOL_IDS = java.util.Set.of(
            "glock17", "glock18", "glock", "p226", "m1911", "deagle", "desert_eagle",
            "usp", "hk45", "m9", "five_seven", "fn57", "cz75", "p320", "makarov",
            "tokarev", "python", "judge", "aps", "tt33", "qsz92", "92g");

    /** 爆炸弹药能附的武器：狙击枪 + 手枪 + 弓 + 弩 + 加特林（加特林的爆炸在 ExplosiveAmmo 里限流） */
    public static boolean isExplosiveGun(ItemStack stack) {
        return isSniper(stack) || isPistol(stack) || isBow(stack) || isMinigun(stack);
    }

    /** 加特林：tacz 的 minigun / gatling / m134（射速 1200，爆点必须限流，否则一秒二十炸） */
    public static boolean isMinigun(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        net.minecraft.resources.ResourceLocation gunId = com.ziyete.jiuwei.item.TaczShop.gunIdOf(stack);
        if (gunId == null) {
            return false;
        }
        String path = gunId.getPath().toLowerCase(java.util.Locale.ROOT);
        return path.contains("minigun") || path.contains("gatling") || path.contains("m134");
    }

    /** 弓 / 弩：原版箭命中后同样在落点炸一发 */
    public static boolean isBow(ItemStack stack) {
        return !stack.isEmpty()
                && (stack.getItem() instanceof net.minecraft.world.item.BowItem
                || stack.getItem() instanceof net.minecraft.world.item.CrossbowItem);
    }

    /** 手枪：优先读枪包 category（pistol），读不到按 ID 关键词兜底 */
    public static boolean isPistol(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        net.minecraft.resources.ResourceLocation gunId = com.ziyete.jiuwei.item.TaczShop.gunIdOf(stack);
        if (gunId == null) {
            return false;
        }
        String category = com.ziyete.jiuwei.item.TaczShop.gunType(gunId);
        if (category != null) {
            String low = category.toLowerCase(java.util.Locale.ROOT);
            if (low.contains("pistol") || low.contains("handgun")) {
                return true;
            }
            // 枪包明确标了别的类型（sniper/rifle/smg...）就以枪包为准，别再靠关键词瞎猜
            if (low.matches("sniper|rifle|smg|shotgun|mg|launcher|rpg|melee|knife|blade|sword")) {
                return false;
            }
        }
        String path = gunId.getPath().toLowerCase(java.util.Locale.ROOT);
        if (PISTOL_IDS.contains(path)) {
            return true;
        }
        for (String key : new String[]{"glock", "pistol", "m1911", "deagle", "usp", "hk45",
                "five_seven", "fn57", "cz75", "p226", "m9", "makarov", "qsz92", "revolver"}) {
            if (path.contains(key)) {
                return true;
            }
        }
        return false;
    }

    /** 枪包里的 ID 白名单 + 名字关键词，认定"狙击枪" */
    private static final java.util.Set<String> SNIPER_IDS = java.util.Set.of(
            "ai_awp", "kar98", "m700", "m95", "m107", "hm50b", "mrad", "svd",
            "timeless50", "springfield1873", "m1866", "spr15hb", "mk14", "qr_24");

    public static boolean isSniper(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        // tacz 所有枪共用一个物品（tacz:modern_kinetic_gun），
        // 真正的枪械 ID 藏在 NBT 里，必须问 IGun.getGunId，不能看物品注册名
        net.minecraft.resources.ResourceLocation gunId = com.ziyete.jiuwei.item.TaczShop.gunIdOf(stack);
        if (gunId == null) {
            return false;
        }
        String low = gunId.toString().toLowerCase(java.util.Locale.ROOT);
        String path = gunId.getPath().toLowerCase(java.util.Locale.ROOT);
        if (SNIPER_IDS.contains(path)) {
            return true;
        }
        return low.contains("sniper") || low.contains("awp") || low.contains("kar98")
                || low.contains("m700") || low.contains("m107") || low.contains("m95")
                || low.contains("mrad") || low.contains("hm50") || low.contains("svd")
                || low.contains("mosin") || low.contains("springfield");
    }
}
