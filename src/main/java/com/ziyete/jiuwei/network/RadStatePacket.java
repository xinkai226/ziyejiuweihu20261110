package com.ziyete.jiuwei.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 服务端 -> 客户端：每秒推一次辐射圈状态。
 * phase 见 RadiationZone（0 静默 / 1 扩散 / 2 全图 / 3 消退）；
 * edge 是"到边界还有多少格"，正数在圈里、负数在圈外，HUD 直接拿来显示。
 */
public class RadStatePacket {

    public final int phase;
    public final int remainSeconds;
    public final float radius;
    public final float centerX;
    public final float centerZ;
    public final boolean inZone;
    public final float edge;
    /** 剩余总防护秒数（头盔 + 药池），给蓝条用 */
    public final int shield;

    public RadStatePacket(int phase, int remainSeconds, float radius,
                          float centerX, float centerZ, boolean inZone, float edge, int shield) {
        this.phase = phase;
        this.remainSeconds = remainSeconds;
        this.radius = radius;
        this.centerX = centerX;
        this.centerZ = centerZ;
        this.inZone = inZone;
        this.edge = edge;
        this.shield = shield;
    }

    public static void encode(RadStatePacket msg, FriendlyByteBuf buf) {
        buf.writeByte(msg.phase);
        buf.writeVarInt(msg.remainSeconds);
        buf.writeFloat(msg.radius);
        buf.writeFloat(msg.centerX);
        buf.writeFloat(msg.centerZ);
        buf.writeBoolean(msg.inZone);
        buf.writeFloat(msg.edge);
        buf.writeVarInt(msg.shield);
    }

    public static RadStatePacket decode(FriendlyByteBuf buf) {
        return new RadStatePacket(buf.readByte(), buf.readVarInt(), buf.readFloat(),
                buf.readFloat(), buf.readFloat(), buf.readBoolean(), buf.readFloat(), buf.readVarInt());
    }

    public static void handle(RadStatePacket msg, Supplier<NetworkEvent.Context> ctx) {
        NetworkEvent.Context context = ctx.get();
        context.enqueueWork(() -> {
            if (net.minecraftforge.fml.loading.FMLEnvironment.dist.isClient()) {
                com.ziyete.jiuwei.client.RadiationHud.apply(msg.phase, msg.remainSeconds, msg.radius,
                        msg.centerX, msg.centerZ, msg.inZone, msg.edge, msg.shield);
            }
        });
        context.setPacketHandled(true);
    }
}
