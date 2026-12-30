package com.ziyete.jiuwei.item;

import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;

/**
 * 武器升级（铁砧式界面背后的数值）：
 * - 最高 100 级（到顶后不再吃经验 / 材料 / 金币）
 * - 经验消耗：1 级起步、每级翻倍；7 级以上固定 30 级；30 级之后每 5 级 +1，封顶 60 级
 * - 伤害：1~30 级每级 +30%（30 级 = ×10），31 级起每级 +5%
 * - 弹匣：同上（1~30 级每级 +30%，之后每级 +5%），只对 tacz 枪械生效
 *   tacz 的基础容量 ammoAmount 与扩容弹匣容量表 extendedMagAmmoAmount 会同时按倍率缩放
 */
public final class WeaponUpgrade {

    /** 强化等级上限 */
    public static final int MAX_LEVEL = 100;
    /** 前段斜率的分界：1~30 级每级 +30%（30 级 = ×10），31 级起走尾段 */
    public static final int STEADY_LEVEL = 30;
    /** 30 级之后每级追加的增幅（伤害与弹匣共用） */
    public static final double TAIL_PER_LEVEL = 0.05D;
    /** 经验消耗的固定段：7 级以后每级都按这个数吃经验 */
    public static final int XP_STEADY = 30;
    /** 经验消耗的封顶值：30 级之后每 5 级 +1，最多到 60 级 */
    public static final int XP_CAP = 60;
    /** 金币消耗：第一次 1000，之后每次翻倍，30000 封顶 */
    public static final int MONEY_BASE = 1000;
    public static final int MONEY_CAP = 30000;
    /** 前段每级伤害 +30%（30 级 = ×10），31 级起改用 TAIL_PER_LEVEL */
    public static final double DMG_PER_LEVEL = 0.30D;
    /** 前段每级弹匣 +30%，31 级起改用 TAIL_PER_LEVEL（弹药规格不动） */
    public static final double MAG_PER_LEVEL = 0.30D;
    public static final String TAG_LEVEL = "jiuwei:upgrade";

    private WeaponUpgrade() {}

    public static int getLevel(ItemStack stack) {
        if (stack.isEmpty() || !stack.hasTag()) {
            return 0;
        }
        CompoundTag tag = stack.getTag();
        return tag == null ? 0 : Math.max(0, tag.getInt(TAG_LEVEL));
    }

    /** 测试专用：直接改等级（正常流程走 tryUpgrade） */
    public static void setLevelForTest(ItemStack stack, int level) {
        stack.getOrCreateTag().putInt(TAG_LEVEL, Math.max(0, level));
    }

    /** 从当前等级升到下一级需要的经验等级（7 级起固定 30，30 级后每 5 级 +1，封顶 60） */
    public static int costToNext(int level) {
        if (level < 0) {
            return 1;
        }
        if (level < 7) {
            return Math.min(XP_STEADY, 1 << level);
        }
        if (level < STEADY_LEVEL) {
            return XP_STEADY;
        }
        return Math.min(XP_CAP, XP_STEADY + (level - STEADY_LEVEL) / 5);
    }

    /** 从当前等级升到下一级需要的金币：1000 起、每次翻倍、30000 封顶（之后都是 30000） */
    public static int moneyCostToNext(int level) {
        if (level <= 0) {
            return MONEY_BASE;
        }
        // level>=5 时 1000 * 2^5 = 32000 已经超过封顶，直接返回 30000，也避免位移溢出
        if (level >= 5) {
            return MONEY_CAP;
        }
        return Math.min(MONEY_CAP, MONEY_BASE << level);
    }

    /** 加成倍率的分段曲线：前 30 级每级 30%，之后每级 5% */
    private static double gain(int level, double steadyPerLevel) {
        int lv = Math.max(0, level);
        int steady = Math.min(lv, STEADY_LEVEL);
        return steadyPerLevel * steady + TAIL_PER_LEVEL * (lv - steady);
    }

    /** 伤害倍数（无上限，100 级约 ×13.5） */
    public static double multiplier(int level) {
        return 1.0D + gain(level, DMG_PER_LEVEL);
    }

    /** 弹匣容量倍数（100 级约 ×13.5） */
    public static double magMultiplier(int level) {
        return 1.0D + gain(level, MAG_PER_LEVEL);
    }

    /** 面板 / 提示用的一行描述 */
    public static String describe(ItemStack stack) {
        int lv = getLevel(stack);
        return lv + " 级 · 伤害 ×" + String.format("%.2f", multiplier(lv));
    }

    /** 锻造（材料路线）：每级要的铁片 / 铁锭 */
    public static int forgePlates(int level) {
        return 4 + level * 2;
    }

    public static int forgeIngots(int level) {
        return 1 + level / 2;
    }

    /** 锻造台「锻造」页：用铁片 + 铁锭换一级（不花经验） */
    public static boolean tryForge(ServerPlayer player) {
        ItemStack stack = player.getMainHandItem();
        if (stack.isEmpty()) {
            player.displayClientMessage(Component.literal("请把要锻造的武器拿在主手")
                    .withStyle(ChatFormatting.RED), true);
            return false;
        }
        int level = getLevel(stack);
        if (level >= MAX_LEVEL) {
            player.displayClientMessage(Component.literal("强化已满级（上限 " + MAX_LEVEL + " 级）")
                    .withStyle(ChatFormatting.GRAY), true);
            return false;
        }
        int plates = forgePlates(level);
        int ingots = forgeIngots(level);
        int havePlates = countOf(player, com.ziyete.jiuwei.JiuweiMod.IRON_PLATE.get());
        int haveIngots = countOf(player, net.minecraft.world.item.Items.IRON_INGOT);
        if ((havePlates < plates || haveIngots < ingots) && !player.getAbilities().instabuild) {
            player.displayClientMessage(Component.literal("材料不足：铁片 " + havePlates + "/" + plates
                    + " · 铁锭 " + haveIngots + "/" + ingots).withStyle(ChatFormatting.RED), true);
            return false;
        }
        if (!player.getAbilities().instabuild) {
            consume(player, com.ziyete.jiuwei.JiuweiMod.IRON_PLATE.get(), plates);
            consume(player, net.minecraft.world.item.Items.IRON_INGOT, ingots);
        }
        CompoundTag tag = stack.getOrCreateTag();
        tag.putInt(TAG_LEVEL, level + 1);
        int capacity = TaczLink.applyLevelCapacity(stack);
        player.getInventory().setChanged();
        player.containerMenu.broadcastChanges();
        player.level().playSound(null, player.blockPosition(), SoundEvents.ANVIL_USE,
                SoundSource.PLAYERS, 0.9F, 0.85F);
        player.displayClientMessage(Component.literal("锻造成功 · " + (level + 1) + " 级 · 伤害 ×"
                + String.format("%.2f", multiplier(level + 1))
                + (capacity > 0 ? " · 主弹匣 " + capacity + " 发" : "")
                + "（铁片 ×" + plates + " · 铁锭 ×" + ingots + "）")
                .withStyle(ChatFormatting.AQUA), true);
        return true;
    }

    private static int countOf(ServerPlayer player, net.minecraft.world.item.Item item) {
        int n = 0;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.is(item)) {
                n += stack.getCount();
            }
        }
        return n;
    }

    private static void consume(ServerPlayer player, net.minecraft.world.item.Item item, int count) {
        int left = count;
        for (int i = 0; i < player.getInventory().getContainerSize() && left > 0; i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (!stack.is(item)) {
                continue;
            }
            int take = Math.min(left, stack.getCount());
            stack.shrink(take);
            left -= take;
        }
    }

    public static boolean tryUpgrade(ServerPlayer player) {
        ItemStack stack = player.getMainHandItem();
        if (stack.isEmpty()) {
            player.displayClientMessage(Component.literal("请把要升级的武器拿在主手")
                    .withStyle(ChatFormatting.RED), true);
            return false;
        }
        int level = getLevel(stack);
        if (level >= MAX_LEVEL) {
            player.displayClientMessage(Component.literal("强化已满级（上限 " + MAX_LEVEL + " 级）")
                    .withStyle(ChatFormatting.GRAY), true);
            return false;
        }
        int cost = costToNext(level);
        if (player.experienceLevel < cost && !player.getAbilities().instabuild) {
            player.displayClientMessage(Component.literal("经验不足：需要 " + cost + " 级，你现在 "
                    + player.experienceLevel + " 级").withStyle(ChatFormatting.RED), true);
            return false;
        }
        if (!player.getAbilities().instabuild) {
            player.giveExperienceLevels(-cost);
        }
        finish(player, stack, level, "消耗 " + cost + " 级经验");
        return true;
    }

    /** 金币强化：1000 起、每次翻倍、30000 封顶（之后都是 30000） */
    public static boolean tryUpgradeWithMoney(ServerPlayer player) {
        ItemStack stack = player.getMainHandItem();
        if (stack.isEmpty()) {
            player.displayClientMessage(Component.literal("请把要升级的武器拿在主手")
                    .withStyle(ChatFormatting.RED), true);
            return false;
        }
        int level = getLevel(stack);
        if (level >= MAX_LEVEL) {
            player.displayClientMessage(Component.literal("强化已满级（上限 " + MAX_LEVEL + " 级）")
                    .withStyle(ChatFormatting.GRAY), true);
            return false;
        }
        int cost = moneyCostToNext(level);
        if (!player.getAbilities().instabuild && !com.ziyete.jiuwei.economy.Wallet.trySpend(player, cost)) {
            player.displayClientMessage(Component.literal("金币不足：需要 " + cost + "，你现在 "
                    + com.ziyete.jiuwei.economy.Wallet.get(player)).withStyle(ChatFormatting.RED), true);
            return false;
        }
        finish(player, stack, level, "消耗 " + cost + " 金币");
        return true;
    }

    /** 三条路线（材料 / 经验 / 金币）共用的收尾：+1 级、同步弹匣、播铁砧声、行动栏提示 */
    private static void finish(ServerPlayer player, ItemStack stack, int level, String how) {
        CompoundTag tag = stack.getOrCreateTag();
        tag.putInt(TAG_LEVEL, level + 1);
        // tacz 枪械：把强化出来的弹匣量真正写进主弹匣容量（不然只是界面上好看）
        int capacity = TaczLink.applyLevelCapacity(stack);
        player.getInventory().setChanged();
        player.containerMenu.broadcastChanges();
        player.level().playSound(null, player.blockPosition(), SoundEvents.ANVIL_USE,
                SoundSource.PLAYERS, 0.9F, 1.1F);
        player.displayClientMessage(Component.literal("强化成功 · " + (level + 1) + " 级 · 伤害 ×"
                + String.format("%.2f", multiplier(level + 1))
                + (capacity > 0 ? " · 主弹匣 " + capacity + " 发" : "")
                + "（" + how + "）")
                .withStyle(ChatFormatting.AQUA), true);
    }
}
