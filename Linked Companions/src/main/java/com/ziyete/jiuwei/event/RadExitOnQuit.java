package com.ziyete.jiuwei.event;

import com.ziyete.jiuwei.command.JiuweiCommands;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 在辐射维度里退出游戏的处理。
 *
 * <p>规则（用户定的）：
 * <ul>
 *   <li>单人游戏：退出后再进，直接在主世界；</li>
 *   <li>多人（非单人）：下线不满 60 秒还能回战区接着打；超过 60 秒再上线就送回主世界。</li>
 * </ul>
 * <p>实现方式是在登出时记时间戳（只记在内存里，服务器一重启就忘，也就等于"超时"），
 * 登录时看玩家当前维度是不是辐射图再决定送不送回去。
 * 送回的落点：优先玩家自己的重生点（必须也在主世界），否则主世界出生点。
 */
@Mod.EventBusSubscriber(modid = com.ziyete.jiuwei.JiuweiMod.MODID)
public final class RadExitOnQuit {

    /** 下线不超过这个时间（毫秒）还能留在战区 */
    public static final long GRACE_MS = 60_000L;

    private static final Map<UUID, Long> QUIT_AT = new HashMap<>();

    private RadExitOnQuit() {}

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (player.level().dimension().equals(JiuweiCommands.RAD_DIM)) {
            QUIT_AT.put(player.getUUID(), System.currentTimeMillis());
        } else {
            QUIT_AT.remove(player.getUUID());
        }
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (!player.level().dimension().equals(JiuweiCommands.RAD_DIM)) {
            QUIT_AT.remove(player.getUUID());
            return;
        }
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        boolean single = server.isSingleplayer();
        Long quit = QUIT_AT.remove(player.getUUID());
        boolean timeout = quit == null || System.currentTimeMillis() - quit > GRACE_MS;
        if (single || timeout) {
            sendBack(player, server, single ? "单人游戏" : "下线已超过 60 秒");
        }
    }

    /** 把玩家送回主世界（重生点优先，其次世界出生点） */
    public static void sendBack(ServerPlayer player, MinecraftServer server, String reason) {
        ServerLevel overworld = server.overworld();
        BlockPos respawn = player.getRespawnPosition();
        BlockPos target;
        if (respawn != null && player.getRespawnDimension().equals(overworld.dimension())) {
            target = respawn;
        } else {
            target = overworld.getSharedSpawnPos();
        }
        player.teleportTo(overworld, target.getX() + 0.5D, target.getY() + 0.1D,
                target.getZ() + 0.5D, player.getYRot(), player.getXRot());
        player.displayClientMessage(Component.literal("§5☢ " + reason
                + "，已把你送回主世界§7（想再进战区请重新用信标集合）")
                .withStyle(ChatFormatting.GRAY), false);
    }
}
