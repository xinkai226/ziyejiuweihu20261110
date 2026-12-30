package com.ziyete.jiuwei.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 服务端 -> 客户端：同步"我这张地图上能看见的撤离点"。
 * 绿色点人人都有；黄色紧急点服务端只发给本人和同队，所以包里不用再带归属信息。
 * 每条：{type, x, y, z}
 */
public class EvacPointsPacket {

    public final String dimension;
    public final List<int[]> points;

    public EvacPointsPacket(String dimension, List<int[]> points) {
        this.dimension = dimension;
        this.points = points;
    }

    public static void encode(EvacPointsPacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.dimension);
        buf.writeVarInt(msg.points.size());
        for (int[] p : msg.points) {
            buf.writeByte(p[0]);
            buf.writeVarInt(p[1]);
            buf.writeVarInt(p[2]);
            buf.writeVarInt(p[3]);
        }
    }

    public static EvacPointsPacket decode(FriendlyByteBuf buf) {
        String dim = buf.readUtf();
        int n = buf.readVarInt();
        List<int[]> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            int type = buf.readByte();
            int x = buf.readVarInt();
            int y = buf.readVarInt();
            int z = buf.readVarInt();
            list.add(new int[]{type, x, y, z});
        }
        return new EvacPointsPacket(dim, list);
    }

    public static void handle(EvacPointsPacket msg, Supplier<NetworkEvent.Context> ctx) {
        NetworkEvent.Context context = ctx.get();
        context.enqueueWork(() -> {
            if (net.minecraftforge.fml.loading.FMLEnvironment.dist.isClient()) {
                com.ziyete.jiuwei.client.EvacPointClient.apply(msg.dimension, msg.points);
            }
        });
        context.setPacketHandled(true);
    }
}
