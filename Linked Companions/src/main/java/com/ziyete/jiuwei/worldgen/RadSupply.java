package com.ziyete.jiuwei.worldgen;

import com.ziyete.jiuwei.port.PD;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * 补给兵在辐射维度里提供的「重置辐射值」：价格 0，补给间隔 60 秒。
 *
 * <p>单击九尾补给兵时触发（长按照旧是连杀装载界面），直接把防护池补满到 300 秒；
 * 60 秒内再点不会重复生效，只提示还剩多少秒可再补。
 * <p>冷却记在玩家自己的持久数据 jiuwei:rad_supply_cd 上（游戏刻）。
 */
public final class RadSupply {

    private static final String TAG_CD = "jiuwei:rad_supply_cd";
    private static final int COOLDOWN_SECONDS = 60;

    /** 九尾狐这边的补充：要花钱，冷却短 */
    private static final String TAG_FOX_CD = "jiuwei:rad_fox_cd";
    public static final int FOX_COOLDOWN_SECONDS = 40;
    public static final int FOX_COST = 1500;

    private RadSupply() {}

    /** 返回 true 表示这次真的补了，false 表示还在冷却里 */
    public static boolean reset(ServerPlayer player) {
        long now = player.level().getGameTime();
        long last = PD.of(player).getLong(TAG_CD);
        long need = COOLDOWN_SECONDS * 20L;
        if (now - last < need) {
            int left = (int) Math.ceil((need - (now - last)) / 20.0D);
            player.displayClientMessage(Component.literal(
                    "§7补给兵：辐射防护刚补过，§b" + left + " §7秒后才能再补"), true);
            return false;
        }
        PD.of(player).putLong(TAG_CD, now);
        RadiationProtection.setPool(player, RadiationProtection.POOL_MAX);
        player.displayClientMessage(Component.literal(
                "§b☢ 补给兵：辐射防护已重置满 §7（300 秒，免费，60 秒一次）").withStyle(
                net.minecraft.ChatFormatting.AQUA), false);
        return true;
    }

    /**
     * 九尾狐身上的补充：扣 1500 经济，冷却 40 秒，补满 300 秒。
     * <p>已经满池的时候不扣钱（免得白烧）。
     */
    public static boolean refillByFox(ServerPlayer player) {
        long now = player.level().getGameTime();
        long last = PD.of(player).getLong(TAG_FOX_CD);
        long need = FOX_COOLDOWN_SECONDS * 20L;
        if (now - last < need) {
            int left = (int) Math.ceil((need - (now - last)) / 20.0D);
            player.displayClientMessage(Component.literal(
                    "§7九尾：刚补过，§b" + left + " §7秒后才能再补"), true);
            return false;
        }
        if (RadiationProtection.getPool(player) >= RadiationProtection.POOL_MAX) {
            player.displayClientMessage(Component.literal(
                    "§7九尾：你的防辐射已经满了，这笔钱先省着"), true);
            return false;
        }
        if (!com.ziyete.jiuwei.economy.Wallet.spend(player, FOX_COST)) {
            player.displayClientMessage(Component.literal(
                    "§c九尾：钱不够，补满要 §e" + FOX_COST + "§c 经济"), true);
            return false;
        }
        PD.of(player).putLong(TAG_FOX_CD, now);
        RadiationProtection.setPool(player, RadiationProtection.POOL_MAX);
        player.displayClientMessage(Component.literal(
                "§5🦊 九尾：防辐射补满 §7（300 秒，-" + FOX_COST + " 经济，40 秒一次）").withStyle(
                net.minecraft.ChatFormatting.LIGHT_PURPLE), false);
        return true;
    }
}
