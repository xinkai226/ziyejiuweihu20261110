package com.ziyete.jiuwei.network;

import com.ziyete.jiuwei.link.TacticalSlots;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.List;
import java.util.function.Supplier;

/**
 * 0.6.76 服务端 → 客户端：Q/E 战术槽全量状态（HUD 与独立界面共用这一份）。
 * 只在槽变化 / 铭刻异动 / 登录重生时发，不每 tick 发。
 *
 * <p>0.6.77：槽改成真持有 {@code ItemStack} 之后，这里多带两段物品 NBT（{@code stacks}），
 * 客户端直接照它渲染，不再回背包找那一格 —— 否则"装备了还在背包里显示一遍"的老毛病又会回来。
 * 技能槽多带一个 {@code bindKeys}（SSC 的 active_skill 键名），按 Q/E 时按它精确代发。
 *
 * <p>0.6.78：SSC 的技能清单改由**服务端读 {@code data/}** 算好后随这一包下发（{@code ssc*} 那几段）。
 * 0.6.77 让客户端自己读 {@code data/}，实机结果是名字对、技能全空。名称只下发"语言键 + 兜底名"，
 * 翻译留在客户端做，免得服务端是英文语言时把中文名字换成英文。
 */
public class TacticalSyncPacket {

    /** 每槽：kind / invIndex(旧字段，恒 -1) / itemId / skillId / name / bindKey / 物品 NBT */
    public final String[] kinds = new String[2];
    public final int[] invIndex = new int[2];
    public final String[] itemIds = new String[2];
    public final String[] skillIds = new String[2];
    public final String[] names = new String[2];
    public final String[] bindKeys = new String[2];
    public final CompoundTag[] stacks = new CompoundTag[2];

    public final int throwLimit;
    public final int extraThrowLevel;
    public final int recycleLevel;
    public final int recycleInterval;
    public final int expandLevel;
    public final int aimLevel;
    public final boolean linked;

    /** SSC 技能清单（服务端算好的当前形态可装技能） */
    public static final int SSC_MAX = 32;
    public final boolean sscInstalled;
    public final String[] sscNameKeys;
    public final String[] sscNames;
    public final String[] sscSubs;
    public final String[] sscTags;
    public final String[] sscIds;
    public final String[] sscKeys;

    public TacticalSyncPacket(ServerPlayer p, boolean linked) {
        for (int i = 0; i < 2; i++) {
            CompoundTag slot = TacticalSlots.get(p, i);
            kinds[i] = slot == null ? "" : slot.getString("k");
            invIndex[i] = -1;
            itemIds[i] = slot == null ? "" : slot.getString("d");
            skillIds[i] = slot == null ? "" : TacticalSlots.skillIdOf(p, i);
            names[i] = slot == null ? "" : slot.getString("n");
            bindKeys[i] = slot == null ? "" : slot.getString("key");
            stacks[i] = TacticalSlots.stackNbt(p, i);
        }
        this.throwLimit = TacticalSlots.throwLimit(p);
        this.extraThrowLevel = TacticalSlots.extraThrowLevel(p);
        this.recycleLevel = TacticalSlots.recycleLevel(p);
        this.recycleInterval = TacticalSlots.recycleIntervalSeconds(p);
        this.expandLevel = TacticalSlots.expandLevel(p);
        this.aimLevel = TacticalSlots.aimLevel(p);
        this.linked = linked;

        boolean ssc = false;
        List<String[]> rows = List.of();
        try {
            ssc = com.ziyete.jiuwei.link.SscSkillIndex.installed();
            if (ssc) {
                rows = com.ziyete.jiuwei.link.SscSkillIndex.forForm(
                        p.level().getServer(), com.ziyete.jiuwei.compat.SscFormState.formId(p));
            }
        } catch (Throwable ignored) {
            rows = List.of();
        }
        int n = Math.min(rows.size(), SSC_MAX);
        sscInstalled = ssc;
        sscNameKeys = new String[n];
        sscNames = new String[n];
        sscSubs = new String[n];
        sscTags = new String[n];
        sscIds = new String[n];
        sscKeys = new String[n];
        for (int i = 0; i < n; i++) {
            String[] r = rows.get(i);
            sscNameKeys[i] = r[0];
            sscNames[i] = r[1];
            sscSubs[i] = r[2];
            sscTags[i] = r[3];
            sscIds[i] = r[4];
            sscKeys[i] = r[5];
        }
    }

    private TacticalSyncPacket(FriendlyByteBuf buf) {
        for (int i = 0; i < 2; i++) {
            kinds[i] = buf.readUtf(16);
            invIndex[i] = buf.readVarInt();
            itemIds[i] = buf.readUtf(96);
            skillIds[i] = buf.readUtf(128);
            names[i] = buf.readUtf(64);
            bindKeys[i] = buf.readUtf(96);
            CompoundTag tag = buf.readNbt();
            stacks[i] = tag == null ? new CompoundTag() : tag;
        }
        throwLimit = buf.readVarInt();
        extraThrowLevel = buf.readVarInt();
        recycleLevel = buf.readVarInt();
        recycleInterval = buf.readVarInt();
        expandLevel = buf.readVarInt();
        aimLevel = buf.readVarInt();
        linked = buf.readBoolean();

        sscInstalled = buf.readBoolean();
        int n = buf.readVarInt();
        sscNameKeys = new String[n];
        sscNames = new String[n];
        sscSubs = new String[n];
        sscTags = new String[n];
        sscIds = new String[n];
        sscKeys = new String[n];
        for (int i = 0; i < n; i++) {
            sscNameKeys[i] = buf.readUtf(160);
            sscNames[i] = buf.readUtf(96);
            sscSubs[i] = buf.readUtf(64);
            sscTags[i] = buf.readUtf(32);
            sscIds[i] = buf.readUtf(160);
            sscKeys[i] = buf.readUtf(96);
        }
    }

    public static void encode(TacticalSyncPacket msg, FriendlyByteBuf buf) {
        for (int i = 0; i < 2; i++) {
            buf.writeUtf(msg.kinds[i], 16);
            buf.writeVarInt(msg.invIndex[i]);
            buf.writeUtf(msg.itemIds[i], 96);
            buf.writeUtf(msg.skillIds[i], 128);
            buf.writeUtf(msg.names[i], 64);
            buf.writeUtf(msg.bindKeys[i], 96);
            buf.writeNbt(msg.stacks[i]);
        }
        buf.writeVarInt(msg.throwLimit);
        buf.writeVarInt(msg.extraThrowLevel);
        buf.writeVarInt(msg.recycleLevel);
        buf.writeVarInt(msg.recycleInterval);
        buf.writeVarInt(msg.expandLevel);
        buf.writeVarInt(msg.aimLevel);
        buf.writeBoolean(msg.linked);

        buf.writeBoolean(msg.sscInstalled);
        buf.writeVarInt(msg.sscNames.length);
        for (int i = 0; i < msg.sscNames.length; i++) {
            buf.writeUtf(msg.sscNameKeys[i], 160);
            buf.writeUtf(msg.sscNames[i], 96);
            buf.writeUtf(msg.sscSubs[i], 64);
            buf.writeUtf(msg.sscTags[i], 32);
            buf.writeUtf(msg.sscIds[i], 160);
            buf.writeUtf(msg.sscKeys[i], 96);
        }
    }

    public static TacticalSyncPacket decode(FriendlyByteBuf buf) {
        return new TacticalSyncPacket(buf);
    }

    public static void handle(TacticalSyncPacket msg, Supplier<NetworkEvent.Context> ctx) {
        NetworkEvent.Context context = ctx.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> com.ziyete.jiuwei.client.TacticalClientState.apply(msg)));
        context.setPacketHandled(true);
    }
}
