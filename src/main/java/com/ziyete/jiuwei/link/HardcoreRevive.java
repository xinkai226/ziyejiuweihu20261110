package com.ziyete.jiuwei.link;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * 快速复苏（极限模式）：身上带"快速救援"附魔时，极限难度下能硬扛两次死亡。
 * 每次顶掉死亡 → 满血复活，人直接扔到地面以上 200 格的天空，伞自动打开落下去。
 * 次数用完就按原版极限模式走（一次都不剩）。
 */
public final class HardcoreRevive {

    public static final int MAX_CHARGES = 2;
    /** 复活点离地高度（用户要求：天空 200 格） */
    public static final int SKY_HEIGHT = 200;

    private static final String TAG_LEFT = "jiuwei:revive_left";

    private HardcoreRevive() {}

    /** 剩余次数；没写过就是满 2 次 */
    public static int left(ServerPlayer player) {
        if (!player.getPersistentData().contains(TAG_LEFT)) {
            return MAX_CHARGES;
        }
        return Math.max(0, Math.min(MAX_CHARGES, player.getPersistentData().getInt(TAG_LEFT)));
    }

    public static void setLeft(ServerPlayer player, int value) {
        player.getPersistentData().putInt(TAG_LEFT, Math.max(0, Math.min(MAX_CHARGES, value)));
    }

    /** 极限模式 + 有快速救援附魔 + 还有次数 */
    public static boolean canRevive(ServerPlayer player) {
        if (!player.serverLevel().getLevelData().isHardcore()) {
            return false;
        }
        if (left(player) <= 0) {
            return false;
        }
        return com.ziyete.jiuwei.item.QuickBooks.hasQuickRescue(player);
    }

    /** 顶掉这次死亡：扣次数、满血、丢上天空 200 格并开伞 */
    public static void revive(ServerPlayer player) {
        int left = left(player) - 1;
        setLeft(player, left);

        player.setHealth(player.getMaxHealth());
        // 快速复苏顶掉死亡：补一次免费自救（用户口径）
        com.ziyete.jiuwei.link.Downed.setFreeRescue(player, com.ziyete.jiuwei.link.Downed.freeRescueLeft(player) + 1);
        player.getFoodData().setFoodLevel(20);
        player.clearFire();
        player.removeEffect(MobEffects.POISON);
        player.removeEffect(MobEffects.WITHER);
        player.removeEffect(MobEffects.MOVEMENT_SLOWDOWN);
        player.removeEffect(MobEffects.WEAKNESS);
        player.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 100, 2, false, false));
        player.invulnerableTime = 60;
        player.hurtTime = 0;

        ServerLevel level = player.serverLevel();
        BlockPos base = player.blockPosition();
        int x = base.getX();
        int z = base.getZ();
        int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        int y = Math.max(ground, base.getY()) + SKY_HEIGHT;
        player.teleportTo(level, x + 0.5D, y, z + 0.5D, player.getYRot(), player.getXRot());
        player.setDeltaMovement(0.0D, 0.0D, 0.0D);
        Parachute.forceOpen(player);

        player.displayClientMessage(Component.literal("快速复苏 · 极限模式顶掉了一次死亡（剩 " + left + " 次）")
                .withStyle(ChatFormatting.LIGHT_PURPLE), false);
        player.displayClientMessage(Component.literal("复活点在天空 " + SKY_HEIGHT + " 格，伞已打开 · 挑好落点")
                .withStyle(ChatFormatting.AQUA), false);
        com.mojang.logging.LogUtils.getLogger().info("[复苏] {} 极限模式复活，剩余 {} 次，落点 y={}（地面 {}）",
                player.getName().getString(), left, y, ground);
    }
}
