package com.ziyete.jiuwei.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 服务端 -> 客户端：同步"当前维度里模组刷出来的全部话机坐标"。
 * 客户端拿到之后交给旅行地图（JourneyMap）插件，每台话机打一个路点。
 */
public class PhoneWaypointPacket {

    public final String dimension;
    public final List<BlockPos> spots;

    public PhoneWaypointPacket(String dimension, List<BlockPos> spots) {
        this.dimension = dimension;
        this.spots = spots;
    }

    public static void encode(PhoneWaypointPacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.dimension);
        buf.writeVarInt(msg.spots.size());
        for (BlockPos pos : msg.spots) {
            buf.writeBlockPos(pos);
        }
    }

    public static PhoneWaypointPacket decode(FriendlyByteBuf buf) {
        String dim = buf.readUtf();
        int n = buf.readVarInt();
        List<BlockPos> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            list.add(buf.readBlockPos());
        }
        return new PhoneWaypointPacket(dim, list);
    }

    public static void handle(PhoneWaypointPacket msg, Supplier<NetworkEvent.Context> ctx) {
        NetworkEvent.Context context = ctx.get();
        context.enqueueWork(() -> {
            if (net.minecraftforge.fml.loading.FMLEnvironment.dist.isClient()) {
                com.ziyete.jiuwei.client.PhoneWaypointClient.apply(msg.dimension, msg.spots);
            }
        });
        context.setPacketHandled(true);
    }
}
