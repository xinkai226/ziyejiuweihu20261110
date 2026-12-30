package com.ziyete.jiuwei.network;

import com.ziyete.jiuwei.link.YsmShare;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 0.6.17 客户端 -> 服务端：YSM 模型上传（分块）。
 * <p>
 * phase 0 = 开场（modelId + 总块数）
 * phase 1 = 数据块（index + bytes）
 * phase 2 = 收尾
 */
public class YsmUploadPacket {

    public static final byte BEGIN = 0;
    public static final byte DATA = 1;
    public static final byte END = 2;

    public final byte phase;
    public final String modelId;
    public final int index;
    public final byte[] payload;

    public YsmUploadPacket(byte phase, String modelId, int index, byte[] payload) {
        this.phase = phase;
        this.modelId = modelId == null ? "" : modelId;
        this.index = index;
        this.payload = payload == null ? new byte[0] : payload;
    }

    public static YsmUploadPacket begin(String modelId, int totalChunks) {
        return new YsmUploadPacket(BEGIN, modelId, totalChunks, null);
    }

    public static YsmUploadPacket data(String modelId, int index, byte[] payload) {
        return new YsmUploadPacket(DATA, modelId, index, payload);
    }

    public static YsmUploadPacket end(String modelId) {
        return new YsmUploadPacket(END, modelId, 0, null);
    }

    public static void encode(YsmUploadPacket msg, FriendlyByteBuf buf) {
        buf.writeByte(msg.phase);
        buf.writeUtf(msg.modelId, 64);
        buf.writeVarInt(msg.index);
        if (msg.phase == DATA) {
            buf.writeByteArray(msg.payload);
        }
    }

    public static YsmUploadPacket decode(FriendlyByteBuf buf) {
        byte phase = buf.readByte();
        String modelId = buf.readUtf(64);
        int index = buf.readVarInt();
        byte[] payload = phase == DATA ? buf.readByteArray(64 * 1024) : null;
        return new YsmUploadPacket(phase, modelId, index, payload);
    }

    public static void handle(YsmUploadPacket msg, Supplier<NetworkEvent.Context> ctx) {
        NetworkEvent.Context context = ctx.get();
        context.enqueueWork(() -> {
            ServerPlayer player = context.getSender();
            if (player == null) {
                return;
            }
            String error = switch (msg.phase) {
                case BEGIN -> YsmShare.begin(player, msg.modelId, msg.index);
                case DATA -> YsmShare.chunk(player, msg.index, msg.payload);
                case END -> YsmShare.finish(player);
                default -> "未知的上传阶段 " + msg.phase;
            };
            if (error != null && !error.isEmpty()) {
                player.displayClientMessage(net.minecraft.network.chat.Component.literal("[YSM] " + error), false);
            }
        });
        context.setPacketHandled(true);
    }
}
