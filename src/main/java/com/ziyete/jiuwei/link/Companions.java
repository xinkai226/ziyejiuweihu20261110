package com.ziyete.jiuwei.link;

import com.ziyete.jiuwei.entity.FrostwolfEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * 伙伴上场切换：九尾 ↔ 霜风狼，同一时刻只上一只。
 *
 * 口径（面板「装扮 · 形态」页点卡片就是走这里）：
 * - 换霜风狼：九尾按快照收进玩家存档（世界里的本体删掉、绑定清掉，跟随/复活不再补召），
 *   霜风狼没有就当场召一只并绑定，有就从存档里放出来，默认宠物态；
 * - 换九尾：霜风狼血量和绑定收进玩家存档（链接态先摘掉），九尾按快照重建并重新绑定。
 * 谁上场由玩家 NBT 的 jiuwei:active_pet 记着，SkillKit.variantOf 据此决定技能栏是 2（霜风狼）。
 */
public final class Companions {

    public static final int FOX = 0;
    public static final int WOLF = 1;

    private static final String TAG_ACTIVE = "jiuwei:active_pet";

    private Companions() {}

    public static int active(ServerPlayer player) {
        return player.getPersistentData().getInt(TAG_ACTIVE) == WOLF ? WOLF : FOX;
    }

    public static boolean isWolf(ServerPlayer player) {
        return active(player) == WOLF;
    }

    private static void set(ServerPlayer player, int which) {
        player.getPersistentData().putInt(TAG_ACTIVE, which == WOLF ? WOLF : FOX);
    }

    /** 面板里点了「霜风狼」这张卡：把霜风狼换上（九尾收起） */
    public static boolean switchToWolf(ServerPlayer player) {
        if (player == null || !player.isAlive()) {
            return false;
        }
        FrostwolfEntity wolf = FrostwolfLink.findBound(player);
        if (isWolf(player) && wolf != null) {
            player.displayClientMessage(Component.literal("现在上场的就是霜风狼")
                    .withStyle(ChatFormatting.GRAY), true);
            return true;
        }
        // 九尾正处合体态：先退回本体，否则玩家隐身/属性还挂在九尾那套上
        if (LinkState.isLinked(player)) {
            LinkState.setLinked(player, false);
        }
        int foxVariant = FoxFollow.savedVariant(player);
        FoxFollow.store(player);   // 快照 + 收起本体 + 解绑（本来就没有本体时什么都不做）
        set(player, WOLF);

        // 0.6.41：霜风狼还在复活（读秒或待放）→ 允许切过来，但场上先不出狼，读完自动出现。
        // 用户口径"换伙伴不冻表，读完才能切换出来"。
        if (WolfRevive.pending(player)) {
            int left = WolfRevive.secondsLeft(player);
            player.displayClientMessage(Component.literal(left > 0
                            ? "伙伴已换成霜风狼 · 复活中，还差 " + left + " 秒（读完自动出现）"
                            : "伙伴已换成霜风狼 · 等复活归位")
                    .withStyle(ChatFormatting.AQUA), false);
            com.ziyete.jiuwei.network.JiuweiNetwork.sendLinkSync(player, false, foxVariant);
            com.ziyete.jiuwei.skill.SkillKit.resend(player);
            return true;
        }

        if (wolf == null) {
            wolf = FrostwolfLink.spawnAndBind(player);
        } else {
            wolf.setInvisible(false);
            wolf.setNoAi(false);
            wolf.noPhysics = false;
            // 同"解除合体/召唤"口径：找一个整只狼都站得下的位置，别塞进墙里
            com.ziyete.jiuwei.link.FrostwolfLink.placeNearOwner(wolf, player);
        }
        if (wolf == null) {
            // 召不出来就把九尾放回去，别把玩家晾成"没有伙伴"
            set(player, FOX);
            FoxFollow.restore(player);
            player.displayClientMessage(Component.literal("霜风狼召唤失败，已保留九尾")
                    .withStyle(ChatFormatting.RED), true);
            return false;
        }
        FrostwolfLink.setLinked(player, false);   // 宠物态：X 冰封龙卷可直接放，Q/E 仍要合体态
        com.ziyete.jiuwei.network.JiuweiNetwork.sendLinkSync(player, false, foxVariant);
        com.ziyete.jiuwei.skill.SkillKit.resend(player);
        player.displayClientMessage(Component.literal("伙伴已换成 §b霜风狼§f（宠物态：X 冰封龙卷可直接放，Q/E 先按 J 合体）")
                .withStyle(ChatFormatting.AQUA), false);
        if (player.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.SNOWFLAKE, wolf.getX(), wolf.getY() + 1.0D, wolf.getZ(),
                    30, 0.5D, 0.8D, 0.5D, 0.04D);
        }
        return true;
    }

    /** 面板里点了「冰九尾 / 紫夜」这张卡：把九尾换上（霜风狼收起） */
    public static boolean switchToFox(ServerPlayer player) {
        if (player == null || !player.isAlive()) {
            return false;
        }
        if (!isWolf(player)) {
            return true;   // 已经是九尾
        }
        // 0.6.41：九尾还在复活（读秒或待放）→ 允许切过来，但场上先不出九尾，读完自动出现
        // （用户口径"换伙伴不冻表，读完才能切换出来"；这句必须放在 hasRecord 前面，
        //  因为复活期间存档快照可能已经被清掉，会被误报成"九尾真没了"）
        if (FoxRevive.pending(player)) {
            FrostwolfLink.store(player);
            set(player, FOX);
            int left = FoxRevive.secondsLeft(player);
            player.displayClientMessage(Component.literal(left > 0
                            ? "伙伴已换成九尾 · 复活中，还差 " + left + " 秒（读完自动出现）"
                            : "伙伴已换成九尾 · 等复活归位")
                    .withStyle(ChatFormatting.AQUA), false);
            com.ziyete.jiuwei.network.JiuweiNetwork.sendLinkSync(player, false,
                    FoxFollow.savedVariant(player));
            com.ziyete.jiuwei.skill.SkillKit.resend(player);
            return true;
        }
        if (!FoxFollow.hasRecord(player)) {
            player.displayClientMessage(Component.literal("你这只九尾已经没了（存档里也没有快照），先孵化蛋再换回来")
                    .withStyle(ChatFormatting.RED), false);
            return false;
        }
        FrostwolfLink.store(player);   // 血量 + 解绑，链接态一起摘
        set(player, FOX);
        if (!FoxFollow.restore(player)) {
            set(player, WOLF);
            FrostwolfLink.restore(player);
            player.displayClientMessage(Component.literal("九尾重建失败，已保留霜风狼")
                    .withStyle(ChatFormatting.RED), true);
            return false;
        }
        com.ziyete.jiuwei.network.JiuweiNetwork.sendLinkSync(player, LinkState.isLinked(player),
                FoxFollow.savedVariant(player));
        com.ziyete.jiuwei.skill.SkillKit.resend(player);
        player.displayClientMessage(Component.literal("伙伴已换成 §b九尾§f（再按 F 长按/右键可开面板）")
                .withStyle(ChatFormatting.AQUA), false);
        if (player.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.END_ROD, player.getX(), player.getY() + 1.0D, player.getZ(),
                    30, 0.5D, 0.8D, 0.5D, 0.04D);
        }
        return true;
    }

    /** 重登 / 复活后对账：谁上场就把另一只继续收着，别两只一起冒出来 */
    public static void syncOnJoin(ServerPlayer player) {
        if (isWolf(player)) {
            if (FoxBinding.getBoundUUID(player) != null) {
                FoxFollow.store(player);
            }
            if (FrostwolfLink.findBound(player) == null) {
                FrostwolfLink.restore(player);
            }
        } else if (FrostwolfLink.hasBound(player)) {
            FrostwolfLink.store(player);
        }
        // 0.6.66：登录对账完顺手清一遍"主人名下多出来的霜风狼"（老存档里已经叠出来的副本）
        if (isWolf(player)) {
            WolfFollow.pruneDuplicates(player);
        }
    }
}