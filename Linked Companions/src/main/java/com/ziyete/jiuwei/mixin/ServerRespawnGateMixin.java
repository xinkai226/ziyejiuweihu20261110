package com.ziyete.jiuwei.mixin;

import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 0.6.16：玩家真死后的重生冷却门。
 * <p>
 * 原版死亡界面点「重生」就是发 PERFORM_RESPAWN，这里在 HEAD 处挡一下：
 * 冷却没走完就取消，等 PlayerRevive.tick 到点后由服务端主动帮他重生。
 * 注入失败不影响游戏（jiuwei.mixins.json 里 defaultRequire = 0）。
 */
@Mixin(ServerGamePacketListenerImpl.class)
public class ServerRespawnGateMixin {

    @Shadow
    public ServerPlayer player;

    @Inject(method = "handleClientCommand", at = @At("HEAD"), cancellable = true)
    private void jiuwei$gateRespawn(ServerboundClientCommandPacket packet, CallbackInfo ci) {
        if (packet.getAction() != ServerboundClientCommandPacket.Action.PERFORM_RESPAWN) {
            return;
        }
        if (com.ziyete.jiuwei.link.PlayerRevive.blocked(player)) {
            com.ziyete.jiuwei.link.PlayerRevive.notifyWait(player);
            ci.cancel();
        }
    }
}
