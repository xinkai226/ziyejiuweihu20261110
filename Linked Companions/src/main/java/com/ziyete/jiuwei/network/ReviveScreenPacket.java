package com.ziyete.jiuwei.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 0.6.76 服务端 → 客户端：被空投复活的人要过一遍 1.5 秒黑屏（渐黑 0.5 / 全黑 0.5 / 渐亮 0.5）。
 * 没字段，纯触发。
 */
public class ReviveScreenPacket {

    public ReviveScreenPacket() {
    }

    public static void encode(ReviveScreenPacket msg, FriendlyByteBuf buf) {
    }

    public static ReviveScreenPacket decode(FriendlyByteBuf buf) {
        return new ReviveScreenPacket();
    }

    public static void handle(ReviveScreenPacket msg, Supplier<NetworkEvent.Context> ctx) {
        NetworkEvent.Context context = ctx.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> com.ziyete.jiuwei.client.ReviveCurtain.trigger()));
        context.setPacketHandled(true);
    }
}
