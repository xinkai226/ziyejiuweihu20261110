package com.ziyete.jiuwei.economy;

import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * 九尾经济：每名玩家独立存 NBT（jiuwei:coins）。
 * 赚钱方式：对非玩家生物造成伤害，按 伤害×0.5 折算（向下取整，最少 1）。
 */
public final class Wallet {

    public static final String TAG = "jiuwei:coins";
    public static final int RANDOM_GUN_COST = 700;
    public static final int SPECIFIC_GUN_COST = 5000;
    /** 指定买加特林（minigun / gatling / m134）的单独价格 */
    public static final int MINIGUN_COST = 9500;
    public static final int ATTACHMENT_COST = 500;
    /** 面板里指定买一本铭刻附魔书 */
    public static final int BOOK_COST = 2500;
    /** 命中敌对生物的固定赏金 */
    public static final int HIT_BOUNTY = 10;

    private Wallet() {}

    public static int get(ServerPlayer player) {
        CompoundTag data = player.getPersistentData();
        return Math.max(0, data.getInt(TAG));
    }

    public static void add(ServerPlayer player, int amount) {
        if (amount <= 0) {
            return;
        }
        CompoundTag data = player.getPersistentData();
        int now = Math.max(0, data.getInt(TAG)) + amount;
        data.putInt(TAG, now);
        sync(player, now);
    }

    public static boolean spend(ServerPlayer player, int cost) {
        CompoundTag data = player.getPersistentData();
        int now = Math.max(0, data.getInt(TAG));
        if (now < cost) {
            player.displayClientMessage(Component.literal("经济不足：需要 " + cost + "，你现在 " + now)
                    .withStyle(ChatFormatting.RED), true);
            return false;
        }
        data.putInt(TAG, now - cost);
        sync(player, now - cost);
        return true;
    }

    /** 静默扣款：钱不够返回 false，不弹提示（自动结算用） */
    public static boolean trySpend(ServerPlayer player, int cost) {
        CompoundTag data = player.getPersistentData();
        int now = Math.max(0, data.getInt(TAG));
        if (now < cost) {
            return false;
        }
        data.putInt(TAG, now - cost);
        sync(player, now - cost);
        return true;
    }

    public static boolean has(ServerPlayer player, int cost) {
        return get(player) >= cost;
    }

    /** 直接设定余额（自测 / 管理指令用） */
    public static void set(ServerPlayer player, int value) {
        CompoundTag data = player.getPersistentData();
        data.putInt(TAG, Math.max(0, value));
        sync(player, Math.max(0, value));
    }

    private static void sync(ServerPlayer player, int value) {
        com.ziyete.jiuwei.network.JiuweiNetwork.sendWallet(player, value);
    }
}
