package com.ziyete.jiuwei.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 服务端 -> 客户端：状态面板左下角那格"宠物头像"。
 *
 * state 0 = 不显示（没绑九尾 / 走散 / 不在附近）
 * state 1 = 活着（画彩色狐脸，variant 0 冰狐 / 1 狐狐）
 * state 2 = 阵亡（画灰脸，右上角写剩余秒数 seconds）
 */
public class FoxHudPacket {

    public final byte state;
    public final byte variant;
    public final int seconds;

    public FoxHudPacket(byte state, int variant, int seconds) {
        this.state = state;
        // 0 冰九尾 / 1 紫夜 / 2 霜风狼：这里以前也夹在 0..1，狼的 2 一发出去就变紫夜脸（0.6.27 修）
        this.variant = (byte) Math.max(0, Math.min(2, variant));
        this.seconds = Math.max(0, seconds);
    }

    public static void encode(FoxHudPacket msg, FriendlyByteBuf buf) {
        buf.writeByte(msg.state);
        buf.writeByte(msg.variant);
        buf.writeVarInt(msg.seconds);
    }

    public static FoxHudPacket decode(FriendlyByteBuf buf) {
        return new FoxHudPacket(buf.readByte(), buf.readByte(), buf.readVarInt());
    }

    public static void handle(FoxHudPacket msg, Supplier<NetworkEvent.Context> ctx) {
        NetworkEvent.Context context = ctx.get();
        context.enqueueWork(() -> {
            if (net.minecraftforge.fml.loading.FMLEnvironment.dist.isClient()) {
                com.ziyete.jiuwei.client.JiuweiClientState.setFoxHud(msg.state, msg.variant, msg.seconds);
            }
        });
        context.setPacketHandled(true);
    }
}
