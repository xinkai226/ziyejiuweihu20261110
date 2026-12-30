package com.ziyete.jiuwei.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** 客户端 -> 服务端：在撤离点旁边按了 F，请求起倒计时 */
public class EvacActivatePacket {

    public final int type;
    public final int x;
    public final int z;

    public EvacActivatePacket(int type, int x, int z) {
        this.type = type;
        this.x = x;
        this.z = z;
    }

    public static void encode(EvacActivatePacket msg, FriendlyByteBuf buf) {
        buf.writeByte(msg.type);
        buf.writeVarInt(msg.x);
        buf.writeVarInt(msg.z);
    }

    public static EvacActivatePacket decode(FriendlyByteBuf buf) {
        return new EvacActivatePacket(buf.readByte(), buf.readVarInt(), buf.readVarInt());
    }

    public static void handle(EvacActivatePacket msg, Supplier<NetworkEvent.Context> ctx) {
        NetworkEvent.Context context = ctx.get();
        context.enqueueWork(() -> {
            ServerPlayer sender = context.getSender();
            if (sender != null) {
                com.ziyete.jiuwei.economy.EvacPoints.activate(sender, msg.type, msg.x, msg.z);
            }
        });
        context.setPacketHandled(true);
    }
}
