package com.ziyete.jiuwei.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 0.6.17 服务端 -> 客户端：某个临时共享模型已下线（作者离线超时 / OP 手动撤下）。
 * <p>
 * 客户端只做一件事：把这句提示打出来，并记到本地名单里（下次进服不再期待它）。
 * 真正的 cache 目录由 YSM 自己维护（我们用 modelId 定位不到它的 hash 目录，不硬删）。
 */
public class YsmEvictPacket {

    public final String modelId;

    public YsmEvictPacket(String modelId) {
        this.modelId = modelId == null ? "" : modelId;
    }

    public static void encode(YsmEvictPacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.modelId, 64);
    }

    public static YsmEvictPacket decode(FriendlyByteBuf buf) {
        return new YsmEvictPacket(buf.readUtf(64));
    }

    public static void handle(YsmEvictPacket msg, Supplier<NetworkEvent.Context> ctx) {
        NetworkEvent.Context context = ctx.get();
        context.enqueueWork(() -> {
            ClientUiBridge.get().ysmEvicted(msg.modelId);
        });
        context.setPacketHandled(true);
    }
}
