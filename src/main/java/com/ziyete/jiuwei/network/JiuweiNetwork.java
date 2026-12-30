package com.ziyete.jiuwei.network;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.link.LinkState;
import com.ziyete.jiuwei.skill.JiuweiSkills;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.function.Supplier;

/**
 * 客户端 -> 服务端的按键包。
 * 只传"按了什么键"，所有判定与结算都在服务端做。
 */
public final class JiuweiNetwork {

    private static final String PROTOCOL = "1";

    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(JiuweiMod.MODID, "main"),
            () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);

    public static final byte SKILL_SMITE = 0;
    public static final byte SKILL_ICE = 1;
    public static final byte SKILL_CYCLE = 2;
    public static final byte SKILL_WEATHER = 3;
    public static final byte SKILL_CHANT = 4;
    /** 新的技能栏槽位：0 吟唱 / 1 形态技能A / 2 冰锥 / 3 大技能 */
    public static final byte SKILL_SLOT_CHANT = 5;
    public static final byte SKILL_SLOT_A = 6;
    public static final byte SKILL_SLOT_B = 7;
    public static final byte SKILL_SLOT_ULT = 8;

    private JiuweiNetwork() {}

    public static void register() {
        int id = 0;
        CHANNEL.registerMessage(id++, LinkPacket.class, LinkPacket::encode, LinkPacket::decode, LinkPacket::handle);
        CHANNEL.registerMessage(id++, SkillPacket.class, SkillPacket::encode, SkillPacket::decode, SkillPacket::handle);
        CHANNEL.registerMessage(id++, LinkSyncPacket.class, LinkSyncPacket::encode, LinkSyncPacket::decode,
                LinkSyncPacket::handle);
        CHANNEL.registerMessage(id++, DialoguePacket.class, DialoguePacket::encode, DialoguePacket::decode,
                DialoguePacket::handle);
        CHANNEL.registerMessage(id++, LoadoutPacket.class, LoadoutPacket::encode, LoadoutPacket::decode,
                LoadoutPacket::handle);
        CHANNEL.registerMessage(id++, SwitchVariantPacket.class, SwitchVariantPacket::encode,
                SwitchVariantPacket::decode, SwitchVariantPacket::handle);
        CHANNEL.registerMessage(id++, CompanionSwitchPacket.class, CompanionSwitchPacket::encode,
                CompanionSwitchPacket::decode, CompanionSwitchPacket::handle);
        CHANNEL.registerMessage(id++, SetElementPacket.class, SetElementPacket::encode,
                SetElementPacket::decode, SetElementPacket::handle);
        CHANNEL.registerMessage(id++, BagActionPacket.class, BagActionPacket::encode,
                BagActionPacket::decode, BagActionPacket::handle);
        CHANNEL.registerMessage(id++, BagInvStorePacket.class, BagInvStorePacket::encode,
                BagInvStorePacket::decode, BagInvStorePacket::handle);
        CHANNEL.registerMessage(id++, UpgradePacket.class, UpgradePacket::encode,
                UpgradePacket::decode, UpgradePacket::handle);
        CHANNEL.registerMessage(id++, PlateSyncPacket.class, PlateSyncPacket::encode,
                PlateSyncPacket::decode, PlateSyncPacket::handle);
        CHANNEL.registerMessage(id++, BagSyncPacket.class, BagSyncPacket::encode,
                BagSyncPacket::decode, BagSyncPacket::handle);
        CHANNEL.registerMessage(id++, BagUpgradePacket.class, BagUpgradePacket::encode,
                BagUpgradePacket::decode, BagUpgradePacket::handle);        CHANNEL.registerMessage(id++, BagSecurePacket.class, BagSecurePacket::encode,
                BagSecurePacket::decode, BagSecurePacket::handle);
        CHANNEL.registerMessage(id++, OpenShopPacket.class, OpenShopPacket::encode,
                OpenShopPacket::decode, OpenShopPacket::handle);
        CHANNEL.registerMessage(id++, SpawnChoiceOpenPacket.class, SpawnChoiceOpenPacket::encode,
                SpawnChoiceOpenPacket::decode, SpawnChoiceOpenPacket::handle);
        CHANNEL.registerMessage(id++, SpawnChoiceReplyPacket.class, SpawnChoiceReplyPacket::encode,
                SpawnChoiceReplyPacket::decode, SpawnChoiceReplyPacket::handle);
        CHANNEL.registerMessage(id++, OpenForgePacket.class, OpenForgePacket::encode,
                OpenForgePacket::decode, OpenForgePacket::handle);
        CHANNEL.registerMessage(id++, OpenAnvilPacket.class, OpenAnvilPacket::encode,
                OpenAnvilPacket::decode, OpenAnvilPacket::handle);
        CHANNEL.registerMessage(id++, EggTalkPacket.class, EggTalkPacket::encode,
                EggTalkPacket::decode, EggTalkPacket::handle);
        CHANNEL.registerMessage(id++, EggTalkReplyPacket.class, EggTalkReplyPacket::encode,
                EggTalkReplyPacket::decode, EggTalkReplyPacket::handle);
        CHANNEL.registerMessage(id++, ForgeUpgradePacket.class, ForgeUpgradePacket::encode,
                ForgeUpgradePacket::decode, ForgeUpgradePacket::handle);
        CHANNEL.registerMessage(id++, RefillPacket.class, RefillPacket::encode,
                RefillPacket::decode, RefillPacket::handle);
        CHANNEL.registerMessage(id++, SlidePacket.class, SlidePacket::encode,
                SlidePacket::decode, SlidePacket::handle);
        CHANNEL.registerMessage(id++, ParachutePacket.class, ParachutePacket::encode,
                ParachutePacket::decode, ParachutePacket::handle);
        CHANNEL.registerMessage(id++, ParachuteStatePacket.class, ParachuteStatePacket::encode,
                ParachuteStatePacket::decode, ParachuteStatePacket::handle);
        CHANNEL.registerMessage(id++, DressPacket.class, DressPacket::encode,
                DressPacket::decode, DressPacket::handle);
        CHANNEL.registerMessage(id++, FormPacket.class, FormPacket::encode,
                FormPacket::decode, FormPacket::handle);
        CHANNEL.registerMessage(id++, AiRequestPacket.class, AiRequestPacket::encode,
                AiRequestPacket::decode, AiRequestPacket::handle);
        CHANNEL.registerMessage(id++, AiSavePacket.class, AiSavePacket::encode,
                AiSavePacket::decode, AiSavePacket::handle);
        CHANNEL.registerMessage(id++, AiTestPacket.class, AiTestPacket::encode,
                AiTestPacket::decode, AiTestPacket::handle);
        CHANNEL.registerMessage(id++, AiSyncPacket.class, AiSyncPacket::encode,
                AiSyncPacket::decode, AiSyncPacket::handle);
        CHANNEL.registerMessage(id++, WalletSyncPacket.class, WalletSyncPacket::encode,
                WalletSyncPacket::decode, WalletSyncPacket::handle);
        CHANNEL.registerMessage(id++, DownedSyncPacket.class, DownedSyncPacket::encode,
                DownedSyncPacket::decode, DownedSyncPacket::handle);
        CHANNEL.registerMessage(id++, ShopPacket.class, ShopPacket::encode,
                ShopPacket::decode, ShopPacket::handle);
        CHANNEL.registerMessage(id++, DownedActionPacket.class, DownedActionPacket::encode,
                DownedActionPacket::decode, DownedActionPacket::handle);
        CHANNEL.registerMessage(id++, ShopCatalogRequestPacket.class, ShopCatalogRequestPacket::encode,
                ShopCatalogRequestPacket::decode, ShopCatalogRequestPacket::handle);
        CHANNEL.registerMessage(id++, ShopCatalogPacket.class, ShopCatalogPacket::encode,
                ShopCatalogPacket::decode, ShopCatalogPacket::handle);        CHANNEL.registerMessage(id++, QuickBookResultPacket.class, QuickBookResultPacket::encode,
                QuickBookResultPacket::decode, QuickBookResultPacket::handle);
        CHANNEL.registerMessage(id++, RescueHoldPacket.class, RescueHoldPacket::encode,
                RescueHoldPacket::decode, RescueHoldPacket::handle);
        CHANNEL.registerMessage(id++, OpenForgeRequestPacket.class, OpenForgeRequestPacket::encode,
                OpenForgeRequestPacket::decode, OpenForgeRequestPacket::handle);
        CHANNEL.registerMessage(id++, MarkSyncPacket.class, MarkSyncPacket::encode,
                MarkSyncPacket::decode, MarkSyncPacket::handle);
        CHANNEL.registerMessage(id++, FoxHudPacket.class, FoxHudPacket::encode,
                FoxHudPacket::decode, FoxHudPacket::handle);
        CHANNEL.registerMessage(id++, UltimateCastPacket.class, UltimateCastPacket::encode,
                UltimateCastPacket::decode, UltimateCastPacket::handle);
        CHANNEL.registerMessage(id++, UltimateSyncPacket.class, UltimateSyncPacket::encode,
                UltimateSyncPacket::decode, UltimateSyncPacket::handle);
        CHANNEL.registerMessage(id++, UltimateBoomPacket.class, UltimateBoomPacket::encode,
                UltimateBoomPacket::decode, UltimateBoomPacket::handle);
        CHANNEL.registerMessage(id++, UltimateWheelRequestPacket.class, UltimateWheelRequestPacket::encode,
                UltimateWheelRequestPacket::decode, UltimateWheelRequestPacket::handle);
        CHANNEL.registerMessage(id++, QuestSubmitPacket.class, QuestSubmitPacket::encode,
                QuestSubmitPacket::decode, QuestSubmitPacket::handle);
        CHANNEL.registerMessage(id++, QuestQueryPacket.class, QuestQueryPacket::encode,
                QuestQueryPacket::decode, QuestQueryPacket::handle);
        CHANNEL.registerMessage(id++, QuestCancelPacket.class, QuestCancelPacket::encode,
                QuestCancelPacket::decode, QuestCancelPacket::handle);
        CHANNEL.registerMessage(id++, QuestSyncPacket.class, QuestSyncPacket::encode,
                QuestSyncPacket::decode, QuestSyncPacket::handle);
        CHANNEL.registerMessage(id++, SkillStatePacket.class, SkillStatePacket::encode,
                SkillStatePacket::decode, SkillStatePacket::handle);
        CHANNEL.registerMessage(id++, SkillEquipPacket.class, SkillEquipPacket::encode,
                SkillEquipPacket::decode, SkillEquipPacket::handle);
        CHANNEL.registerMessage(id++, QuestBeamPacket.class, QuestBeamPacket::encode,
                QuestBeamPacket::decode, QuestBeamPacket::handle);
        CHANNEL.registerMessage(id++, PhoneWaypointPacket.class, PhoneWaypointPacket::encode,
                PhoneWaypointPacket::decode, PhoneWaypointPacket::handle);
        // 0.4.183：地图撤离点（服务端下发可视图标 / 客户端按 F 请求激活）
        CHANNEL.registerMessage(id++, EvacPointsPacket.class, EvacPointsPacket::encode,
                EvacPointsPacket::decode, EvacPointsPacket::handle);
        CHANNEL.registerMessage(id++, EvacActivatePacket.class, EvacActivatePacket::encode,
                EvacActivatePacket::decode, EvacActivatePacket::handle);
        CHANNEL.registerMessage(id++, C4IgnitePacket.class, C4IgnitePacket::encode,
                C4IgnitePacket::decode, C4IgnitePacket::handle);
        CHANNEL.registerMessage(id++, SupplyRefillPacket.class, SupplyRefillPacket::encode,
                SupplyRefillPacket::decode, SupplyRefillPacket::handle);
        CHANNEL.registerMessage(id++, SupplyStreakOpenPacket.class, SupplyStreakOpenPacket::encode,
                SupplyStreakOpenPacket::decode, SupplyStreakOpenPacket::handle);
        CHANNEL.registerMessage(id++, OpenStreakPacket.class, OpenStreakPacket::encode,
                OpenStreakPacket::decode, OpenStreakPacket::handle);
        CHANNEL.registerMessage(id++, EvacHudPacket.class, EvacHudPacket::encode,
                EvacHudPacket::decode, EvacHudPacket::handle);
        CHANNEL.registerMessage(id++, RescueBarPacket.class, RescueBarPacket::encode,
                RescueBarPacket::decode, RescueBarPacket::handle);
        CHANNEL.registerMessage(id++, SquadActionPacket.class, SquadActionPacket::encode,
                SquadActionPacket::decode, SquadActionPacket::handle);
        CHANNEL.registerMessage(id++, SquadSyncPacket.class, SquadSyncPacket::encode,
                SquadSyncPacket::decode, SquadSyncPacket::handle);
        CHANNEL.registerMessage(id++, PingPacket.class, PingPacket::encode,
                PingPacket::decode, PingPacket::handle);
        CHANNEL.registerMessage(id++, PingSyncPacket.class, PingSyncPacket::encode,
                PingSyncPacket::decode, PingSyncPacket::handle);
        CHANNEL.registerMessage(id++, SquadQuestPacket.class, SquadQuestPacket::encode,
                SquadQuestPacket::decode, SquadQuestPacket::handle);
        // 0.4.139：锻造台（服务端 AnvilMenu 结算，客户端只画）
        CHANNEL.registerMessage(id++, AnvilSyncPacket.class, AnvilSyncPacket::encode,
                AnvilSyncPacket::decode, AnvilSyncPacket::handle);
        CHANNEL.registerMessage(id++, AnvilActionPacket.class, AnvilActionPacket::encode,
                AnvilActionPacket::decode, AnvilActionPacket::handle);
        // 0.4.153：取消投票状态（背包面板按钮「取消任务」/「撤销同意」两态）
        CHANNEL.registerMessage(id++, QuestVoteStatePacket.class, QuestVoteStatePacket::encode,
                QuestVoteStatePacket::decode, QuestVoteStatePacket::handle);
        // 0.5.5：辐射圈状态（阶段 / 剩余秒 / 半径 / 自己在不在圈里），每秒一次
        CHANNEL.registerMessage(id++, RadStatePacket.class, RadStatePacket::encode,
                RadStatePacket::decode, RadStatePacket::handle);
        // 0.6.11：区域技能（暴风雪·域 / 雷爆区）的 HUD 状态：圈类型 / 剩余秒 / 冷冻值
        CHANNEL.registerMessage(id++, AreaHudPacket.class, AreaHudPacket::encode,
                AreaHudPacket::decode, AreaHudPacket::handle);
        // 0.6.17：YSM 模型临时共享（上传分块 / 下线通知）
        CHANNEL.registerMessage(id++, YsmUploadPacket.class, YsmUploadPacket::encode,
                YsmUploadPacket::decode, YsmUploadPacket::handle);
        CHANNEL.registerMessage(id++, YsmEvictPacket.class, YsmEvictPacket::encode,
                YsmEvictPacket::decode, YsmEvictPacket::handle);
        // 0.6.18：技能激活闸（长按 2 秒 + 100 级）：开始/取消长按、激活结果
        CHANNEL.registerMessage(id++, SkillLearnPacket.class, SkillLearnPacket::encode,
                SkillLearnPacket::decode, SkillLearnPacket::handle);
        CHANNEL.registerMessage(id++, SkillLearnResultPacket.class, SkillLearnResultPacket::encode,
                SkillLearnResultPacket::decode, SkillLearnResultPacket::handle);
        // 0.6.50：霜狼群数量（背包效果栏「霜狼群 ×N」+ 格子上数量小标）
        CHANNEL.registerMessage(id++, WolfPackPacket.class, WolfPackPacket::encode,
                WolfPackPacket::decode, WolfPackPacket::handle);
        // 0.6.76：Q/E 战术装备槽（装备 / 清空 / 触发）+ 全量状态同步
        CHANNEL.registerMessage(id++, TacticalEquipPacket.class, TacticalEquipPacket::encode,
                TacticalEquipPacket::decode, TacticalEquipPacket::handle);
        CHANNEL.registerMessage(id++, TacticalSyncPacket.class, TacticalSyncPacket::encode,
                TacticalSyncPacket::decode, TacticalSyncPacket::handle);
        // 0.6.76：被空投复活的人过一遍 1.5 秒黑屏
        CHANNEL.registerMessage(id++, ReviveScreenPacket.class, ReviveScreenPacket::encode,
                ReviveScreenPacket::decode, ReviveScreenPacket::handle);
    }

    /** 把 Q/E 槽状态推给客户端（登录、重生、装备、触发之后都发） */
    public static void sendTacticalSlots(ServerPlayer player) {
        if (player == null) {
            return;
        }
        boolean linked = com.ziyete.jiuwei.link.LinkState.isLinked(player)
                || com.ziyete.jiuwei.link.FrostwolfLink.isLinked(player);
        CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
                new TacticalSyncPacket(player, linked));
    }

    /**
     * 补给兵：短按（右键松开且不到 2 秒）→ 要补给。
     * 只由客户端在确认"松手"时发一次，服务端还要验一遍有没有点过补给兵。
     */
    public static class SupplyRefillPacket {
        public SupplyRefillPacket() {}

        public static void encode(SupplyRefillPacket msg, FriendlyByteBuf buf) {}

        public static SupplyRefillPacket decode(FriendlyByteBuf buf) {
            return new SupplyRefillPacket();
        }

        public static void handle(SupplyRefillPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player != null) {
                    com.ziyete.jiuwei.event.JiuweiSupplyTraderEvents.onSupplyReleased(player);
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 补给兵：按满 2 秒 → 请服务端确认身份并回包开连杀装载界面 */
    public static class SupplyStreakOpenPacket {
        public SupplyStreakOpenPacket() {}

        public static void encode(SupplyStreakOpenPacket msg, FriendlyByteBuf buf) {}

        public static SupplyStreakOpenPacket decode(FriendlyByteBuf buf) {
            return new SupplyStreakOpenPacket();
        }

        public static void handle(SupplyStreakOpenPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player != null && com.ziyete.jiuwei.event.JiuweiSupplyTraderEvents.onStreakHold(player)) {
                    CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
                            new OpenStreakPacket());
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 服务端放行 → 客户端开「连杀装载」界面 */
    public static class OpenStreakPacket {
        public OpenStreakPacket() {}

        public static void encode(OpenStreakPacket msg, FriendlyByteBuf buf) {}

        public static OpenStreakPacket decode(FriendlyByteBuf buf) {
            return new OpenStreakPacket();
        }

        public static void handle(OpenStreakPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ClientUiBridge.get().openStreakLoadout();
            });
            context.setPacketHandled(true);
        }
    }

    /** 破坏目标任务：客户端长按 F 满两秒，点名要点哪一格 C4，服务端再验距离与归属 */
    public static class C4IgnitePacket {
        private final net.minecraft.core.BlockPos pos;

        public C4IgnitePacket(net.minecraft.core.BlockPos pos) {
            this.pos = pos == null ? net.minecraft.core.BlockPos.ZERO : pos;
        }

        public static void encode(C4IgnitePacket msg, FriendlyByteBuf buf) {
            buf.writeBlockPos(msg.pos);
        }

        public static C4IgnitePacket decode(FriendlyByteBuf buf) {
            return new C4IgnitePacket(buf.readBlockPos());
        }

        public static void handle(C4IgnitePacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player != null) {
                    com.ziyete.jiuwei.dialogue.SabotageQuest.ignite(player, msg.pos);
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 任务光柱：把"该在哪里立一根信标光柱"告诉客户端，客户端自己画，不依赖实体同步 */
    /** 光柱改用原版信标方块渲染，这条只保留签名给旧调用点用，实际不再发包 */
    public static void sendBeam(ServerPlayer player, net.minecraft.core.BlockPos pos, boolean on) {
        if (player == null) {
            return;
        }
    }

    /** 话机坐标表推给客户端（旅行地图据此打路点） */
    public static void sendPhoneWaypoints(ServerPlayer player, String dimension,
                                          java.util.List<net.minecraft.core.BlockPos> spots) {
        if (player == null) {
            return;
        }
        CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
                new PhoneWaypointPacket(dimension, spots));
    }

    /** 撤离点表推给客户端（服务端已经按"绿色全开 / 黄色只给本人和同队"筛过） */
    public static void sendEvacPoints(ServerPlayer player, String dimension,
                                      java.util.List<com.ziyete.jiuwei.economy.EvacPoints.Point> points) {
        if (player == null) {
            return;
        }
        java.util.List<int[]> list = new java.util.ArrayList<>(points.size());
        for (com.ziyete.jiuwei.economy.EvacPoints.Point p : points) {
            list.add(new int[]{p.type, p.x, p.y, p.z});
        }
        CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
                new EvacPointsPacket(dimension, list));
    }

    /** 客户端在撤离点旁边按了 F */
    public static void sendEvacActivate(int type, int x, int z) {
        CHANNEL.sendToServer(new EvacActivatePacket(type, x, z));
    }

    public static class QuestBeamPacket {
        private final net.minecraft.core.BlockPos pos;
        private final boolean on;

        public QuestBeamPacket(net.minecraft.core.BlockPos pos, boolean on) {
            this.pos = pos == null ? net.minecraft.core.BlockPos.ZERO : pos;
            this.on = on;
        }

        public static void encode(QuestBeamPacket msg, FriendlyByteBuf buf) {
            buf.writeBlockPos(msg.pos);
            buf.writeBoolean(msg.on);
        }

        public static QuestBeamPacket decode(FriendlyByteBuf buf) {
            return new QuestBeamPacket(buf.readBlockPos(), buf.readBoolean());
        }

        public static void handle(QuestBeamPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                if (net.minecraftforge.fml.loading.FMLEnvironment.dist.isClient()) {
                    com.ziyete.jiuwei.client.ClientBeaconState.set(msg.on, msg.pos);
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 技能栏状态（冷却 / 储存 / 大招能量 / 两个小技能装了什么 / 已激活的技能）同步给客户端 HUD */
    public static void sendSkillState(ServerPlayer player, int variant,
                                      int[] cd, int[] ch, int[] en, int[] eq) {
        if (player == null) {
            return;
        }
        try {
            CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
                    new SkillStatePacket(variant, cd.clone(), ch.clone(), en.clone(), eq.clone(),
                            com.ziyete.jiuwei.skill.SkillLearn.activatedIds(player)));
        } catch (Throwable ignored) {
        }
    }

    /** 0.6.18：长按激活的结果（0 = 成功 / 1 = 经验不足 / 2 = 已经激活过） */
    public static void sendSkillLearnResult(ServerPlayer player, int skill, int code) {
        if (player == null) {
            return;
        }
        try {
            CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
                    new SkillLearnResultPacket(skill, code));
        } catch (Throwable ignored) {
        }
    }

    /** 0.6.50：霜狼群数量同步（背包效果栏「霜狼群 ×N」，0 = 没狼群，那条不显示） */
    public static void sendWolfPack(ServerPlayer player, int count) {
        if (player == null) {
            return;
        }
        try {
            CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
                    new WolfPackPacket(count));
        } catch (Throwable ignored) {
        }
    }

    /** 面板里换小技能：slot 0 = Q，slot 1 = E */
    public static class SkillEquipPacket {
        private final int slot;
        private final int skill;

        public SkillEquipPacket(int slot, int skill) {
            this.slot = slot;
            this.skill = skill;
        }

        public static void encode(SkillEquipPacket msg, FriendlyByteBuf buf) {
            buf.writeByte(msg.slot);
            buf.writeByte(msg.skill);
        }

        public static SkillEquipPacket decode(FriendlyByteBuf buf) {
            return new SkillEquipPacket(buf.readByte(), buf.readByte());
        }

        public static void handle(SkillEquipPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player != null) {
                    com.ziyete.jiuwei.skill.SkillKit.setSlot(player, msg.slot, msg.skill);
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 把"当前任务"推给某个玩家（背包面板读这个） */
    public static void sendQuestSync(ServerPlayer player, boolean active, int phase, int kills, int target,
                                     net.minecraft.core.BlockPos clothes, boolean canCancel, String owner) {
        sendQuestSync(player, active, phase, kills, target, clothes, canCancel, owner, "", "", "", "");
    }

    /** 把"当前任务"推给某个玩家（带标题和三行说明，电话接的据点 / 猎杀用） */
    public static void sendQuestSync(ServerPlayer player, boolean active, int phase, int kills, int target,
                                     net.minecraft.core.BlockPos clothes, boolean canCancel, String owner,
                                     String title, String line1, String line2, String line3) {
        if (player == null) {
            return;
        }
        CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
                new QuestSyncPacket(active, phase, kills, target, clothes, canCancel, owner,
                        title, line1, line2, line3));
        // 队友也看得见：接了什么任务、做到哪一步（不含行囊那类没有标题的空同步）
        if (active && title != null && !title.isEmpty()) {
            broadcastSquadQuest(player, title, line1, kills, target);
            // 队友的背包 / 行囊面板同样要有这张卡（不然队友点不到「取消任务」）
            com.ziyete.jiuwei.dialogue.QuestTeam.syncCardToMates(player, true, kills, target,
                    title, line1, line2, line3);
        } else if (!active) {
            // 任务结束 / 取消：别让队友的卡和 HUD 一直挂着
            com.ziyete.jiuwei.dialogue.QuestTeam.clearCards(player);
        }
    }

    /** 电话任务：推一张带文字的任务卡到背包面板 */
    public static void sendPhoneQuestCard(ServerPlayer player, String title, String line1, String line2,
                                          String line3, boolean canCancel) {
        if (player == null) {
            return;
        }
        String owner = player.getGameProfile() == null ? "" : player.getGameProfile().getName();
        sendQuestSync(player, true, 0, 0, 1, net.minecraft.core.BlockPos.ZERO, canCancel, owner,
                title, line1, line2, line3);
    }

    /** 终极轮盘：充能 / 读秒状态同步（HUD 和轮盘都读这个） */
    public static void sendUltimate(ServerPlayer player, int kills, int kind, int ticks) {
        if (player == null) {
            return;
        }
        CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
                new UltimateSyncPacket(kills, kind, ticks));
    }

    /** 终极技能落地：客户端据此闪屏 + 抖镜头 */
    public static void sendUltimateBoom(ServerPlayer player, int kind) {
        if (player == null) {
            return;
        }
        CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
                new UltimateBoomPacket(kind));
    }

    public static void sendWallet(ServerPlayer player, int coins) {
        CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
                new WalletSyncPacket(coins));
    }

    /** 撤离倒计时 HUD：服务端每秒推一次（active=false 表示收尾） */
    public static void sendEvacHud(ServerPlayer player, int seconds, boolean active, boolean inside,
                                   double x, double y, double z) {
        CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
                new EvacHudPacket(seconds, active, inside, x, y, z));
    }

    /** 铭刻位掩码同步：客户端拿不到玩家 NBT，挖掘/快手这类"客户端也要算"的加成必须靠它 */
    public static void sendMarks(ServerPlayer player, int mask, int[] levels) {
        CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
                new MarkSyncPacket(mask, levels));
    }

    public static void sendDowned(ServerPlayer player, boolean downed, int seconds, boolean hasKit,
                                  int selfTicks, int freeRescue, int kitCount) {
        CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
                new DownedSyncPacket(downed, seconds, hasKit, selfTicks, freeRescue, kitCount));
    }

    // ===== 对话 AI 设置：面板里的可视化配置 =====

    public static void sendAiSync(ServerPlayer player) {
        CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
                new AiSyncPacket(com.ziyete.jiuwei.dialogue.AiConfig.getApiKey() != null
                        && !com.ziyete.jiuwei.dialogue.AiConfig.getApiKey().isBlank(),
                        com.ziyete.jiuwei.dialogue.AiConfig.isEnabled(),
                        com.ziyete.jiuwei.dialogue.AiConfig.getBaseUrl(),
                        com.ziyete.jiuwei.dialogue.AiConfig.getModel(),
                        com.ziyete.jiuwei.dialogue.AiConfig.getPersona(),
                        com.ziyete.jiuwei.dialogue.AiConfig.getKeyMask(),
                        com.ziyete.jiuwei.dialogue.AiConfig.getTimeoutSeconds()));
    }

    /** 打开 AI 页签时请求一次当前配置 */
    public static class AiRequestPacket {
        public AiRequestPacket() {}

        public static void encode(AiRequestPacket msg, FriendlyByteBuf buf) {}

        public static AiRequestPacket decode(FriendlyByteBuf buf) {
            return new AiRequestPacket();
        }

        public static void handle(AiRequestPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player != null) {
                    sendAiSync(player);
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 面板保存：key 留空表示不改原来的密钥 */
    public static class AiSavePacket {
        private final boolean enabled;
        private final String baseUrl;
        private final String apiKey;
        private final String model;
        private final String persona;

        public AiSavePacket(boolean enabled, String baseUrl, String apiKey, String model, String persona) {
            this.enabled = enabled;
            this.baseUrl = baseUrl == null ? "" : baseUrl;
            this.apiKey = apiKey == null ? "" : apiKey;
            this.model = model == null ? "" : model;
            this.persona = persona == null ? "" : persona;
        }

        public static void encode(AiSavePacket msg, FriendlyByteBuf buf) {
            buf.writeBoolean(msg.enabled);
            buf.writeUtf(msg.baseUrl, 256);
            buf.writeUtf(msg.apiKey, 256);
            buf.writeUtf(msg.model, 128);
            buf.writeUtf(msg.persona, 512);
        }

        public static AiSavePacket decode(FriendlyByteBuf buf) {
            return new AiSavePacket(buf.readBoolean(), buf.readUtf(256), buf.readUtf(256),
                    buf.readUtf(128), buf.readUtf(512));
        }

        public static void handle(AiSavePacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player == null) {
                    return;
                }
                com.ziyete.jiuwei.dialogue.AiConfig.applyAll(msg.enabled, msg.baseUrl, msg.apiKey,
                        msg.model, msg.persona);
                com.mojang.logging.LogUtils.getLogger().info("[AI面板] 保存：enabled={} base={} model={} keySet={} personaLen={}",
                        msg.enabled, com.ziyete.jiuwei.dialogue.AiConfig.getBaseUrl(),
                        com.ziyete.jiuwei.dialogue.AiConfig.getModel(),
                        !com.ziyete.jiuwei.dialogue.AiConfig.getApiKey().isBlank(),
                        com.ziyete.jiuwei.dialogue.AiConfig.getPersona().length());
                sendAiSync(player);
                player.displayClientMessage(net.minecraft.network.chat.Component
                        .literal("对话 AI 设置已保存" + (msg.enabled ? " · 已开启" : " · 未开启"))
                        .withStyle(net.minecraft.ChatFormatting.AQUA), true);
            });
            context.setPacketHandled(true);
        }
    }

    /** 面板"测试接口"：请求一句，成败都回聊天框 */
    public static class AiTestPacket {
        public AiTestPacket() {}

        public static void encode(AiTestPacket msg, FriendlyByteBuf buf) {}

        public static AiTestPacket decode(FriendlyByteBuf buf) {
            return new AiTestPacket();
        }

        public static void handle(AiTestPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player == null) {
                    return;
                }
                player.displayClientMessage(net.minecraft.network.chat.Component
                        .literal("正在请求接口…").withStyle(net.minecraft.ChatFormatting.GRAY), true);
                com.ziyete.jiuwei.dialogue.AiDialogue.ask(
                        "玩家刚在面板里点了测试接口，确认能不能用",
                        "收到，链路正常。",
                        line -> {
                            if (player.server != null) {
                                player.server.execute(() -> player.displayClientMessage(
                                        net.minecraft.network.chat.Component
                                                .literal("接口正常 · " + line)
                                                .withStyle(net.minecraft.ChatFormatting.LIGHT_PURPLE), false));
                            }
                        },
                        error -> {
                            if (player.server != null) {
                                player.server.execute(() -> player.displayClientMessage(
                                        net.minecraft.network.chat.Component
                                                .literal("接口不通 · " + error)
                                                .withStyle(net.minecraft.ChatFormatting.RED), false));
                            }
                        });
            });
            context.setPacketHandled(true);
        }
    }

    /** 服务端 -> 客户端：当前 AI 设置（密钥只给掩码） */
    public static class AiSyncPacket {
        private final boolean keySet;
        private final boolean enabled;
        private final String baseUrl;
        private final String model;
        private final String persona;
        private final String keyMask;
        private final int timeout;

        public AiSyncPacket(boolean keySet, boolean enabled, String baseUrl, String model,
                            String persona, String keyMask, int timeout) {
            this.keySet = keySet;
            this.enabled = enabled;
            this.baseUrl = baseUrl == null ? "" : baseUrl;
            this.model = model == null ? "" : model;
            this.persona = persona == null ? "" : persona;
            this.keyMask = keyMask == null ? "" : keyMask;
            this.timeout = timeout;
        }

        public static void encode(AiSyncPacket msg, FriendlyByteBuf buf) {
            buf.writeBoolean(msg.keySet);
            buf.writeBoolean(msg.enabled);
            buf.writeUtf(msg.baseUrl, 256);
            buf.writeUtf(msg.model, 128);
            buf.writeUtf(msg.persona, 512);
            buf.writeUtf(msg.keyMask, 64);
            buf.writeVarInt(msg.timeout);
        }

        public static AiSyncPacket decode(FriendlyByteBuf buf) {
            return new AiSyncPacket(buf.readBoolean(), buf.readBoolean(), buf.readUtf(256),
                    buf.readUtf(128), buf.readUtf(512), buf.readUtf(64), buf.readVarInt());
        }

        public static void handle(AiSyncPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                if (net.minecraftforge.fml.loading.FMLEnvironment.dist.isClient()) {
                    com.ziyete.jiuwei.client.JiuweiAiState.apply(msg.keySet, msg.enabled, msg.baseUrl,
                            msg.model, msg.persona, msg.keyMask, msg.timeout);
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 把某玩家的九尾形态广播给所有客户端：别人也能看见他变成九尾 */
    public static void sendForm(ServerPlayer player) {
        boolean wolf = com.ziyete.jiuwei.link.FrostwolfLink.isLinked(player);
        boolean linked = wolf || com.ziyete.jiuwei.link.LinkState.isLinked(player);
        com.ziyete.jiuwei.entity.JiuweiFoxEntity fox =
                com.ziyete.jiuwei.link.LinkState.findFox(player);
        int variant = fox == null ? 0 : fox.getVariant();
        CHANNEL.send(net.minecraftforge.network.PacketDistributor.ALL.noArg(),
                new FormPacket(player.getUUID(), linked, (byte) variant, (byte) (wolf ? 1 : 0)));
    }

    /** 只发给一个正在开始跟踪某玩家的客户端 */
    public static void sendFormTo(ServerPlayer about, ServerPlayer receiver) {
        boolean wolf = com.ziyete.jiuwei.link.FrostwolfLink.isLinked(about);
        boolean linked = wolf || com.ziyete.jiuwei.link.LinkState.isLinked(about);
        com.ziyete.jiuwei.entity.JiuweiFoxEntity fox =
                com.ziyete.jiuwei.link.LinkState.findFox(about);
        int variant = fox == null ? 0 : fox.getVariant();
        CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> receiver),
                new FormPacket(about.getUUID(), linked, (byte) variant, (byte) (wolf ? 1 : 0)));
    }

    /** 形态同步：谁的九尾形态、是否已链接、哪个肤色、链接的是哪只伙伴（0 九尾 / 1 霜风狼） */
    public static class FormPacket {
        private final java.util.UUID who;
        private final boolean linked;
        private final byte variant;
        private final byte kind;

        public FormPacket(java.util.UUID who, boolean linked, byte variant) {
            this(who, linked, variant, (byte) 0);
        }

        public FormPacket(java.util.UUID who, boolean linked, byte variant, byte kind) {
            this.who = who;
            this.linked = linked;
            this.variant = variant;
            this.kind = kind;
        }

        public static void encode(FormPacket msg, FriendlyByteBuf buf) {
            buf.writeUUID(msg.who);
            buf.writeBoolean(msg.linked);
            buf.writeByte(msg.variant);
            buf.writeByte(msg.kind);
        }

        public static FormPacket decode(FriendlyByteBuf buf) {
            return new FormPacket(buf.readUUID(), buf.readBoolean(), buf.readByte(), buf.readByte());
        }

        public static void handle(FormPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                if (net.minecraftforge.fml.loading.FMLEnvironment.dist.isClient()) {
                    com.ziyete.jiuwei.client.JiuweiFormState.set(msg.who, msg.linked, msg.variant, msg.kind);
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 面板：切换服装档位（0 无 / 1 / 2），服务端真正去调 YSM 的 /ysm model set */
    public static class DressPacket {
        private final byte index;

        public DressPacket(int index) {
            this.index = (byte) index;
        }

        private DressPacket(byte index) {
            this.index = index;
        }

        public static void encode(DressPacket msg, FriendlyByteBuf buf) {
            buf.writeByte(msg.index);
        }

        public static DressPacket decode(FriendlyByteBuf buf) {
            return new DressPacket(buf.readByte());
        }

        public static void handle(DressPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player != null) {
                    com.ziyete.jiuwei.link.Dress.set(player, msg.index);
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** X 键：滑铲（短促前冲） */
    public static class SlidePacket {
        public SlidePacket() {}

        public static void encode(SlidePacket msg, FriendlyByteBuf buf) {}

        public static SlidePacket decode(FriendlyByteBuf buf) {
            return new SlidePacket();
        }

        public static void handle(SlidePacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player != null) {
                    com.ziyete.jiuwei.link.Movement.slide(player);
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 空格：降落伞（双击开伞 / 单击收伞） */
    public static class ParachutePacket {
        public ParachutePacket() {}

        public static void encode(ParachutePacket msg, FriendlyByteBuf buf) {}

        public static ParachutePacket decode(FriendlyByteBuf buf) {
            return new ParachutePacket();
        }

        public static void handle(ParachutePacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player != null) {
                    com.ziyete.jiuwei.link.Parachute.press(player);
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 服务端 -> 客户端：伞开着没有（客户端据此把自己的下落速度钉成缓降） */
    public static class ParachuteStatePacket {
        private final boolean open;

        public ParachuteStatePacket(boolean open) {
            this.open = open;
        }

        public static void encode(ParachuteStatePacket msg, FriendlyByteBuf buf) {
            buf.writeBoolean(msg.open);
        }

        public static ParachuteStatePacket decode(FriendlyByteBuf buf) {
            return new ParachuteStatePacket(buf.readBoolean());
        }

        public static void handle(ParachuteStatePacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> com.ziyete.jiuwei.client.JiuweiClientState.setParachute(msg.open));
            context.setPacketHandled(true);
        }
    }

    /** 瞄准九尾单击 F：补满弹匣（tacz 枪械，含强化扩容）+ 护甲板 */
    public static class RefillPacket {
        public RefillPacket() {}

        public static void encode(RefillPacket msg, FriendlyByteBuf buf) {}

        public static RefillPacket decode(FriendlyByteBuf buf) {
            return new RefillPacket();
        }

        public static void handle(RefillPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player == null) {
                    return;
                }
                com.ziyete.jiuwei.link.LinkState.refillFromFox(player);
            });
            context.setPacketHandled(true);
        }
    }

    /** 面板：换上场伙伴（0 九尾 / 1 霜风狼），同一时刻只上一只 */
    public static class CompanionSwitchPacket {
        private final byte which;

        public CompanionSwitchPacket(int which) {
            this.which = (byte) which;
        }

        private CompanionSwitchPacket(byte which) {
            this.which = which;
        }

        public static void encode(CompanionSwitchPacket msg, FriendlyByteBuf buf) {
            buf.writeByte(msg.which);
        }

        public static CompanionSwitchPacket decode(FriendlyByteBuf buf) {
            return new CompanionSwitchPacket(buf.readByte());
        }

        public static void handle(CompanionSwitchPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player != null) {
                    if (msg.which == com.ziyete.jiuwei.link.Companions.WOLF) {
                        com.ziyete.jiuwei.link.Companions.switchToWolf(player);
                    } else {
                        com.ziyete.jiuwei.link.Companions.switchToFox(player);
                    }
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 面板：切换形态（0 冰九尾 / 1 紫夜） */
    public static class SwitchVariantPacket {
        private final byte variant;

        public SwitchVariantPacket(int variant) {
            this.variant = (byte) variant;
        }

        private SwitchVariantPacket(byte variant) {
            this.variant = variant;
        }

        public static void encode(SwitchVariantPacket msg, FriendlyByteBuf buf) {
            buf.writeByte(msg.variant);
        }

        public static SwitchVariantPacket decode(FriendlyByteBuf buf) {
            return new SwitchVariantPacket(buf.readByte());
        }

        public static void handle(SwitchVariantPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player != null) {
                    LinkState.switchVariant(player, msg.variant);
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 面板：设置冰弹属性（不再用按键切） */
    public static class SetElementPacket {
        private final byte element;

        public SetElementPacket(int element) {
            this.element = (byte) element;
        }

        private SetElementPacket(byte element) {
            this.element = element;
        }

        public static void encode(SetElementPacket msg, FriendlyByteBuf buf) {
            buf.writeByte(msg.element);
        }

        public static SetElementPacket decode(FriendlyByteBuf buf) {
            return new SetElementPacket(buf.readByte());
        }

        public static void handle(SetElementPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player != null) {
                    LinkState.setElement(player, msg.element);
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 行囊取放：index 格，store=true 表示把手上的物品存进去 */
    public static class BagActionPacket {
        private final byte index;
        private final boolean store;
        private final byte amount;

        public BagActionPacket(int index, boolean store, int amount) {
            this.index = (byte) index;
            this.store = store;
            this.amount = (byte) amount;
        }

        public static void encode(BagActionPacket msg, FriendlyByteBuf buf) {
            buf.writeByte(msg.index);
            buf.writeBoolean(msg.store);
            buf.writeByte(msg.amount);
        }

        public static BagActionPacket decode(FriendlyByteBuf buf) {
            return new BagActionPacket(buf.readByte(), buf.readBoolean(), buf.readByte());
        }

        public static void handle(BagActionPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player != null) {
                    if (msg.index >= 0 && msg.index < 127) {
                        com.ziyete.jiuwei.link.BagStore.action(player, msg.index, msg.store, msg.amount & 0xFF);
                    }
                    sendBag(player);
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 箱子式存取：点面板里的背包格（0~35），把这一格搬进行囊 */
    public static class BagInvStorePacket {
        private final byte viewSlot;
        private final byte amount;

        public BagInvStorePacket(int viewSlot, int amount) {
            this.viewSlot = (byte) viewSlot;
            this.amount = (byte) amount;
        }

        public static void encode(BagInvStorePacket msg, FriendlyByteBuf buf) {
            buf.writeByte(msg.viewSlot);
            buf.writeByte(msg.amount);
        }

        public static BagInvStorePacket decode(FriendlyByteBuf buf) {
            return new BagInvStorePacket(buf.readByte(), buf.readByte());
        }

        public static void handle(BagInvStorePacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player != null) {
                    com.ziyete.jiuwei.link.BagStore.quickStore(player, msg.viewSlot & 0xFF, msg.amount & 0xFF);
                    sendBag(player);
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 把整个行囊推给客户端（打开面板 / 取放之后都发一次） */
    public static void sendBag(ServerPlayer player) {
        com.ziyete.jiuwei.link.BagStore.sync(player);
    }

    /** 让客户端弹"只有商店"的面板（特殊流浪商人用） */
    public static void openShop(ServerPlayer player) {
        CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
                new OpenShopPacket(com.ziyete.jiuwei.link.EggRestock.canRestock(player)));
    }

    /** 开局出生方式：问一次 */
    public static void sendSpawnChoice(ServerPlayer player) {
        CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
                new SpawnChoiceOpenPacket());
    }

    public static class SpawnChoiceOpenPacket {
        public SpawnChoiceOpenPacket() {}

        public static void encode(SpawnChoiceOpenPacket msg, FriendlyByteBuf buf) {}

        public static SpawnChoiceOpenPacket decode(FriendlyByteBuf buf) {
            return new SpawnChoiceOpenPacket();
        }

        public static void handle(SpawnChoiceOpenPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ClientUiBridge.get().openSpawnChoice();
            });
            context.setPacketHandled(true);
        }
    }

    public static class SpawnChoiceReplyPacket {
        public final int choice;

        public SpawnChoiceReplyPacket(int choice) {
            this.choice = choice;
        }

        public static void encode(SpawnChoiceReplyPacket msg, FriendlyByteBuf buf) {
            buf.writeVarInt(msg.choice);
        }

        public static SpawnChoiceReplyPacket decode(FriendlyByteBuf buf) {
            return new SpawnChoiceReplyPacket(buf.readVarInt());
        }

        public static void handle(SpawnChoiceReplyPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player == null) {
                    return;
                }
                com.ziyete.jiuwei.link.SpawnChoice.apply(player, msg.choice, false);
            });
            context.setPacketHandled(true);
        }
    }

    /**
     * 让客户端弹"只有锻造台"的面板（右键铁砧时替代原版修复/命名界面）。
     * 0.4.139：服务端同时建一个 AnvilMenu 引擎（不挂容器），锻造页的格子由 AnvilSyncPacket 刷。
     */
    public static void openForge(ServerPlayer player, net.minecraft.core.BlockPos anvilPos) {
        try {
            com.ziyete.jiuwei.menu.AnvilForgeService.open(player, anvilPos);
        } catch (Throwable t) {
            com.mojang.logging.LogUtils.getLogger().warn("九尾锻造台引擎创建失败：{}", t.toString());
        }
        CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
                new OpenForgePacket(anvilPos));
    }

    /** 客户端点锻造页的格子 / 改名：统一走 AnvilActionPacket（服务端 AnvilMenu 结算） */
    public static void sendAnvilAction(byte act, int a, int b, String name) {
        CHANNEL.sendToServer(new AnvilActionPacket(act, a, b, name == null ? "" : name));
    }

    public static class OpenForgePacket {
        private final net.minecraft.core.BlockPos anvilPos;

        public OpenForgePacket(net.minecraft.core.BlockPos anvilPos) {
            this.anvilPos = anvilPos;
        }

        public static void encode(OpenForgePacket msg, FriendlyByteBuf buf) {
            buf.writeBlockPos(msg.anvilPos);
        }

        public static OpenForgePacket decode(FriendlyByteBuf buf) {
            return new OpenForgePacket(buf.readBlockPos());
        }

        public static void handle(OpenForgePacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ClientUiBridge.get().openForge(msg.anvilPos);
            });
            context.setPacketHandled(true);
        }
    }

    /** 服务端 -> 客户端：锻造台三格 + 经验代价 + 名字（0.4.139 无容器方案） */
    public static class AnvilSyncPacket {
        private final net.minecraft.world.item.ItemStack slot0;
        private final net.minecraft.world.item.ItemStack slot1;
        private final net.minecraft.world.item.ItemStack slot2;
        private final int cost;
        private final String name;
        private final boolean active;

        public AnvilSyncPacket(net.minecraft.world.item.ItemStack slot0, net.minecraft.world.item.ItemStack slot1,
                               net.minecraft.world.item.ItemStack slot2, int cost, String name, boolean active) {
            this.slot0 = slot0;
            this.slot1 = slot1;
            this.slot2 = slot2;
            this.cost = cost;
            this.name = name;
            this.active = active;
        }

        public static void encode(AnvilSyncPacket msg, FriendlyByteBuf buf) {
            buf.writeItem(msg.slot0);
            buf.writeItem(msg.slot1);
            buf.writeItem(msg.slot2);
            buf.writeVarInt(msg.cost);
            buf.writeUtf(msg.name == null ? "" : msg.name, 100);
            buf.writeBoolean(msg.active);
        }

        public static AnvilSyncPacket decode(FriendlyByteBuf buf) {
            return new AnvilSyncPacket(buf.readItem(), buf.readItem(), buf.readItem(),
                    buf.readVarInt(), buf.readUtf(100), buf.readBoolean());
        }

        public static void handle(AnvilSyncPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                if (net.minecraftforge.fml.loading.FMLEnvironment.dist.isClient()) {
                    com.ziyete.jiuwei.client.JiuweiAnvilState.apply(
                            msg.slot0, msg.slot1, msg.slot2, msg.cost, msg.name, msg.active);
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 客户端 -> 服务端：锻造页的点击（放物品 / 取回 / 取结果 / 改名 / 关面板） */
    public static class AnvilActionPacket {
        private final byte act;
        private final int a;
        private final int b;
        private final String name;

        public AnvilActionPacket(byte act, int a, int b, String name) {
            this.act = act;
            this.a = a;
            this.b = b;
            this.name = name == null ? "" : name;
        }

        public static void encode(AnvilActionPacket msg, FriendlyByteBuf buf) {
            buf.writeByte(msg.act);
            buf.writeVarInt(msg.a);
            buf.writeVarInt(msg.b);
            buf.writeUtf(msg.name, 100);
        }

        public static AnvilActionPacket decode(FriendlyByteBuf buf) {
            return new AnvilActionPacket(buf.readByte(), buf.readVarInt(), buf.readVarInt(), buf.readUtf(100));
        }

        public static void handle(AnvilActionPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player == null) {
                    return;
                }
                com.ziyete.jiuwei.menu.AnvilForgeService.handleAction(player, msg.act, msg.a, msg.b, msg.name);
            });
            context.setPacketHandled(true);
        }
    }

    /** 面板里点"修复与命名"：让服务端开原版铁砧界面（修复耐久 / 改名 / 合并附魔照旧可用） */
    public static class OpenAnvilPacket {
        private final net.minecraft.core.BlockPos anvilPos;

        public OpenAnvilPacket(net.minecraft.core.BlockPos anvilPos) {
            this.anvilPos = anvilPos;
        }

        public static void encode(OpenAnvilPacket msg, FriendlyByteBuf buf) {
            buf.writeBlockPos(msg.anvilPos);
        }

        public static OpenAnvilPacket decode(FriendlyByteBuf buf) {
            return new OpenAnvilPacket(buf.readBlockPos());
        }

        public static void handle(OpenAnvilPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player == null) {
                    return;
                }
                net.minecraft.server.level.ServerLevel level = player.serverLevel();
                net.minecraft.core.BlockPos pos = msg.anvilPos;
                net.minecraft.world.level.block.state.BlockState st = level.getBlockState(pos);
                net.minecraft.world.inventory.ContainerLevelAccess access =
                        net.minecraft.world.inventory.ContainerLevelAccess.create(level, pos);
                if (st.getBlock() instanceof com.ziyete.jiuwei.block.JiuweiAnvilBlock) {
                    // 0.4.139：九尾铁砧 → 面板 + 服务端 AnvilMenu 引擎（不挂容器）
                    openForge(player, pos);
                    return;
                }
                if (st.getBlock() instanceof net.minecraft.world.level.block.AnvilBlock) {
                    // 原版铁砧保持原版的界面
                    player.openMenu(new net.minecraft.world.SimpleMenuProvider(
                            (id, inv, p) -> new net.minecraft.world.inventory.AnvilMenu(id, inv, access),
                            net.minecraft.network.chat.Component.translatable("container.repair")));
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 服务端 -> 客户端：把蛋的对话推给界面（lines 为空 + stage = -1 表示结束、关界面） */
    public static void sendEggTalk(ServerPlayer player, java.util.List<String> lines, int stage) {
        CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
                new EggTalkPacket(lines, stage));
    }

    public static class EggTalkPacket {
        private final java.util.List<String> lines;
        private final int stage;

        public EggTalkPacket(java.util.List<String> lines, int stage) {
            this.lines = lines;
            this.stage = stage;
        }

        public static void encode(EggTalkPacket msg, FriendlyByteBuf buf) {
            buf.writeVarInt(msg.lines.size());
            for (String line : msg.lines) {
                buf.writeUtf(line, 512);
            }
            buf.writeVarInt(msg.stage);
        }

        public static EggTalkPacket decode(FriendlyByteBuf buf) {
            int n = buf.readVarInt();
            java.util.List<String> lines = new java.util.ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                lines.add(buf.readUtf(512));
            }
            return new EggTalkPacket(lines, buf.readVarInt());
        }

        public static void handle(EggTalkPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ClientUiBridge.get().openEggTalk(msg.lines, msg.stage);
            });
            context.setPacketHandled(true);
        }
    }

    /** 客户端 -> 服务端：玩家在输入框里打的字（能 / 不能 / 确认 / 不确认） */
    public static class EggTalkReplyPacket {
        private final String text;

        public EggTalkReplyPacket(String text) {
            this.text = text;
        }

        public static void encode(EggTalkReplyPacket msg, FriendlyByteBuf buf) {
            buf.writeUtf(msg.text, 256);
        }

        public static EggTalkReplyPacket decode(FriendlyByteBuf buf) {
            return new EggTalkReplyPacket(buf.readUtf(256));
        }

        public static void handle(EggTalkReplyPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player != null) {
                    com.ziyete.jiuwei.link.EggEvent.onReply(player, msg.text);
                }
            });
            context.setPacketHandled(true);
        }
    }

    public static class OpenShopPacket {
        /** 这一趟能不能买补办蛋（没九尾、背包没蛋、地上也没蛋） */
        public final boolean eggRestock;

        public OpenShopPacket() {
            this(false);
        }

        public OpenShopPacket(boolean eggRestock) {
            this.eggRestock = eggRestock;
        }

        public static void encode(OpenShopPacket msg, FriendlyByteBuf buf) {
            buf.writeBoolean(msg.eggRestock);
        }

        public static OpenShopPacket decode(FriendlyByteBuf buf) {
            return new OpenShopPacket(buf.readBoolean());
        }

        public static void handle(OpenShopPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ClientUiBridge.get().openShop(msg.eggRestock);
            });
            context.setPacketHandled(true);
        }
    }

    /** 锻造台升级：0 = 材料锻造、1 = 经验强化、2 = 金币强化 */
    public static class ForgeUpgradePacket {
        private final int mode;

        public ForgeUpgradePacket() {
            this(0);
        }

        public ForgeUpgradePacket(int mode) {
            this.mode = mode;
        }

        public static void encode(ForgeUpgradePacket msg, FriendlyByteBuf buf) {
            buf.writeByte(msg.mode);
        }

        public static ForgeUpgradePacket decode(FriendlyByteBuf buf) {
            return new ForgeUpgradePacket(buf.readByte());
        }

        public static void handle(ForgeUpgradePacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player == null) {
                    return;
                }
                switch (msg.mode) {
                    case 1 -> com.ziyete.jiuwei.item.WeaponUpgrade.tryUpgrade(player);
                    case 2 -> com.ziyete.jiuwei.item.WeaponUpgrade.tryUpgradeWithMoney(player);
                    default -> com.ziyete.jiuwei.item.WeaponUpgrade.tryForge(player);
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 行囊升级：材料 / 经济由服务端算，客户端只发"我要升" */
    public static class BagUpgradePacket {
        public BagUpgradePacket() {}

        public static void encode(BagUpgradePacket msg, FriendlyByteBuf buf) {
        }

        public static BagUpgradePacket decode(FriendlyByteBuf buf) {
            return new BagUpgradePacket();
        }

        public static void handle(BagUpgradePacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player != null) {
                    com.ziyete.jiuwei.link.BagStore.upgrade(player);
                    sendBag(player);
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 护身黄格：secure=true 把背包某格整叠放进去，false 取回 */
    public static class BagSecurePacket {
        private final byte secureIndex;
        private final byte viewSlot;
        private final boolean store;

        public BagSecurePacket(int secureIndex, int viewSlot, boolean store) {
            this.secureIndex = (byte) secureIndex;
            this.viewSlot = (byte) viewSlot;
            this.store = store;
        }

        public static void encode(BagSecurePacket msg, FriendlyByteBuf buf) {
            buf.writeByte(msg.secureIndex);
            buf.writeByte(msg.viewSlot);
            buf.writeBoolean(msg.store);
        }

        public static BagSecurePacket decode(FriendlyByteBuf buf) {
            return new BagSecurePacket(buf.readByte(), buf.readByte(), buf.readBoolean());
        }

        public static void handle(BagSecurePacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player != null) {
                    if (msg.store) {
                        com.ziyete.jiuwei.link.BagStore.secureStore(player,
                                msg.secureIndex & 0xFF, msg.viewSlot & 0xFF);
                    } else {
                        com.ziyete.jiuwei.link.BagStore.secureWithdraw(player, msg.secureIndex & 0xFF);
                    }
                    sendBag(player);
                }
            });
            context.setPacketHandled(true);
        }
    }

    public static class BagSyncPacket {
        private final java.util.List<net.minecraft.world.item.ItemStack> stacks;
        private final java.util.List<net.minecraft.world.item.ItemStack> inv;
        private final byte level;
        private final java.util.List<net.minecraft.world.item.ItemStack> secure;

        public BagSyncPacket(java.util.List<net.minecraft.world.item.ItemStack> stacks,
                             java.util.List<net.minecraft.world.item.ItemStack> inv,
                             int level, java.util.List<net.minecraft.world.item.ItemStack> secure) {
            this.stacks = stacks;
            this.inv = inv;
            this.level = (byte) level;
            this.secure = secure;
        }

        public static void encode(BagSyncPacket msg, FriendlyByteBuf buf) {
            buf.writeByte(msg.stacks.size());
            for (net.minecraft.world.item.ItemStack stack : msg.stacks) {
                buf.writeItem(stack);
            }
            buf.writeByte(msg.inv.size());
            for (net.minecraft.world.item.ItemStack stack : msg.inv) {
                buf.writeItem(stack);
            }
            buf.writeByte(msg.level);
            buf.writeByte(msg.secure.size());
            for (net.minecraft.world.item.ItemStack stack : msg.secure) {
                buf.writeItem(stack);
            }
        }

        public static BagSyncPacket decode(FriendlyByteBuf buf) {
            int n = buf.readByte() & 0xFF;
            java.util.List<net.minecraft.world.item.ItemStack> list = new java.util.ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                list.add(buf.readItem());
            }
            int m = buf.readByte() & 0xFF;
            java.util.List<net.minecraft.world.item.ItemStack> invList = new java.util.ArrayList<>(m);
            for (int i = 0; i < m; i++) {
                invList.add(buf.readItem());
            }
            int level = buf.readByte() & 0xFF;
            int s = buf.readByte() & 0xFF;
            java.util.List<net.minecraft.world.item.ItemStack> secure = new java.util.ArrayList<>(s);
            for (int i = 0; i < s; i++) {
                secure.add(buf.readItem());
            }
            return new BagSyncPacket(list, invList, level, secure);
        }

        public static void handle(BagSyncPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                if (net.minecraftforge.fml.loading.FMLEnvironment.dist.isClient()) {
                    com.ziyete.jiuwei.client.ui.JiuweiUiState.setBag(msg.stacks, msg.level, msg.secure);
                    com.ziyete.jiuwei.client.ui.JiuweiUiState.setInventory(msg.inv);
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 护甲板数值同步（HUD 用） */
    public static void sendPlates(ServerPlayer player) {
        CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
                new PlateSyncPacket(com.ziyete.jiuwei.link.ArmorPlates.getMax(player),
                        com.ziyete.jiuwei.link.ArmorPlates.getCurrent(player)));
    }

    public static class PlateSyncPacket {
        private final byte max;
        private final short cur;

        public PlateSyncPacket(int max, int cur) {
            this.max = (byte) max;
            this.cur = (short) cur;
        }

        public static void encode(PlateSyncPacket msg, FriendlyByteBuf buf) {
            buf.writeByte(msg.max);
            buf.writeShort(msg.cur);
        }

        public static PlateSyncPacket decode(FriendlyByteBuf buf) {
            return new PlateSyncPacket(buf.readByte(), buf.readShort());
        }

        public static void handle(PlateSyncPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                if (net.minecraftforge.fml.loading.FMLEnvironment.dist.isClient()) {
                    com.ziyete.jiuwei.client.ui.JiuweiUiState.setPlates(msg.max, msg.cur);
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 区域技能 HUD 同步：在哪个圈里 / 还剩几秒 / 冷冻值（0 表示不在圈内） */
    public static void sendAreaHud(ServerPlayer player, int type, int seconds, int frost) {
        CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
                new AreaHudPacket(type, seconds, frost));
    }

    public static class AreaHudPacket {
        private final byte type;
        private final short seconds;
        private final short frost;

        public AreaHudPacket(int type, int seconds, int frost) {
            this.type = (byte) type;
            this.seconds = (short) Math.max(0, Math.min(600, seconds));
            this.frost = (short) Math.max(0, Math.min(100, frost));
        }

        public static void encode(AreaHudPacket msg, FriendlyByteBuf buf) {
            buf.writeByte(msg.type);
            buf.writeShort(msg.seconds);
            buf.writeShort(msg.frost);
        }

        public static AreaHudPacket decode(FriendlyByteBuf buf) {
            return new AreaHudPacket(buf.readByte(), buf.readShort(), buf.readShort());
        }

        public static void handle(AreaHudPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                if (net.minecraftforge.fml.loading.FMLEnvironment.dist.isClient()) {
                    com.ziyete.jiuwei.client.AreaZoneClient.apply(msg.type, msg.seconds, msg.frost);
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 武器升级：主手武器 +1 级，消耗经验等级 */
    public static class UpgradePacket {
        private final boolean dummy;

        public UpgradePacket() {
            this.dummy = true;
        }

        private UpgradePacket(boolean dummy) {
            this.dummy = dummy;
        }

        public static void encode(UpgradePacket msg, FriendlyByteBuf buf) {
            buf.writeBoolean(msg.dummy);
        }

        public static UpgradePacket decode(FriendlyByteBuf buf) {
            buf.readBoolean();
            return new UpgradePacket();
        }

        public static void handle(UpgradePacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player != null) {
                    com.ziyete.jiuwei.item.WeaponUpgrade.tryUpgrade(player);
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 九尾台词：服务端 -> 玩家客户端，直接走屏幕下方字幕，不进聊天框 */
    public static void sendDialogue(ServerPlayer player, String name, String line) {
        sendDialogue(player, name, line, 0);
    }

    /** kind：0 = 紫夜（紫），1 = 冰九尾（深蓝），2 = 玩家（浅蓝） */
    public static void sendDialogue(ServerPlayer player, String name, String line, int kind) {
        sendDialogueTimed(player, name, line, kind, 0L);
    }

    /** holdMs > 0：这条字幕按指定毫秒停留（剧情台词按字数 3~5 秒）；0 = 默认 5.2 秒 */
    public static void sendDialogueTimed(ServerPlayer player, String name, String line, int kind, long holdMs) {
        CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
                new DialoguePacket(name, line, kind, holdMs));
    }

    /**
     * 发一条字幕给说话者附近的所有玩家（含自己）：     * - 九尾 / 玩家台词：附近谁都听得见，没绑九尾的人也能看到
     * - 动物台词（kind=3）：只给已经绑了九尾的人（没绑定的人不该看到动物字幕）
     */
    public static void sendDialogueNear(ServerPlayer source, String name, String line, int kind, double radius) {
        if (source == null) {
            return;
        }
        if (source.getServer() == null) {
            sendDialogue(source, name, line, kind);
            return;
        }
        double r2 = radius * radius;
        for (ServerPlayer target : source.getServer().getPlayerList().getPlayers()) {
            if (target.level() != source.level()) {
                continue;
            }
            if (target != source && target.distanceToSqr(source) > r2) {
                continue;
            }
            if (kind == 3 && com.ziyete.jiuwei.link.FoxBinding.findAnywhere(target) == null) {
                continue;
            }
            sendDialogue(target, name, line, kind);
        }
    }

    /**
     * 霜风狼台词：字幕条固定「霜风狼（蓝）：文本（白）」。
     * kind = 4（JiuweiSubtitle.KIND_WOLF），名字色跟冰九尾同一支蓝；台词正文由 HUD 统一白色。
     */
    public static void sendWolfDialogue(ServerPlayer source, String line) {
        sendDialogueNear(source, "霜风狼", line, 4, 32.0D);
    }

    public static class DialoguePacket {
        private final String name;
        private final String line;
        private final int kind;
        /** 0 = 用客户端默认停留时长；>0 = 这条字幕按毫秒停留 */
        private final long holdMs;

        public DialoguePacket(String name, String line, int kind) {
            this(name, line, kind, 0L);
        }

        public DialoguePacket(String name, String line, int kind, long holdMs) {
            this.name = name == null ? "" : name;
            this.line = line == null ? "" : line;
            this.kind = kind;
            this.holdMs = Math.max(0L, Math.min(holdMs, 30_000L));
        }

        public static void encode(DialoguePacket msg, FriendlyByteBuf buf) {
            buf.writeUtf(msg.name, 64);
            buf.writeUtf(msg.line, 512);
            buf.writeByte(msg.kind);
            buf.writeVarInt((int) msg.holdMs);
        }

        public static DialoguePacket decode(FriendlyByteBuf buf) {
            return new DialoguePacket(buf.readUtf(64), buf.readUtf(512), buf.readByte(), buf.readVarInt());
        }

        public static void handle(DialoguePacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                if (net.minecraftforge.fml.loading.FMLEnvironment.dist.isClient()) {
                    com.ziyete.jiuwei.client.JiuweiSubtitle.show(msg.name, msg.line, msg.kind, msg.holdMs);
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 服务端 -> 客户端：附魔书使用结果（每本书自己的那张卡） */
    public static void sendQuickBookResult(ServerPlayer player, String title, String target,
                                          String detail, boolean ok) {
        CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
                new QuickBookResultPacket(title, target, detail, ok));
    }

    public static class QuickBookResultPacket {
        private final String title;
        private final String target;
        private final String detail;
        private final boolean ok;

        public QuickBookResultPacket(String title, String target, String detail, boolean ok) {
            this.title = title == null ? "" : title;
            this.target = target == null ? "" : target;
            this.detail = detail == null ? "" : detail;
            this.ok = ok;
        }

        public static void encode(QuickBookResultPacket msg, FriendlyByteBuf buf) {
            buf.writeUtf(msg.title, 64);
            buf.writeUtf(msg.target, 128);
            buf.writeUtf(msg.detail, 256);
            buf.writeBoolean(msg.ok);
        }

        public static QuickBookResultPacket decode(FriendlyByteBuf buf) {
            return new QuickBookResultPacket(buf.readUtf(64), buf.readUtf(128),
                    buf.readUtf(256), buf.readBoolean());
        }

        public static void handle(QuickBookResultPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ClientUiBridge.get().quickBookResult(msg.title, msg.target, msg.detail, msg.ok);
            });
            context.setPacketHandled(true);
        }
    }

    /** 服务端 -> 客户端：同步"是否处于链接形态"+ 当前九尾外观，驱动玩家模型的替换 */
    public static void sendLinkSync(ServerPlayer player, boolean linked, int variant) {
        sendLinkSync(player, linked, variant, 0);
    }

    /** kind：0 = 九尾形态，1 = 霜风狼形态（0.6.23 起按上场的伙伴选模型） */
    public static void sendLinkSync(ServerPlayer player, boolean linked, int variant, int kind) {
        CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
                new LinkSyncPacket(linked, (byte) variant, (byte) LinkState.getElement(player), (byte) kind));
    }

    public static class LinkSyncPacket {
        private final boolean linked;
        private final byte variant;
        private final byte element;
        private final byte kind;

        public LinkSyncPacket(boolean linked, byte variant, byte element) {
            this(linked, variant, element, (byte) 0);
        }

        public LinkSyncPacket(boolean linked, byte variant, byte element, byte kind) {
            this.linked = linked;
            this.variant = variant;
            this.element = element;
            this.kind = kind;
        }

        public static void encode(LinkSyncPacket msg, FriendlyByteBuf buf) {
            buf.writeBoolean(msg.linked);
            buf.writeByte(msg.variant);
            buf.writeByte(msg.element);
            buf.writeByte(msg.kind);
        }

        public static LinkSyncPacket decode(FriendlyByteBuf buf) {
            return new LinkSyncPacket(buf.readBoolean(), buf.readByte(), buf.readByte(), buf.readByte());
        }

        public static void handle(LinkSyncPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                if (net.minecraftforge.fml.loading.FMLEnvironment.dist.isClient()) {
                    com.ziyete.jiuwei.client.JiuweiClientState.setLinked(msg.linked, msg.variant, msg.kind);
                    com.ziyete.jiuwei.client.ui.JiuweiUiState.setElement(msg.element);
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 链接 / 解除链接（按当前上场的那只伙伴分流：九尾走 LinkState，霜风狼走 FrostwolfLink） */
    public static class LinkPacket {
        public LinkPacket() {}

        public static void encode(LinkPacket msg, FriendlyByteBuf buf) {}

        public static LinkPacket decode(FriendlyByteBuf buf) {
            return new LinkPacket();
        }

        public static void handle(LinkPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player != null) {
                    if (com.ziyete.jiuwei.link.Companions.isWolf(player)) {
                        com.ziyete.jiuwei.link.FrostwolfLink.toggle(player);
                    } else {
                        LinkState.toggle(player);
                    }
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 技能配装：客户端面板改完发上来，服务端存档并作为放技能的依据 */
    public static class LoadoutPacket {
        private final int mask;

        public LoadoutPacket(int mask) {
            this.mask = mask;
        }

        public static void encode(LoadoutPacket msg, FriendlyByteBuf buf) {
            buf.writeVarInt(msg.mask);
        }

        public static LoadoutPacket decode(FriendlyByteBuf buf) {
            return new LoadoutPacket(buf.readVarInt());
        }

        public static void handle(LoadoutPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player == null) {
                    return;
                }
                LinkState.setLoadout(player, msg.mask);
                int n = Integer.bitCount(msg.mask & (LinkState.BIT_SMITE | LinkState.BIT_ICE
                        | LinkState.BIT_WEATHER | LinkState.BIT_CHANT));
                player.displayClientMessage(net.minecraft.network.chat.Component
                        .literal("技能配装已保存 · 已装备 " + n + " / 3")
                        .withStyle(net.minecraft.ChatFormatting.AQUA), true);
            });
            context.setPacketHandled(true);
        }
    }

    /** 技能触发 */
    public static class SkillPacket {
        private final byte skill;

        public SkillPacket(byte skill) {
            this.skill = skill;
        }

        public static void encode(SkillPacket msg, FriendlyByteBuf buf) {
            buf.writeByte(msg.skill);
        }

        public static SkillPacket decode(FriendlyByteBuf buf) {
            return new SkillPacket(buf.readByte());
        }

        public static void handle(SkillPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player == null) {
                    return;
                }
                // 新的技能栏槽位（Q/E/R/X）：冷却 / 储存 / 能量全部在 SkillKit 里结算
                if (msg.skill >= SKILL_SLOT_CHANT && msg.skill <= SKILL_SLOT_ULT) {
                    com.ziyete.jiuwei.skill.SkillKit.cast(player, msg.skill - SKILL_SLOT_CHANT);
                    return;
                }
                // 技能只在链接形态下可用
                if (!LinkState.isLinked(player)) {
                    return;
                }
                // 面板里没装备的技能，按键无效
                if (!LinkState.canUse(player, msg.skill)) {
                    player.displayClientMessage(net.minecraft.network.chat.Component
                            .literal("该技能未装备 · 准星对准九尾长按 F 打开面板调整")
                            .withStyle(net.minecraft.ChatFormatting.GRAY), true);
                    return;
                }
                switch (msg.skill) {
                    case SKILL_SMITE -> JiuweiSkills.castSmite(player);
                    case SKILL_ICE -> JiuweiSkills.castIceShard(player, LinkState.getElement(player));
                    case SKILL_CYCLE -> LinkState.cycleElement(player);
                    case SKILL_WEATHER -> JiuweiSkills.castWeather(player);
                    case SKILL_CHANT -> JiuweiSkills.startChant(player);
                    default -> { }
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 服务端 -> 客户端：当前金币数 */
    public static class WalletSyncPacket {
        private final int coins;

        public WalletSyncPacket(int coins) {
            this.coins = coins;
        }

        public static void encode(WalletSyncPacket msg, FriendlyByteBuf buf) {
            buf.writeVarInt(msg.coins);
        }

        public static WalletSyncPacket decode(FriendlyByteBuf buf) {
            return new WalletSyncPacket(buf.readVarInt());
        }

        public static void handle(WalletSyncPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> com.ziyete.jiuwei.client.JiuweiClientState.setCoins(msg.coins));
            context.setPacketHandled(true);
        }
    }

    /** 服务端 -> 客户端：倒地状态 */
    public static class DownedSyncPacket {
        private final boolean downed;
        private final int seconds;
        private final boolean hasKit;
        private final int selfTicks;
        private final int freeRescue;
        private final int kitCount;

        public DownedSyncPacket(boolean downed, int seconds, boolean hasKit,
                                int selfTicks, int freeRescue, int kitCount) {
            this.downed = downed;
            this.seconds = seconds;
            this.hasKit = hasKit;
            this.selfTicks = selfTicks;
            this.freeRescue = freeRescue;
            this.kitCount = kitCount;
        }

        public static void encode(DownedSyncPacket msg, FriendlyByteBuf buf) {
            buf.writeBoolean(msg.downed);
            buf.writeVarInt(msg.seconds);
            buf.writeBoolean(msg.hasKit);
            buf.writeVarInt(msg.selfTicks);
            buf.writeVarInt(msg.freeRescue);
            buf.writeVarInt(msg.kitCount);
        }

        public static DownedSyncPacket decode(FriendlyByteBuf buf) {
            return new DownedSyncPacket(buf.readBoolean(), buf.readVarInt(), buf.readBoolean(),
                    buf.readVarInt(), buf.readVarInt(), buf.readVarInt());
        }

        public static void handle(DownedSyncPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> com.ziyete.jiuwei.client.JiuweiClientState.setDowned(
                    msg.downed, msg.seconds, msg.hasKit, msg.selfTicks, msg.freeRescue, msg.kitCount));
            context.setPacketHandled(true);
        }
    }
    /** 客户端 -> 服务端：倒地时的三个操作 */
    public static class DownedActionPacket {
        public static final byte ACTION_SOS = 0;
        public static final byte ACTION_GIVE_UP = 1;
        public static final byte ACTION_SELF_RESCUE = 2;
        /** 松手：自救是长按，松手立刻中断读条 */
        public static final byte ACTION_SELF_RELEASE = 3;

        private final byte action;

        public DownedActionPacket(byte action) {
            this.action = action;
        }

        public static void encode(DownedActionPacket msg, FriendlyByteBuf buf) {
            buf.writeByte(msg.action);
        }

        public static DownedActionPacket decode(FriendlyByteBuf buf) {
            return new DownedActionPacket(buf.readByte());
        }

        public static void handle(DownedActionPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player == null || !com.ziyete.jiuwei.link.Downed.isDowned(player)) {
                    return;
                }
                switch (msg.action) {
                    case ACTION_SOS -> com.ziyete.jiuwei.link.Downed.callForHelp(player);
                    case ACTION_GIVE_UP -> com.ziyete.jiuwei.link.Downed.giveUp(player);
                    case ACTION_SELF_RESCUE -> com.ziyete.jiuwei.link.Downed.selfRescue(player);
                    case ACTION_SELF_RELEASE -> com.ziyete.jiuwei.link.Downed.releaseSelfRescue(player);
                    default -> { }
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 客户端 -> 服务端：商店购买 */
    public static class ShopPacket {
        private final byte action;
        private final String id;

        public ShopPacket(byte action) {
            this(action, "");
        }

        public ShopPacket(byte action, String id) {
            this.action = action;
            this.id = id == null ? "" : id;
        }

        public static void encode(ShopPacket msg, FriendlyByteBuf buf) {
            buf.writeByte(msg.action);
            buf.writeUtf(msg.id, 96);
        }

        public static ShopPacket decode(FriendlyByteBuf buf) {
            return new ShopPacket(buf.readByte(), buf.readUtf(96));
        }

        public static void handle(ShopPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player != null) {
                    com.ziyete.jiuwei.economy.Shop.purchase(player, msg.action, msg.id);
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 客户端 -> 服务端：要商店目录（0=枪包里的枪，1=主手枪能装的配件） */
    public static class ShopCatalogRequestPacket {
        private final byte kind;

        public ShopCatalogRequestPacket(byte kind) {
            this.kind = kind;
        }

        public static void encode(ShopCatalogRequestPacket msg, FriendlyByteBuf buf) {
            buf.writeByte(msg.kind);
        }

        public static ShopCatalogRequestPacket decode(FriendlyByteBuf buf) {
            return new ShopCatalogRequestPacket(buf.readByte());
        }

        public static void handle(ShopCatalogRequestPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player != null) {
                    CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
                            buildCatalog(player, msg.kind));
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 服务端 -> 客户端：商店目录内容 */
    public static class ShopCatalogPacket {
        /** 0=枪，1=配件 */
        private final byte kind;
        /** 标题副信息：枪数 / 主手枪名 */
        private final String title;
        /** 每项 {id, 名称（多语言键）, 备注} 备注：枪=配件槽数，配件=槽位名 */
        private final java.util.List<String[]> entries;
        /** 配件视图：当前枪已装的配件 ID */
        private final java.util.List<String> installed;

        public ShopCatalogPacket(byte kind, String title, java.util.List<String[]> entries,
                                 java.util.List<String> installed) {
            this.kind = kind;
            this.title = title == null ? "" : title;
            this.entries = entries;
            this.installed = installed;
        }

        public static void encode(ShopCatalogPacket msg, FriendlyByteBuf buf) {
            buf.writeByte(msg.kind);
            buf.writeUtf(msg.title, 128);
            buf.writeVarInt(msg.entries.size());
            for (String[] e : msg.entries) {
                buf.writeUtf(e[0], 96);
                buf.writeUtf(e[1], 128);
                buf.writeUtf(e[2] == null ? "" : e[2], 32);
            }
            buf.writeVarInt(msg.installed.size());
            for (String s : msg.installed) {
                buf.writeUtf(s, 96);
            }
        }

        public static ShopCatalogPacket decode(FriendlyByteBuf buf) {
            byte kind = buf.readByte();
            String title = buf.readUtf(128);
            int n = buf.readVarInt();
            java.util.List<String[]> entries = new java.util.ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                entries.add(new String[]{buf.readUtf(96), buf.readUtf(128), buf.readUtf(32)});
            }
            int m = buf.readVarInt();
            java.util.List<String> installed = new java.util.ArrayList<>(m);
            for (int i = 0; i < m; i++) {
                installed.add(buf.readUtf(96));
            }
            return new ShopCatalogPacket(kind, title, entries, installed);
        }

        public static void handle(ShopCatalogPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> com.ziyete.jiuwei.client.JiuweiClientState.setShopCatalog(
                    msg.kind, msg.title, msg.entries, msg.installed));
            context.setPacketHandled(true);
        }
    }

    private static ShopCatalogPacket buildCatalog(ServerPlayer player, byte kind) {
        java.util.List<String[]> entries = new java.util.ArrayList<>();
        java.util.List<String> installed = new java.util.ArrayList<>();
        String title;
        if (kind == 1) {
            net.minecraft.world.item.ItemStack gun = player.getMainHandItem();
            if (com.ziyete.jiuwei.item.TaczShop.gunIdOf(gun) == null) {
                return new ShopCatalogPacket(kind, "主手不是 tacz 枪", entries, installed);
            }
            title = com.ziyete.jiuwei.item.TaczShop.gunNameKey(
                    com.ziyete.jiuwei.item.TaczShop.gunIdOf(gun))
                    + " · " + com.ziyete.jiuwei.item.TaczShop.installedCount(gun);
            for (String s : com.ziyete.jiuwei.item.TaczShop.installedIds(gun)) {
                if (s != null) {
                    installed.add(s);
                }
            }
            for (net.minecraft.resources.ResourceLocation id
                    : com.ziyete.jiuwei.item.TaczShop.compatibleAttachments(gun)) {
                entries.add(new String[]{id.toString(),
                        com.ziyete.jiuwei.item.TaczShop.attachmentNameKey(id),
                        com.ziyete.jiuwei.item.TaczShop.attachmentSlot(id)});
            }
        } else {
            java.util.List<net.minecraft.resources.ResourceLocation> guns =
                    com.ziyete.jiuwei.item.TaczShop.gunIdList();
            title = "枪包 " + guns.size() + " 把";
            for (net.minecraft.resources.ResourceLocation id : guns) {
                entries.add(new String[]{id.toString(),
                        com.ziyete.jiuwei.item.TaczShop.gunNameKey(id),
                        String.valueOf(com.ziyete.jiuwei.item.TaczShop.slotCount(id))});
            }
        }
        return new ShopCatalogPacket(kind, title, entries, installed);
    }

    /**
     * 客户端 -> 服务端：正在按住 F 救援某个实体。
     * 客户端看开 / 松手 / 目标被救起 都会立刻发一条 holding=false；
     * 按住期间每 5 tick 补一条心跳。
     */
    public static class RescueHoldPacket {
        private final int targetId;
        private final boolean holding;

        public RescueHoldPacket(int targetId, boolean holding) {
            this.targetId = targetId;
            this.holding = holding;
        }

        public int targetId() {
            return targetId;
        }

        public boolean holding() {
            return holding;
        }

        public static void encode(RescueHoldPacket msg, FriendlyByteBuf buf) {
            buf.writeVarInt(msg.targetId);
            buf.writeBoolean(msg.holding);
        }

        public static RescueHoldPacket decode(FriendlyByteBuf buf) {
            return new RescueHoldPacket(buf.readVarInt(), buf.readBoolean());
        }

        public static void handle(RescueHoldPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player == null) {
                    return;
                }
                if (msg.holding) {
                    com.ziyete.jiuwei.link.RescueHold.hold(player, msg.targetId);
                } else {
                    com.ziyete.jiuwei.link.RescueHold.release(player);
                }
            });
            context.setPacketHandled(true);
        }
    }
    /** 服务端 -> 客户端：正在救人的那位，屏幕中央画一条绿色救援读条 */
    public static void sendRescueBar(ServerPlayer player, float progress, String targetName, boolean fast) {
        CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
                new RescueBarPacket(progress, targetName, fast));
    }

    public static class RescueBarPacket {
        private final float progress;
        private final String targetName;
        private final boolean fast;

        public RescueBarPacket(float progress, String targetName, boolean fast) {
            this.progress = progress;
            this.targetName = targetName == null ? "" : targetName;
            this.fast = fast;
        }

        public static void encode(RescueBarPacket msg, FriendlyByteBuf buf) {
            buf.writeFloat(msg.progress);
            buf.writeUtf(msg.targetName, 64);
            buf.writeBoolean(msg.fast);
        }

        public static RescueBarPacket decode(FriendlyByteBuf buf) {
            return new RescueBarPacket(buf.readFloat(), buf.readUtf(64), buf.readBoolean());
        }

        public static void handle(RescueBarPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> com.ziyete.jiuwei.client.JiuweiClientState
                    .setRescueBar(msg.progress, msg.targetName, msg.fast));
            context.setPacketHandled(true);
        }
    }

    /** 服务端 -> 客户端：队伍状态（成员含血量 / 护甲板、上限、收到的邀请） */
    public static void sendSquad(ServerPlayer player, String leader, java.util.List<SquadRow> rows,
                                 int max, String inviteFrom, int inviteSeconds) {
        CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
                new SquadSyncPacket(leader == null ? "" : leader, rows, max, inviteFrom, inviteSeconds));
    }

    /**
     * 一个队员一行：名字 + 血量 + 护甲板。
     * 为什么护甲要单独带：玩家血量/护甲靠客户端实体能读到，但护甲板（150 点一格的那套）
     * 只存在服务端，客户端实体上读不到，远端队员更是压根没有实体 —— 不一起同步，
     * 左下角的护甲条永远是 0。
     */
    public static class SquadRow {
        public final String name;
        public final float hp;
        public final float maxHp;
        public final int plate;
        public final int plateMax;
        public final boolean alive;

        public SquadRow(String name, float hp, float maxHp, int plate, int plateMax, boolean alive) {
            this.name = name == null ? "" : name;
            this.hp = hp;
            this.maxHp = maxHp;
            this.plate = plate;
            this.plateMax = plateMax;
            this.alive = alive;
        }
    }

    public static class SquadSyncPacket {
        private final String leader;
        private final java.util.List<SquadRow> rows;
        private final int max;
        private final String inviteFrom;
        private final int inviteSeconds;

        public SquadSyncPacket(String leader, java.util.List<SquadRow> rows, int max,
                               String inviteFrom, int inviteSeconds) {
            this.leader = leader;
            this.rows = rows == null ? java.util.List.of() : rows;
            this.max = max;
            this.inviteFrom = inviteFrom == null ? "" : inviteFrom;
            this.inviteSeconds = inviteSeconds;
        }

        public static void encode(SquadSyncPacket msg, FriendlyByteBuf buf) {
            buf.writeUtf(msg.leader, 64);
            buf.writeVarInt(msg.rows.size());
            for (SquadRow r : msg.rows) {
                buf.writeUtf(r.name, 64);
                buf.writeFloat(r.hp);
                buf.writeFloat(r.maxHp);
                buf.writeVarInt(r.plate);
                buf.writeVarInt(r.plateMax);
                buf.writeBoolean(r.alive);
            }
            buf.writeVarInt(msg.max);
            buf.writeUtf(msg.inviteFrom, 64);
            buf.writeVarInt(msg.inviteSeconds);
        }

        public static SquadSyncPacket decode(FriendlyByteBuf buf) {
            String leader = buf.readUtf(64);
            int n = buf.readVarInt();
            java.util.List<SquadRow> rows = new java.util.ArrayList<>(Math.max(0, n));
            for (int i = 0; i < n; i++) {
                rows.add(new SquadRow(buf.readUtf(64), buf.readFloat(), buf.readFloat(),
                        buf.readVarInt(), buf.readVarInt(), buf.readBoolean()));
            }
            return new SquadSyncPacket(leader, rows, buf.readVarInt(), buf.readUtf(64), buf.readVarInt());
        }

        public static void handle(SquadSyncPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> com.ziyete.jiuwei.client.SquadClientState.apply(
                    msg.leader, msg.rows, msg.max, msg.inviteFrom, msg.inviteSeconds));
            context.setPacketHandled(true);
        }
    }

    /** 客户端 -> 服务端：邀请 / 同意 / 拒绝 / 退出 / 踢人 */
    public static class SquadActionPacket {
        public static final byte INVITE = 1;
        public static final byte ACCEPT = 2;
        public static final byte DECLINE = 3;
        public static final byte LEAVE = 4;
        public static final byte KICK = 5;

        private final byte action;
        private final String target;

        public SquadActionPacket(byte action, String target) {
            this.action = action;
            this.target = target == null ? "" : target;
        }

        public static void encode(SquadActionPacket msg, FriendlyByteBuf buf) {
            buf.writeByte(msg.action);
            buf.writeUtf(msg.target, 64);
        }

        public static SquadActionPacket decode(FriendlyByteBuf buf) {
            return new SquadActionPacket(buf.readByte(), buf.readUtf(64));
        }

        public static void handle(SquadActionPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player == null) {
                    return;
                }
                switch (msg.action) {
                    case INVITE -> {
                        ServerPlayer t = player.getServer() == null ? null
                                : player.getServer().getPlayerList().getPlayerByName(msg.target);
                        com.ziyete.jiuwei.link.SquadTeams.invite(player, t);
                    }
                    case ACCEPT -> com.ziyete.jiuwei.link.SquadTeams.accept(player);
                    case DECLINE -> com.ziyete.jiuwei.link.SquadTeams.decline(player);
                    case LEAVE -> com.ziyete.jiuwei.link.SquadTeams.leave(player);
                    case KICK -> com.ziyete.jiuwei.link.SquadTeams.kick(player, msg.target);
                    default -> { }
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 服务端 -> 客户端：本队当前的标注（位置点 / 敌人） */
    public static void sendPings(ServerPlayer player, java.util.List<com.ziyete.jiuwei.link.SquadPings.Ping> pings) {
        CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
                new PingSyncPacket(pings));
    }

    /** 客户端 -> 服务端：ALT 单击（地点）/ 轮盘「标注敌人」（实体） */
    public static class PingPacket {
        private final byte type;
        private final double x;
        private final double y;
        private final double z;
        private final int entityId;

        public PingPacket(int type, double x, double y, double z, int entityId) {
            this.type = (byte) type;
            this.x = x;
            this.y = y;
            this.z = z;
            this.entityId = entityId;
        }

        public static void encode(PingPacket msg, FriendlyByteBuf buf) {
            buf.writeByte(msg.type);
            buf.writeDouble(msg.x);
            buf.writeDouble(msg.y);
            buf.writeDouble(msg.z);
            buf.writeVarInt(msg.entityId);
        }

        public static PingPacket decode(FriendlyByteBuf buf) {
            return new PingPacket(buf.readByte(), buf.readDouble(), buf.readDouble(),
                    buf.readDouble(), buf.readVarInt());
        }

        public static void handle(PingPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player == null) {
                    return;
                }
                net.minecraft.world.entity.Entity target = null;
                if (msg.entityId > 0 && player.level() instanceof net.minecraft.server.level.ServerLevel level) {
                    target = level.getEntity(msg.entityId);
                }
                int type = target == null ? com.ziyete.jiuwei.link.SquadPings.TYPE_POINT : msg.type;
                com.ziyete.jiuwei.link.SquadPings.add(player.getServer(), player,
                        msg.x, msg.y, msg.z, type, target);
            });
            context.setPacketHandled(true);
        }
    }

    /**
     * 服务端 -> 客户端：队友接了什么任务。
     *
     * 以前任务卡只推给"接任务的那个人"，同一队里的人互相看不见对方在做什么。
     * 现在接任务的瞬间顺手广播给全队（不含自己），客户端在任务卡下面补几行"队友任务"。
     */
    public static class SquadQuestPacket {
        private final String owner;
        private final String title;
        private final String line1;
        private final int kills;
        private final int target;

        public SquadQuestPacket(String owner, String title, String line1, int kills, int target) {
            this.owner = owner == null ? "" : owner;
            this.title = title == null ? "" : title;
            this.line1 = line1 == null ? "" : line1;
            this.kills = kills;
            this.target = target;
        }

        public static void encode(SquadQuestPacket msg, FriendlyByteBuf buf) {
            buf.writeUtf(msg.owner, 32);
            buf.writeUtf(msg.title, 120);
            buf.writeUtf(msg.line1, 160);
            buf.writeVarInt(msg.kills);
            buf.writeVarInt(msg.target);
        }

        public static SquadQuestPacket decode(FriendlyByteBuf buf) {
            return new SquadQuestPacket(buf.readUtf(32), buf.readUtf(120), buf.readUtf(160),
                    buf.readVarInt(), buf.readVarInt());
        }

        public static void handle(SquadQuestPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> com.ziyete.jiuwei.client.SquadQuestClientState.apply(
                    msg.owner, msg.title, msg.line1, msg.kills, msg.target));
            context.setPacketHandled(true);
        }
    }

    /** 把"队友接的任务"广播给同一队的人（不含接任务的人自己，他本来就有卡） */
    public static void broadcastSquadQuest(ServerPlayer owner, String title, String line1,
                                           int kills, int target) {
        if (owner == null || title == null || title.isEmpty() || owner.getServer() == null) {
            return;
        }
        net.minecraft.world.scores.PlayerTeam team =
                com.ziyete.jiuwei.link.SquadTeams.teamOf(owner);
        if (team == null) {
            return;
        }
        String myName = owner.getName().getString();
        for (String n : team.getPlayers()) {
            if (n.equalsIgnoreCase(myName)) {
                continue;
            }
            ServerPlayer p = owner.getServer().getPlayerList().getPlayerByName(n);
            if (p != null) {
                CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> p),
                        new SquadQuestPacket(myName, title, line1, kills, target));
            }
        }
    }

    /**
     * 任务结束 / 取消后，把队友 HUD 上那条"队友任务"清掉（空标题 = 客户端删除这条）。
     */
    public static void clearSquadQuest(ServerPlayer owner) {
        if (owner == null || owner.getServer() == null) {
            return;
        }
        net.minecraft.world.scores.PlayerTeam team =
                com.ziyete.jiuwei.link.SquadTeams.teamOf(owner);
        if (team == null) {
            return;
        }
        String myName = owner.getName().getString();
        for (String n : team.getPlayers()) {
            if (n.equalsIgnoreCase(myName)) {
                continue;
            }
            ServerPlayer p = owner.getServer().getPlayerList().getPlayerByName(n);
            if (p != null) {
                CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> p),
                        new SquadQuestPacket(myName, "", "", 0, 0));
            }
        }
    }

    /** 服务端 -> 客户端：标注列表整份替换 */
    public static class PingSyncPacket {
        private final java.util.List<com.ziyete.jiuwei.link.SquadPings.Ping> pings;

        public PingSyncPacket(java.util.List<com.ziyete.jiuwei.link.SquadPings.Ping> pings) {
            this.pings = pings == null ? java.util.List.of() : pings;
        }

        public static void encode(PingSyncPacket msg, FriendlyByteBuf buf) {
            buf.writeVarInt(msg.pings.size());
            for (com.ziyete.jiuwei.link.SquadPings.Ping p : msg.pings) {
                buf.writeUtf(p.owner(), 32);
                buf.writeDouble(p.x());
                buf.writeDouble(p.y());
                buf.writeDouble(p.z());
                buf.writeByte(p.type());
                buf.writeVarInt(p.entityNetId());
            }
        }

        public static PingSyncPacket decode(FriendlyByteBuf buf) {
            int n = buf.readVarInt();
            java.util.List<com.ziyete.jiuwei.link.SquadPings.Ping> out = new java.util.ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                String owner = buf.readUtf(32);
                double x = buf.readDouble();
                double y = buf.readDouble();
                double z = buf.readDouble();
                byte type = buf.readByte();
                int eid = buf.readVarInt();
                out.add(new com.ziyete.jiuwei.link.SquadPings.Ping(owner, "", x, y, z, type, null, eid, 0L));
            }
            return new PingSyncPacket(out);
        }

        public static void handle(PingSyncPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> com.ziyete.jiuwei.client.SquadPingClientState.apply(msg.pings));
            context.setPacketHandled(true);
        }
    }


    /** 持 TACZ 枪时按住 F + 右键 点九尾铁砧：右键被枪吃掉，走这个包开锻造台 */
    public static class OpenForgeRequestPacket {
        private final net.minecraft.core.BlockPos pos;

        public OpenForgeRequestPacket(net.minecraft.core.BlockPos pos) {
            this.pos = pos;
        }

        public static void encode(OpenForgeRequestPacket msg, FriendlyByteBuf buf) {
            buf.writeBlockPos(msg.pos);
        }

        public static OpenForgeRequestPacket decode(FriendlyByteBuf buf) {
            return new OpenForgeRequestPacket(buf.readBlockPos());
        }

        public static void handle(OpenForgeRequestPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player == null) {
                    return;
                }
                net.minecraft.core.BlockPos pos = msg.pos;
                if (!player.level().getBlockState(pos).is(com.ziyete.jiuwei.JiuweiMod.JIUWEI_ANVIL.get())) {
                    return;
                }
                if (player.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(pos)) > 36.0D) {
                    return;
                }
                openForge(player, pos);
            });
            context.setPacketHandled(true);
        }
    }
    /** 铭刻掩码 + 每项等级（客户端缓存在 JiuweiClientState，用于本地挖速 / 换弹预判 / HUD 与面板） */
    public static class MarkSyncPacket {
        private final int mask;
        private final int[] levels;

        public MarkSyncPacket(int mask, int[] levels) {
            this.mask = mask;
            this.levels = levels == null ? new int[13] : levels;
        }

        public static void encode(MarkSyncPacket msg, FriendlyByteBuf buf) {
            buf.writeInt(msg.mask);
            for (int i = 0; i < 13; i++) {
                buf.writeByte(i < msg.levels.length ? Math.max(0, Math.min(3, msg.levels[i])) : 0);
            }
        }

        public static MarkSyncPacket decode(FriendlyByteBuf buf) {
            int mask = buf.readInt();
            int[] levels = new int[13];
            for (int i = 0; i < 13; i++) {
                levels[i] = buf.readByte();
            }
            return new MarkSyncPacket(mask, levels);
        }

        public static void handle(MarkSyncPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                if (net.minecraftforge.fml.loading.FMLEnvironment.dist.isClient()) {
                    com.ziyete.jiuwei.client.JiuweiClientState.setMarks(msg.mask, msg.levels);
                }
            });
            context.setPacketHandled(true);
        }
    }

    // ===== 终极轮盘（K）：究极巨化 / 核弹 =====

    /** 客户端 -> 服务端：轮盘里选了一项（0 = 究极巨化，1 = 核弹） */
    public static class UltimateCastPacket {
        private final byte kind;

        public UltimateCastPacket(byte kind) {
            this.kind = kind;
        }

        public static void encode(UltimateCastPacket msg, FriendlyByteBuf buf) {
            buf.writeByte(msg.kind);
        }

        public static UltimateCastPacket decode(FriendlyByteBuf buf) {
            return new UltimateCastPacket(buf.readByte());
        }

        public static void handle(UltimateCastPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player != null) {
                    com.ziyete.jiuwei.link.Ultimate.cast(player, msg.kind);
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 客户端 -> 服务端：打开轮盘时补一次充能状态（进世界 / 换维度后也靠它） */
    public static class UltimateWheelRequestPacket {
        public UltimateWheelRequestPacket() {}

        public static void encode(UltimateWheelRequestPacket msg, FriendlyByteBuf buf) {}

        public static UltimateWheelRequestPacket decode(FriendlyByteBuf buf) {
            return new UltimateWheelRequestPacket();
        }

        public static void handle(UltimateWheelRequestPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player != null) {
                    com.ziyete.jiuwei.link.Ultimate.sync(player);
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 服务端 -> 客户端：击杀充能数 / 正在读秒的技能 / 剩余 tick */
    public static class UltimateSyncPacket {
        private final int kills;
        private final int kind;
        private final int ticks;

        public UltimateSyncPacket(int kills, int kind, int ticks) {
            this.kills = kills;
            this.kind = kind;
            this.ticks = ticks;
        }

        public static void encode(UltimateSyncPacket msg, FriendlyByteBuf buf) {
            buf.writeVarInt(msg.kills);
            buf.writeByte(msg.kind);
            buf.writeVarInt(msg.ticks);
        }

        public static UltimateSyncPacket decode(FriendlyByteBuf buf) {
            return new UltimateSyncPacket(buf.readVarInt(), buf.readByte(), buf.readVarInt());
        }

        public static void handle(UltimateSyncPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                if (net.minecraftforge.fml.loading.FMLEnvironment.dist.isClient()) {
                    com.ziyete.jiuwei.client.JiuweiClientState.setUltimate(
                            msg.kills, msg.kind, msg.ticks);
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 服务端 -> 客户端：终极技能落地（闪屏 + 镜头抖动） */
    public static class UltimateBoomPacket {
        private final byte kind;

        public UltimateBoomPacket(int kind) {
            this.kind = (byte) kind;
        }

        public static void encode(UltimateBoomPacket msg, FriendlyByteBuf buf) {
            buf.writeByte(msg.kind);
        }

        public static UltimateBoomPacket decode(FriendlyByteBuf buf) {
            return new UltimateBoomPacket(buf.readByte());
        }

        public static void handle(UltimateBoomPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                if (net.minecraftforge.fml.loading.FMLEnvironment.dist.isClient()) {
                    com.ziyete.jiuwei.client.JiuweiClientState.startBoom(msg.kind);
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 红衣学姐任务：准星对着紫夜按 F，交蜡烛/火把 + 桃花木 + 打火石 */
    public static class QuestSubmitPacket {
        private final int actorId;

        public QuestSubmitPacket(int actorId) {
            this.actorId = actorId;
        }

        public static void encode(QuestSubmitPacket msg, FriendlyByteBuf buf) {
            buf.writeVarInt(msg.actorId);
        }

        public static QuestSubmitPacket decode(FriendlyByteBuf buf) {
            return new QuestSubmitPacket(buf.readVarInt());
        }

        public static void handle(QuestSubmitPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player == null) {
                    return;
                }
                com.ziyete.jiuwei.dialogue.RedDressQuest.onSubmit(player, msg.actorId);
            });
            context.setPacketHandled(true);
        }
    }

    /** 打开背包时问一次：我现在有没有任务 */
    public static class QuestQueryPacket {
        public QuestQueryPacket() {}

        public static void encode(QuestQueryPacket msg, FriendlyByteBuf buf) {}

        public static QuestQueryPacket decode(FriendlyByteBuf buf) {
            return new QuestQueryPacket();
        }

        public static void handle(QuestQueryPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player != null) {
                    // 打开背包时问的是"我现在有哪一单"：电话任务优先，都没有才问红衣学姐
                    // 否则只回红衣学姐的状态，会把电话接的据点/猎杀卡片当场清掉
                    if (!com.ziyete.jiuwei.dialogue.HuntQuest.resync(player)
                            && !com.ziyete.jiuwei.dialogue.DeliverQuest.resync(player)
                            && !com.ziyete.jiuwei.dialogue.SabotageQuest.resync(player)
                            && !com.ziyete.jiuwei.dialogue.CaptureQuest.resync(player)
                            // 自己没接单、但同队有人接了：回一张"队友任务"卡（带取消按钮）
                            && !com.ziyete.jiuwei.dialogue.QuestTeam.sendTeamCard(player)) {
                        com.ziyete.jiuwei.dialogue.RedDressQuest.onQuery(player);
                    }
                    // 顺带把"我投没投取消票"推回去，面板按钮才能显示「撤销同意」
                    com.ziyete.jiuwei.dialogue.QuestCancelVote.syncState(player);
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 背包面板上点"取消任务" */
    public static class QuestCancelPacket {
        public QuestCancelPacket() {}

        public static void encode(QuestCancelPacket msg, FriendlyByteBuf buf) {}

        public static QuestCancelPacket decode(FriendlyByteBuf buf) {
            return new QuestCancelPacket();
        }

        public static void handle(QuestCancelPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player != null) {
                    // 队伍任务：点取消只是"发起"，要全队投票（单人则直接撤）
                    com.ziyete.jiuwei.dialogue.QuestCancelVote.request(player);
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 取消投票的状态（服务端 -> 客户端）：我自己投没投 + 票数，背包面板据此把按钮改成「撤销同意」 */
    public static class QuestVoteStatePacket {
        private final boolean voted;
        private final int yes;
        private final int total;
        private final int required;

        public QuestVoteStatePacket(boolean voted, int yes, int total, int required) {
            this.voted = voted;
            this.yes = yes;
            this.total = total;
            this.required = required;
        }

        public static void encode(QuestVoteStatePacket msg, FriendlyByteBuf buf) {
            buf.writeBoolean(msg.voted);
            buf.writeVarInt(msg.yes);
            buf.writeVarInt(msg.total);
            buf.writeVarInt(msg.required);
        }

        public static QuestVoteStatePacket decode(FriendlyByteBuf buf) {
            return new QuestVoteStatePacket(buf.readBoolean(), buf.readVarInt(), buf.readVarInt(),
                    buf.readVarInt());
        }

        public static void handle(QuestVoteStatePacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> com.ziyete.jiuwei.client.QuestVoteClientState.apply(
                    msg.voted, msg.yes, msg.total, msg.required));
            context.setPacketHandled(true);
        }
    }

    /** 当前任务同步（服务端 -> 客户端，背包面板用） */
    public static class QuestSyncPacket {
        private final boolean active;
        private final int phase;
        private final int kills;
        private final int target;
        private final net.minecraft.core.BlockPos clothes;
        private final boolean canCancel;
        private final String owner;
        private final String title;
        private final String line1;
        private final String line2;
        private final String line3;

        public QuestSyncPacket(boolean active, int phase, int kills, int target,
                               net.minecraft.core.BlockPos clothes, boolean canCancel, String owner) {
            this(active, phase, kills, target, clothes, canCancel, owner, "", "", "", "");
        }

        public QuestSyncPacket(boolean active, int phase, int kills, int target,
                               net.minecraft.core.BlockPos clothes, boolean canCancel, String owner,
                               String title, String line1, String line2, String line3) {
            this.active = active;
            this.phase = phase;
            this.kills = kills;
            this.target = target;
            this.clothes = clothes == null ? net.minecraft.core.BlockPos.ZERO : clothes;
            this.canCancel = canCancel;
            this.owner = owner == null ? "" : owner;
            this.title = title == null ? "" : title;
            this.line1 = line1 == null ? "" : line1;
            this.line2 = line2 == null ? "" : line2;
            this.line3 = line3 == null ? "" : line3;
        }

        public static void encode(QuestSyncPacket msg, FriendlyByteBuf buf) {
            buf.writeBoolean(msg.active);
            buf.writeVarInt(msg.phase);
            buf.writeVarInt(msg.kills);
            buf.writeVarInt(msg.target);
            buf.writeBlockPos(msg.clothes);
            buf.writeBoolean(msg.canCancel);
            buf.writeUtf(msg.owner, 32);
            buf.writeUtf(msg.title, 48);
            buf.writeUtf(msg.line1, 64);
            buf.writeUtf(msg.line2, 64);
            buf.writeUtf(msg.line3, 64);
        }

        public static QuestSyncPacket decode(FriendlyByteBuf buf) {
            return new QuestSyncPacket(buf.readBoolean(), buf.readVarInt(), buf.readVarInt(),
                    buf.readVarInt(), buf.readBlockPos(), buf.readBoolean(), buf.readUtf(32),
                    buf.readUtf(48), buf.readUtf(64), buf.readUtf(64), buf.readUtf(64));
        }

        public static void handle(QuestSyncPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                if (net.minecraftforge.fml.loading.FMLEnvironment.dist.isClient()) {
                    com.ziyete.jiuwei.client.QuestClientState.apply(msg.active, msg.phase, msg.kills,
                            msg.target, msg.clothes, msg.canCancel, msg.owner,
                            msg.title, msg.line1, msg.line2, msg.line3);
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 服务端 -> 客户端：技能栏状态（冷却 tick / 储存数 / 大招能量） */
    public static class SkillStatePacket {
        private final int variant;
        private final int[] cd;
        private final int[] ch;
        private final int[] en;
        private final int[] eq;
        private final int[] act;

        public SkillStatePacket(int variant, int[] cd, int[] ch, int[] en, int[] eq) {
            this(variant, cd, ch, en, eq, new int[0]);
        }

        public SkillStatePacket(int variant, int[] cd, int[] ch, int[] en, int[] eq, int[] act) {
            this.variant = variant;
            this.cd = cd;
            this.ch = ch;
            this.en = en;
            this.eq = eq;
            this.act = act != null ? act : new int[0];
        }

        public static void encode(SkillStatePacket msg, FriendlyByteBuf buf) {
            buf.writeByte(msg.variant);
            for (int i = 0; i < com.ziyete.jiuwei.skill.SkillDefs.SLOTS; i++) {
                buf.writeVarInt(i < msg.cd.length ? msg.cd[i] : 0);
                buf.writeVarInt(i < msg.ch.length ? msg.ch[i] : 0);
                buf.writeVarInt(i < msg.en.length ? msg.en[i] : 0);
            }
            // 两个小技能槽装了什么（HUD 与面板要用）
            buf.writeByte(msg.eq.length > 0 ? msg.eq[0] : 0);
            buf.writeByte(msg.eq.length > 1 ? msg.eq[1] : 0);
            // 0.6.18：已激活的技能 id（池子最多 6 条，0 当空位；吟唱不需要激活所以不会撞 0）
            for (int i = 0; i < com.ziyete.jiuwei.skill.SkillDefs.POOL_SIZE; i++) {
                buf.writeByte(i < msg.act.length ? msg.act[i] : 0);
            }
        }

        public static SkillStatePacket decode(FriendlyByteBuf buf) {
            int variant = buf.readByte();
            int n = com.ziyete.jiuwei.skill.SkillDefs.SLOTS;
            int[] cd = new int[n];
            int[] ch = new int[n];
            int[] en = new int[n];
            for (int i = 0; i < n; i++) {
                cd[i] = buf.readVarInt();
                ch[i] = buf.readVarInt();
                en[i] = buf.readVarInt();
            }
            int[] eq = {buf.readByte(), buf.readByte()};
            int poolN = com.ziyete.jiuwei.skill.SkillDefs.POOL_SIZE;
            int[] tmp = new int[poolN];
            int count = 0;
            for (int i = 0; i < poolN; i++) {
                int v = buf.readByte();
                if (v != 0) {
                    tmp[count++] = v;
                }
            }
            int[] act = new int[count];
            System.arraycopy(tmp, 0, act, 0, count);
            return new SkillStatePacket(variant, cd, ch, en, eq, act);
        }

        public static void handle(SkillStatePacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                if (net.minecraftforge.fml.loading.FMLEnvironment.dist.isClient()) {
                    com.ziyete.jiuwei.client.SkillClientState.apply(
                            msg.variant, msg.cd, msg.ch, msg.en, msg.eq, msg.act);
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 客户端 -> 服务端：开始 / 取消长按激活（action 0 = 开始，1 = 取消） */
    public static class SkillLearnPacket {
        private final int action;
        private final int skill;
        private final int slot;

        public SkillLearnPacket(int action, int skill, int slot) {
            this.action = action;
            this.skill = skill;
            this.slot = slot;
        }

        public static void encode(SkillLearnPacket msg, FriendlyByteBuf buf) {
            buf.writeByte(msg.action);
            buf.writeByte(msg.skill);
            buf.writeByte(msg.slot);
        }

        public static SkillLearnPacket decode(FriendlyByteBuf buf) {
            return new SkillLearnPacket(buf.readByte(), buf.readByte(), buf.readByte());
        }

        public static void handle(SkillLearnPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player == null) {
                    return;
                }
                if (msg.action == 0) {
                    com.ziyete.jiuwei.skill.SkillLearn.beginHold(player, msg.skill, msg.slot);
                } else {
                    com.ziyete.jiuwei.skill.SkillLearn.cancelHold(player);
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 服务端 -> 客户端：激活结果（客户端据此把长按进度收掉） */
    public static class SkillLearnResultPacket {
        private final int skill;
        private final int code;

        public SkillLearnResultPacket(int skill, int code) {
            this.skill = skill;
            this.code = code;
        }

        public static void encode(SkillLearnResultPacket msg, FriendlyByteBuf buf) {
            buf.writeByte(msg.skill);
            buf.writeByte(msg.code);
        }

        public static SkillLearnResultPacket decode(FriendlyByteBuf buf) {
            return new SkillLearnResultPacket(buf.readByte(), buf.readByte());
        }

        public static void handle(SkillLearnResultPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                if (net.minecraftforge.fml.loading.FMLEnvironment.dist.isClient()) {
                    com.ziyete.jiuwei.client.SkillClientState.applyLearnResult(msg.skill, msg.code);
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 服务端 -> 客户端：撤离据点倒计时（屏幕中央大标题）+ 光柱坐标 */
    public static class EvacHudPacket {
        private final int seconds;
        private final boolean active;
        private final boolean inside;
        private final double x;
        private final double y;
        private final double z;

        public EvacHudPacket(int seconds, boolean active, boolean inside, double x, double y, double z) {
            this.seconds = seconds;
            this.active = active;
            this.inside = inside;
            this.x = x;
            this.y = y;
            this.z = z;
        }

        public static void encode(EvacHudPacket msg, FriendlyByteBuf buf) {
            buf.writeVarInt(msg.seconds);
            buf.writeBoolean(msg.active);
            buf.writeBoolean(msg.inside);
            buf.writeDouble(msg.x);
            buf.writeDouble(msg.y);
            buf.writeDouble(msg.z);
        }

        public static EvacHudPacket decode(FriendlyByteBuf buf) {
            return new EvacHudPacket(buf.readVarInt(), buf.readBoolean(), buf.readBoolean(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble());
        }

        public static void handle(EvacHudPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                if (net.minecraftforge.fml.loading.FMLEnvironment.dist.isClient()) {
                    com.ziyete.jiuwei.client.JiuweiEvacHud.apply(msg.seconds, msg.active, msg.inside,
                            msg.x, msg.y, msg.z);
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** 服务端 -> 客户端：霜狼群当前数量（0 表示没有狼群，效果栏就不显示那条） */
    public static class WolfPackPacket {
        private final int count;

        public WolfPackPacket(int count) {
            this.count = count;
        }

        public static void encode(WolfPackPacket msg, FriendlyByteBuf buf) {
            buf.writeVarInt(msg.count);
        }

        public static WolfPackPacket decode(FriendlyByteBuf buf) {
            return new WolfPackPacket(buf.readVarInt());
        }

        public static void handle(WolfPackPacket msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                if (net.minecraftforge.fml.loading.FMLEnvironment.dist.isClient()) {
                    com.ziyete.jiuwei.client.JiuweiClientState.setWolfPackCount(msg.count);
                }
            });
            context.setPacketHandled(true);
        }
    }
}


