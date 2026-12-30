package com.ziyete.jiuwei.dialogue;

import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;

/**
 * 任务怪配装：以前任务怪基本裸装（只戴一顶皮革头盔防白天着火），现在按"拖得越久越硬"给概率配装。
 *
 * 口径（2026-12 需求）：
 * - 头盔永远有（不然白天会烧死）；
 * - 裸装 / 零星几件 / 概率全装 三档，档位随任务拖堂 tier 上升；
 * - 猎杀任务的高价值目标不走这里，那边是强制全装。
 */
public final class QuestGear {

    private QuestGear() {}

    /** 任务刷出来的怪打个标：数上限时只数自己人，别把外面游荡的怪也算进去 */
    public static final String TAG_QUEST_MOB = "jiuwei:quest_mob";

    public static void mark(Mob mob) {
        mob.getPersistentData().putBoolean(TAG_QUEST_MOB, true);
    }

    /** 数一数这块区域里还有多少只任务怪（未打标的一概不算） */
    public static int count(net.minecraft.server.level.ServerLevel level, net.minecraft.world.phys.AABB box) {
        int n = 0;
        for (net.minecraft.world.entity.Mob mob : level.getEntitiesOfClass(net.minecraft.world.entity.Mob.class, box)) {
            if (mob.getPersistentData().getBoolean(TAG_QUEST_MOB)) {
                n++;
            }
        }
        return n;
    }

    public static void dress(Mob mob, RandomSource rand, int tier) {
        int t = Math.max(0, Math.min(5, tier));
        // 头盔：档位越高越可能是铁的
        ItemStack helmet;
        if (t >= 3 && rand.nextInt(100) < 35) {
            helmet = new ItemStack(Items.IRON_HELMET);
            if (rand.nextInt(100) < 40) {
                helmet.enchant(Enchantments.ALL_DAMAGE_PROTECTION, 1 + rand.nextInt(2));
            }
        } else {
            helmet = new ItemStack(Items.LEATHER_HELMET);
        }
        mob.setItemSlot(EquipmentSlot.HEAD, helmet);
        mob.setDropChance(EquipmentSlot.HEAD, 0.05F);

        // 全装概率：10% 起，每档 +5%（拖到第 5 档 = 35%）
        int fullChance = 10 + t * 5;
        // 零星配装概率：35% 固定
        int roll = rand.nextInt(100);
        if (roll < fullChance) {
            fullKit(mob, rand, t);
        } else if (roll < fullChance + 35) {
            partialKit(mob, rand, t);
        }
    }

    /** 满配：四件盔甲 + 枪，龇牙咧嘴那种 */
    public static void fullKit(Mob mob, RandomSource rand, int tier) {
        boolean diamond = rand.nextInt(100) < 25 + tier * 10;
        ItemStack chest = new ItemStack(diamond ? Items.DIAMOND_CHESTPLATE : Items.IRON_CHESTPLATE);
        ItemStack legs = new ItemStack(diamond ? Items.DIAMOND_LEGGINGS : Items.IRON_LEGGINGS);
        ItemStack feet = new ItemStack(diamond ? Items.DIAMOND_BOOTS : Items.IRON_BOOTS);
        int prot = 2 + Math.min(3, tier);
        for (ItemStack s : new ItemStack[]{chest, legs, feet}) {
            s.enchant(Enchantments.ALL_DAMAGE_PROTECTION, prot);
        }
        ItemStack helm = new ItemStack(diamond ? Items.DIAMOND_HELMET : Items.IRON_HELMET);
        helm.enchant(Enchantments.ALL_DAMAGE_PROTECTION, prot);
        mob.setItemSlot(EquipmentSlot.HEAD, helm);
        mob.setItemSlot(EquipmentSlot.CHEST, chest);
        mob.setItemSlot(EquipmentSlot.LEGS, legs);
        mob.setItemSlot(EquipmentSlot.FEET, feet);
        mob.setItemSlot(EquipmentSlot.MAINHAND, gunFor(rand));
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST,
                EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            mob.setDropChance(slot, 0.08F);
        }
        // 只有真持枪的才可能掉枪；掉率从 30% 压到 7%
        mob.setDropChance(EquipmentSlot.MAINHAND, 0.07F);
        boostHealth(mob, 1.6D + tier * 0.1D);
    }

    /** 零星配装：随便两件 + 概率带枪 */
    public static void partialKit(Mob mob, RandomSource rand, int tier) {
        EquipmentSlot[] slots = {EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
        int pieces = 1 + rand.nextInt(2);
        for (int i = 0; i < pieces; i++) {
            EquipmentSlot slot = slots[rand.nextInt(slots.length)];
            if (!mob.getItemBySlot(slot).isEmpty()) {
                continue;
            }
            ItemStack s = new ItemStack(rand.nextInt(100) < 20 + tier * 10 ? Items.IRON_LEGGINGS : Items.CHAINMAIL_LEGGINGS);
            // 修正：按槽位给对应件
            s = new ItemStack(switch (slot) {
                case CHEST -> rand.nextInt(100) < 20 + tier * 10 ? Items.IRON_CHESTPLATE : Items.CHAINMAIL_CHESTPLATE;
                case LEGS -> rand.nextInt(100) < 20 + tier * 10 ? Items.IRON_LEGGINGS : Items.CHAINMAIL_LEGGINGS;
                default -> rand.nextInt(100) < 20 + tier * 10 ? Items.IRON_BOOTS : Items.CHAINMAIL_BOOTS;
            });
            mob.setItemSlot(slot, s);
            mob.setDropChance(slot, 0.04F);
        }
        if (rand.nextInt(100) < 30) {
            mob.setItemSlot(EquipmentSlot.MAINHAND, gunFor(rand));
            mob.setDropChance(EquipmentSlot.MAINHAND, 0.06F);
        }
        boostHealth(mob, 1.2D + tier * 0.06D);
    }

    private static ItemStack gunFor(RandomSource rand) {
        try {
            ItemStack gun = com.ziyete.jiuwei.item.TaczShop.randomGun();
            if (gun != null && !gun.isEmpty()) {
                return gun;
            }
        } catch (Throwable ignored) {
        }
        return new ItemStack(Items.IRON_SWORD);
    }

    /** 配装越高血量也略带一点，不然一枪就倒显得白配 */
    private static void boostHealth(Mob mob, double mul) {
        if (mob.getAttribute(Attributes.MAX_HEALTH) != null) {
            double max = mob.getAttribute(Attributes.MAX_HEALTH).getBaseValue() * mul;
            mob.getAttribute(Attributes.MAX_HEALTH).setBaseValue(max);
            mob.setHealth((float) max);
        }
    }
}
