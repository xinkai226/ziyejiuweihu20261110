package com.ziyete.jiuwei.link;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * 复活部署方式（三档）：
 * - 跟随维度 auto（默认，NBT 里没设置过就是它）：只有自制辐射维度跳伞，其他维度跟原版一样落地
 * - 0 原生：跟原版一样，床 / 出生点直接落地
 * - 1 空投：在床上（没床就用世界出生点）正上方 120 格部署，自动开伞落下去
 * <p>
 * OP 用 /jiuwei deploy auto|vanilla|airdrop 显式指定后，就一直按指定的来。
 */
public final class Deploy {

    private static final String TAG_MODE = "jiuwei:deploy_mode";
    public static final int MODE_AUTO = -1;
    public static final int MODE_VANILLA = 0;
    public static final int MODE_AIRDROP = 1;
    /** 空投高度：离地面 300 格（会被世界建筑上限 320 截断，实际离地一般 250 上下） */
    public static final int AIRDROP_HEIGHT = 300;

    private Deploy() {}

    /** 0.6.16：没设置过 = 跟随维度（auto），不能再当成 0 原生 */
    public static int getMode(ServerPlayer player) {
        net.minecraft.nbt.CompoundTag data = player.getPersistentData();
        if (!data.contains(TAG_MODE)) {
            return MODE_AUTO;
        }
        return data.getInt(TAG_MODE);
    }

    /** 这个维度默认要不要跳伞：只有自制辐射维度要 */
    public static boolean autoAirdrop(ServerPlayer player) {
        return player.serverLevel().dimension().location().getPath().equals("radiation_zone");
    }

    public static boolean isAirdrop(ServerPlayer player) {
        int mode = getMode(player);
        if (mode == MODE_AUTO) {
            return autoAirdrop(player);
        }
        return mode == MODE_AIRDROP;
    }

    public static void setMode(ServerPlayer player, int mode) {
        net.minecraft.nbt.CompoundTag data = player.getPersistentData();
        if (mode == MODE_AUTO) {
            data.remove(TAG_MODE);
        } else {
            data.putInt(TAG_MODE, mode == MODE_AIRDROP ? MODE_AIRDROP : MODE_VANILLA);
        }
        String text = mode == MODE_AUTO
                ? "复活部署已切换：跟随维度（只有辐射维度跳伞，其他维度原生落地）"
                : mode == MODE_AIRDROP
                        ? "复活部署已切换：空投（离地 " + AIRDROP_HEIGHT + " 格）"
                        : "复活部署已切换：原生（床 / 出生点落地）";
        player.displayClientMessage(Component.literal(text).withStyle(ChatFormatting.AQUA), false);
    }

    /** 重生瞬间调用：空投模式把人拉到床点上方 120 格并开伞 */
    public static void applyOnRespawn(ServerPlayer player) {
        if (!isAirdrop(player)) {
            return;
        }
        // 重生瞬间不要在另一个维度再搬一次人：那样会把重生流程卡死在死亡界面。
        // 只取当前维度里的落点，床在别的维度时就退回到世界出生点。
        ServerLevel level = player.serverLevel();
        BlockPos base = player.getRespawnPosition();
        ResourceKey<Level> respawnDim = player.getRespawnDimension();
        if (base == null || respawnDim == null || !respawnDim.equals(level.dimension())) {
            base = level.getSharedSpawnPos();
        }
        int x = base.getX();
        int z = base.getZ();
        // 取该列最高实心地面，保证是"离地面"而不是离基岩
        int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        // 1.20.1 建筑上限 320，离地 300 格在山地会被顶棚截断，这里夹一下，别把人塞到世界外
        int ceiling = level.getMaxBuildHeight() - 4;
        int y = Math.min(ground + AIRDROP_HEIGHT, ceiling);
        int actual = Math.max(0, y - ground);
        player.teleportTo(level, x + 0.5D, y, z + 0.5D, player.getYRot(), player.getXRot());
        Parachute.forceOpen(player);
        player.displayClientMessage(Component.literal("空投部署 · 离地 " + actual + " 格，自动开伞"
                        + (actual < AIRDROP_HEIGHT ? "（世界顶只有 " + ceiling + "，塞不下 " + AIRDROP_HEIGHT + " 格）" : ""))
                .withStyle(ChatFormatting.AQUA), false);
        com.mojang.logging.LogUtils.getLogger().info("[部署] 空投复活 {} 到 ({}, {}, {})，地面 y={}",
                player.getName().getString(), x, y, z, ground);
    }
}
