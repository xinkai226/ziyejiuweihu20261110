package com.ziyete.jiuwei.network;

import com.ziyete.jiuwei.link.TacticalSlots;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 0.6.76 客户端 → 服务端：Q/E 战术槽的装备 / 清空 / 触发。
 * 服务端全量校验（那一格确实有那件东西、数量不超上限、TACZ 是否解锁），客户端只做表现。
 *
 * <p>0.6.77：装备改成"整格搬走"（槽真持有物品），装技能多带一个 SSC 的键名（{@code bindKey}）。
 */
public class TacticalEquipPacket {

    public static final byte EQUIP_ITEM = 0;
    public static final byte EQUIP_SKILL = 1;
    public static final byte CLEAR = 2;
    public static final byte TRIGGER = 3;

    public final byte action;
    public final int which;
    public final int invIndex;
    public final String skillId;
    public final String name;
    public final String bindKey;

    public TacticalEquipPacket(byte action, int which, int invIndex, String skillId, String name) {
        this(action, which, invIndex, skillId, name, "");
    }

    public TacticalEquipPacket(byte action, int which, int invIndex,
                               String skillId, String name, String bindKey) {
        this.action = action;
        this.which = which;
        this.invIndex = invIndex;
        this.skillId = skillId == null ? "" : skillId;
        this.name = name == null ? "" : name;
        this.bindKey = bindKey == null ? "" : bindKey;
    }

    public static TacticalEquipPacket equipItem(int which, int invIndex) {
        return new TacticalEquipPacket(EQUIP_ITEM, which, invIndex, "", "");
    }

    public static TacticalEquipPacket equipSkill(int which, String skillId, String name) {
        return new TacticalEquipPacket(EQUIP_SKILL, which, -1, skillId, name, "");
    }

    public static TacticalEquipPacket equipSkill(int which, String skillId, String name, String bindKey) {
        return new TacticalEquipPacket(EQUIP_SKILL, which, -1, skillId, name, bindKey);
    }

    public static TacticalEquipPacket clear(int which) {
        return new TacticalEquipPacket(CLEAR, which, -1, "", "");
    }

    public static TacticalEquipPacket trigger(int which) {
        return new TacticalEquipPacket(TRIGGER, which, -1, "", "");
    }

    public static void encode(TacticalEquipPacket msg, FriendlyByteBuf buf) {
        buf.writeByte(msg.action);
        buf.writeByte(msg.which);
        buf.writeVarInt(msg.invIndex);
        buf.writeUtf(msg.skillId, 128);
        buf.writeUtf(msg.name, 64);
        buf.writeUtf(msg.bindKey, 96);
    }

    public static TacticalEquipPacket decode(FriendlyByteBuf buf) {
        return new TacticalEquipPacket(buf.readByte(), buf.readByte(), buf.readVarInt(),
                buf.readUtf(128), buf.readUtf(64), buf.readUtf(96));
    }

    public static void handle(TacticalEquipPacket msg, Supplier<NetworkEvent.Context> ctx) {
        NetworkEvent.Context context = ctx.get();
        context.enqueueWork(() -> {
            ServerPlayer player = context.getSender();
            if (player == null || msg.which < 0 || msg.which > 1) {
                return;
            }
            switch (msg.action) {
                case EQUIP_ITEM -> {
                    String error = TacticalSlots.equipItem(player, msg.which, msg.invIndex);
                    if (error != null) {
                        player.displayClientMessage(Component.literal(error), true);
                    }
                }
                case EQUIP_SKILL -> {
                    String error = TacticalSlots.equipSkill(player, msg.which,
                            msg.skillId, msg.name, msg.bindKey);
                    if (error != null) {
                        player.displayClientMessage(Component.literal(error), true);
                    }
                }
                case CLEAR -> TacticalSlots.clear(player, msg.which);
                case TRIGGER -> TacticalSlots.trigger(player, msg.which);
                default -> {
                }
            }
        });
        context.setPacketHandled(true);
    }
}
