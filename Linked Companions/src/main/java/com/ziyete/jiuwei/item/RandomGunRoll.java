package com.ziyete.jiuwei.item;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.enchant.ExplosiveAmmoEnchantment;
import com.ziyete.jiuwei.enchant.SalvoEnchantment;
import net.minecraft.network.chat.Component;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 随机枪械的"抽奖附加"：随机武器不再是一把白板，而是自带 1~10 级强化 + 1~3 个随机附魔。
 *
 * 附魔池只放"对枪真的有用"的，不做数量堆砌：
 * - 耐久 I~III（枪会耗耐久）
 * - 经验修补 I
 * - 九尾·爆炸弹药 I（只有狙击枪 / 手枪能中）
 * - 九尾·齐射 I~III（只有 RPG / 发射器能中）
 *
 * 强化等级走 WeaponUpgrade 的 jiuwei:upgrade 标签，所以抽到的枪可以直接拿去锻造台继续往上砸，
 * 弹匣容量也照 30%/级 生效（TaczLink.applyLevelCapacity）。
 */
public final class RandomGunRoll {

    /** 随机等级区间（含两端） */
    public static final int MIN_LEVEL = 1;
    public static final int MAX_LEVEL = 10;

    private RandomGunRoll() {}

    /** 给一把白板枪掷等级 + 附魔，直接改在这把栈上 */
    public static ItemStack roll(ItemStack gun, RandomSource random) {
        if (gun == null || gun.isEmpty()) {
            return gun;
        }
        int level = MIN_LEVEL + random.nextInt(MAX_LEVEL - MIN_LEVEL + 1);
        gun.getOrCreateTag().putInt(WeaponUpgrade.TAG_LEVEL, level);
        // tacz 枪械：把等级强化的弹匣量真正写进主弹匣容量
        TaczLink.applyLevelCapacity(gun);

        int want = 1 + random.nextInt(3);
        List<Enchantment> applied = new ArrayList<>();
        for (int i = 0; i < want; i++) {
            Enchantment picked = pick(gun, random, applied);
            if (picked == null) {
                break;
            }
            int lv = 1;
            if (picked == Enchantments.UNBREAKING) {
                lv = 1 + random.nextInt(3);
            } else if (picked == com.ziyete.jiuwei.JiuweiMod.SALVO.get()) {
                lv = 1 + random.nextInt(3);
            }
            gun.enchant(picked, lv);
            applied.add(picked);
        }
        return gun;
    }

    /** 从这张枪能吃的池子里抽一个没抽过的 */
    private static Enchantment pick(ItemStack gun, RandomSource random, List<Enchantment> used) {
        List<Enchantment> pool = new ArrayList<>();
        pool.add(Enchantments.UNBREAKING);
        pool.add(Enchantments.MENDING);
        if (ExplosiveAmmoEnchantment.isExplosiveGun(gun)) {
            pool.add(JiuweiMod.EXPLOSIVE_AMMO.get());
        }
        if (SalvoEnchantment.isLauncher(gun)) {
            pool.add(JiuweiMod.SALVO.get());
        }
        for (Enchantment e : used) {
            pool.remove(e);
        }
        return pool.isEmpty() ? null : pool.get(random.nextInt(pool.size()));
    }

    /** 聊天栏用的一行描述："7 级（伤害 ×1.14）· 附魔 耐久 II、爆炸弹药 I" */
    public static String describe(ItemStack gun) {
        StringBuilder sb = new StringBuilder();
        int lv = WeaponUpgrade.getLevel(gun);
        sb.append(lv).append(" 级（伤害 ×")
                .append(String.format("%.2f", WeaponUpgrade.multiplier(lv)))
                .append("）");
        Map<Enchantment, Integer> enchants = EnchantmentHelper.getEnchantments(gun);
        if (!enchants.isEmpty()) {
            sb.append(" · 附魔 ");
            boolean first = true;
            for (Map.Entry<Enchantment, Integer> e : enchants.entrySet()) {
                if (!first) {
                    sb.append("、");
                }
                first = false;
                sb.append(e.getKey().getFullname(e.getValue()).getString());
            }
        }
        return sb.toString();
    }

    /** 名字 + 描述，给提示/日志共用 */
    public static Component summary(ItemStack gun) {
        return Component.literal(describe(gun));
    }
}
