package com.ziyete.jiuwei.worldgen;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.enchant.RadGuardEnchantment;
import com.ziyete.jiuwei.link.ArmorPlates;
import com.ziyete.jiuwei.port.PD;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 辐射防护（玩家级）：两套来源合成一条总防护。
 *
 * <p>1) 头盔自带时长：头盔上的「防毒」附魔 1~4 级 = 60 / 120 / 180 / 240 秒，
 *    数值记在这顶头盔自己的 NBT 上（jiuwei:rad_charge），在圈里每秒 -1，
 *    扣到 0 这顶头盔直接报废（shrink 掉），耐久满也没用。
 * <p>2) 药池：金苹果 / 抗辐射药 / 金胡萝卜 / 金西瓜这些往同一个池里加秒数，
 *    上限 300 秒（jiuwei:rad_pool）。
 *
 * <p>在圈里每秒消耗：先啃头盔的时长，头盔没了啃药池，两样都没了才开始侵蚀：
 * 每秒 -5 点护甲（护甲板点数，1 块 150 点），护甲空了每秒 -2 点生命。
 * 出圈就停止消耗，但已经扣掉的不会自己回来（要补得找商人或吃东西）。
 *
 * <p>本类两平台共用同一份：NBT 读取走 port.PD，附魔句柄走 JiuweiMod.RAD_GUARD.get()。
 */
public final class RadiationProtection {

    /** 药池上限 300 秒（用户定：叠加但封顶 300） */
    public static final int POOL_MAX = 300;

    /** 界面蓝条画满时对应的秒数 */
    public static final int BAR_MAX = POOL_MAX;

    private static final String TAG_POOL = "jiuwei:rad_pool";
    private static final String TAG_HELM = "jiuwei:rad_charge";

    private static final int ARMOR_PER_SEC = 5;
    private static final float HEALTH_PER_SEC = 2.0F;
    private static final int WARN_INTERVAL = 100;

    private static final Map<UUID, Long> LAST_WARN = new HashMap<>();

    private RadiationProtection() {}

    public static int getPool(ServerPlayer player) {
        return Math.max(0, Math.min(POOL_MAX, PD.of(player).getInt(TAG_POOL)));
    }

    public static void setPool(ServerPlayer player, int seconds) {
        PD.of(player).putInt(TAG_POOL, Math.max(0, Math.min(POOL_MAX, seconds)));
    }

    /** 药剂 / 金苹果往同一个池里加，封顶 300 秒 */
    public static void addPool(ServerPlayer player, int seconds) {
        if (seconds <= 0) {
            return;
        }
        int before = getPool(player);
        int next = Math.min(POOL_MAX, before + seconds);
        setPool(player, next);
        player.displayClientMessage(Component.literal(
                "§b☢ 防护 +" + (next - before) + " 秒 §7（当前 " + next + " / " + POOL_MAX + " 秒）"), true);
    }

    /** 这顶头盔自己还剩多少秒；没戴头盔或没附魔就是 0 */
    public static int helmetCharge(ServerPlayer player) {
        ItemStack stack = player.getItemBySlot(EquipmentSlot.HEAD);
        if (stack.isEmpty()) {
            return 0;
        }
        int level = EnchantmentHelper.getItemEnchantmentLevel(JiuweiMod.RAD_GUARD.get(), stack);
        if (level <= 0) {
            return 0;
        }
        CompoundTag tag = stack.getOrCreateTag();
        if (!tag.contains(TAG_HELM)) {
            tag.putInt(TAG_HELM, RadGuardEnchantment.secondsForLevel(level));
        }
        return Math.max(0, tag.getInt(TAG_HELM));
    }

    private static void setHelmetCharge(ServerPlayer player, int seconds) {
        ItemStack stack = player.getItemBySlot(EquipmentSlot.HEAD);
        if (stack.isEmpty()) {
            return;
        }
        stack.getOrCreateTag().putInt(TAG_HELM, Math.max(0, seconds));
    }

    /** 蓝条上显示的总秒数：头盔剩余 + 药池剩余 */
    public static int shieldSeconds(ServerPlayer player) {
        return helmetCharge(player) + getPool(player);
    }

    /** 每秒调一次；不在圈里直接返回（不消耗也不回复） */
    public static void tick(ServerPlayer player) {
        if (!RadiationZone.isInZone(player.getX(), player.getZ())) {
            // 出圈了：只有头盔带「防毒修复」才慢慢补防护池，没有就一动不动
            regenOutsideZone(player);
            return;
        }
        int helm = helmetCharge(player);
        if (helm > 0) {
            setHelmetCharge(player, helm - 1);
            if (helm == 1) {
                breakHelmet(player);
            }
            return;
        }
        int pool = getPool(player);
        if (pool > 0) {
            setPool(player, pool - 1);
            return;
        }
        erode(player);
    }

    /** 给刚卖出去 / 刚发下去的头盔按附魔等级预置防护时长（商人卖头盔时用） */
    public static void primeHelmet(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        int level = EnchantmentHelper.getItemEnchantmentLevel(JiuweiMod.RAD_GUARD.get(), stack);
        stack.getOrCreateTag().putInt(TAG_HELM, RadGuardEnchantment.secondsForLevel(level));
    }

    /** 圈外回蓝：头盔带「防毒修复」才生效，1 级每 5 秒 +1，2 级每 3 秒 +1 */
    private static void regenOutsideZone(ServerPlayer player) {
        ItemStack hat = player.getItemBySlot(EquipmentSlot.HEAD);
        if (hat.isEmpty()) {
            return;
        }
        int level = EnchantmentHelper.getItemEnchantmentLevel(JiuweiMod.RAD_REPAIR.get(), hat);
        if (level <= 0) {
            return;
        }
        long intervalTicks = 20L * (level >= 2 ? 3L : 5L);
        if (player.level().getGameTime() % intervalTicks != 0L) {
            return;
        }
        int pool = getPool(player);
        if (pool < POOL_MAX) {
            setPool(player, pool + 1);
        }
    }

    /** 时长耗尽：这顶头盔直接报废，不管耐久剩多少 */
    private static void breakHelmet(ServerPlayer player) {
        ItemStack stack = player.getItemBySlot(EquipmentSlot.HEAD);
        if (stack.isEmpty()) {
            return;
        }
        if (EnchantmentHelper.getItemEnchantmentLevel(JiuweiMod.RAD_GUARD.get(), stack) <= 0) {
            return;
        }
        stack.shrink(1);
        player.displayClientMessage(Component.literal("§c防毒面具报废了 §7（防护时长耗尽，耐久再好也没用）"), true);
    }

    private static void erode(ServerPlayer player) {
        int armor = ArmorPlates.getCurrent(player);
        if (armor > 0) {
            ArmorPlates.setCurrent(player, Math.max(0, armor - ARMOR_PER_SEC));
        } else {
            player.setHealth(Math.max(0.0F, player.getHealth() - HEALTH_PER_SEC));
        }
        long now = player.level().getGameTime();
        long last = LAST_WARN.getOrDefault(player.getUUID(), Long.MIN_VALUE);
        if (now - last >= WARN_INTERVAL) {
            LAST_WARN.put(player.getUUID(), now);
            player.displayClientMessage(Component.literal(armor > 0
                    ? "§c☢ 辐射侵蚀护甲 §7-" + ARMOR_PER_SEC + " / 秒"
                    : "§4☢ 护甲已空，正在扣血 §7-" + (int) HEALTH_PER_SEC + " / 秒"), true);
        }
    }
}
