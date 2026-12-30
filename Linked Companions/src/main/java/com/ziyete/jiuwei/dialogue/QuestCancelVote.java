package com.ziyete.jiuwei.dialogue;

import com.mojang.logging.LogUtils;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 队伍任务的取消投票。
 *
 * 任务从小队伍任务之后，一个人说了不算：点了「取消任务」只是"发起"，要不要真的撤掉由队伍表决：
 *
 *  - 需要的同意票 = ceil(0.6 × 队伍在线人数)，最少 2 票；
 *    两个人时 0.6×2 = 1.2 → 进位成 2，正好是"两个人都同意"；
 *    一个人时不算投票，点了直接取消。
 *  - 发起人自己算一票，聊天栏给全队发一行黄色的提示：
 *      xinkaiCN 想取消任务「运输补给」· 已同意 1/2（需 2 人）  [ 同意取消 ]
 *    方括号是可点击的，点一下就跑 /jiuwei quest vote。
 *  - 票够了下发"任务已取消"，四个电话任务一起收摊；不够就一直挂着，120 秒没人凑齐算作废，
 *    任务照原样继续。
 */
public final class QuestCancelVote {

    private static final Logger LOG = LogUtils.getLogger();
    /** 一次投票的有效时间（tick）：两分钟没人凑齐就作废，别一直挂着 */
    private static final int TTL = 2400;
    /** 60% 的同意门槛 */
    private static final double RATIO = 0.6D;

    private static final Map<UUID, Vote> VOTES = new HashMap<>();

    private QuestCancelVote() {}

    /** 一轮投票 */
    private static final class Vote {
        UUID owner;
        String title;
        final Set<UUID> yes = new HashSet<>();
        final Set<UUID> voters = new HashSet<>(); // 出现在提示里的人（队里在线的人）
        int total;
        int required;
        int startedTick;
        String starter = "";
    }

    // ===== 对外三个入口 =====

    /**
     * 点了「取消任务」：单人直接撤，队伍发起投票。
     * 背包面板的取消按钮和 /jiuwei quest cancel 都走这里。
     */
    public static void request(ServerPlayer actor) {
        ServerPlayer owner = ownerOf(actor);
        if (owner == null) {
            // 不是电话任务：红衣学姐那单还是老规矩，谁点谁撤（它自己会清全队面板）
            if (RedDressQuest.isBusy(actor)) {
                RedDressQuest.onCancel(actor);
                return;
            }
            actor.sendSystemMessage(Component.literal("你现在没有进行中的任务。")
                    .withStyle(ChatFormatting.GRAY));
            return;
        }

        List<ServerPlayer> members = QuestTeam.members(owner);
        int total = members.size();
        if (total <= 1) {
            // 一个人：不用投票
            LOG.info("[vote] {} 单人任务直接取消", owner.getScoreboardName());
            cancelNow(owner, "单人任务，直接取消");
            return;
        }

        int required = requiredVotes(total);
        int tick = tickOf(owner);
        Vote v = VOTES.get(owner.getUUID());
        if (v == null || v.startedTick + TTL < tick || !v.title.equals(titleOf(owner))) {
            v = new Vote();
            v.owner = owner.getUUID();
            v.title = titleOf(owner);
            v.startedTick = tick;
            v.starter = actor.getScoreboardName();
            VOTES.put(owner.getUUID(), v);
        }
        v.total = total;
        v.required = required;
        v.voters.clear();
        for (ServerPlayer p : members) {
            v.voters.add(p.getUUID());
        }

        // 已经投过同意：再点一次「取消任务」= 撤销自己那一票（不清别人的票，也不会因此撤单）
        if (v.yes.contains(actor.getUUID())) {
            retract(actor, v, members);
            return;
        }
        v.yes.add(actor.getUUID());
        LOG.info("[vote] {} 发起取消「{}」：同意 {}/{}（需 {}）", actor.getScoreboardName(), v.title,
                v.yes.size(), v.total, v.required);
        announce(v, members, actor.getScoreboardName(), "已同意");
        settleIfEnough(v, members);
    }

    /** 点了聊天栏里那个「同意取消」/「撤销同意」：/jiuwei quest vote（同一个人再点一次就是撤销） */
    public static void vote(ServerPlayer actor) {
        ServerPlayer owner = ownerOf(actor);
        Vote v = owner == null ? null : VOTES.get(owner.getUUID());
        if (v == null || v.startedTick + TTL < tickOf(owner)) {
            actor.sendSystemMessage(Component.literal("现在没有正在进行的取消投票。")
                    .withStyle(ChatFormatting.GRAY));
            return;
        }
        List<ServerPlayer> members = QuestTeam.members(owner);
        if (v.yes.contains(actor.getUUID())) {
            v.total = members.size();
            v.required = requiredVotes(v.total);
            retract(actor, v, members);
            return;
        }
        v.total = members.size();
        v.required = requiredVotes(v.total);
        v.yes.add(actor.getUUID());
        LOG.info("[vote] {} 同意取消「{}」：同意 {}/{}（需 {}）", actor.getScoreboardName(), v.title,
                v.yes.size(), v.total, v.required);
        announce(v, members, actor.getScoreboardName(), "已同意");
        settleIfEnough(v, members);
    }

    /** 撤销自己那一票：票只会变少，所以只更新提示，不做结算 */
    private static void retract(ServerPlayer actor, Vote v, List<ServerPlayer> members) {
        v.yes.remove(actor.getUUID());
        LOG.info("[vote] {} 撤销同意「{}」：同意 {}/{}（需 {}）", actor.getScoreboardName(), v.title,
                v.yes.size(), v.total, v.required);
        actor.sendSystemMessage(Component.literal("你撤销了同意，现在 "
                        + v.yes.size() + "/" + v.total + "（需 " + v.required + " 人）")
                .withStyle(ChatFormatting.GRAY));
        announce(v, members, actor.getScoreboardName(), "撤销了同意");
    }

    /** 有人退出队伍 / 任务结束：把这轮投票清掉，避免下次误伤新任务 */
    public static void reset(ServerPlayer owner) {
        if (owner == null) {
            return;
        }
        boolean had = VOTES.remove(owner.getUUID()) != null;
        if (had) {
            for (ServerPlayer p : QuestTeam.members(owner)) {
                sendState(p, false, 0, 0, 0);
            }
        }
    }

    /** 打开背包时补一次状态：关过背包再开，「撤销同意」得还在 */
    public static void syncState(ServerPlayer p) {
        ServerPlayer owner = ownerOf(p);
        Vote v = owner == null ? null : VOTES.get(owner.getUUID());
        if (v == null || v.startedTick + TTL < tickOf(owner)) {
            sendState(p, false, 0, 0, 0);
            return;
        }
        sendState(p, v.yes.contains(p.getUUID()), v.yes.size(), v.total, v.required);
    }

    /** 把"我投没投 + 票数"推给某个客户端（只有真人在线的才发） */
    private static void sendState(ServerPlayer p, boolean voted, int yes, int total, int required) {
        if (p == null || !QuestTeam.connected(p)) {
            return;
        }
        com.ziyete.jiuwei.network.JiuweiNetwork.CHANNEL.send(
                net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> p),
                new com.ziyete.jiuwei.network.JiuweiNetwork.QuestVoteStatePacket(
                        voted, yes, total, required));
    }

    // ===== 内部 =====

    /** 同意门槛：ceil(0.6 × 人数)，最少 2 票 */
    public static int requiredVotes(int total) {
        if (total <= 1) {
            return 1;
        }
        int need = (int) Math.ceil(total * RATIO);
        return Math.max(2, Math.min(total, need));
    }

    /** 这个人现在所在的队伍任务是哪一单（自己的优先，其次队友的） */
    private static ServerPlayer ownerOf(ServerPlayer actor) {
        ServerPlayer owner = DeliverQuest.squadOwner(actor);
        if (owner == null) {
            owner = HuntQuest.squadOwner(actor);
        }
        if (owner == null) {
            owner = CaptureQuest.squadOwner(actor);
        }
        if (owner == null) {
            owner = SabotageQuest.squadOwner(actor);
        }
        return owner;
    }

    private static String titleOf(ServerPlayer owner) {
        if (DeliverQuest.squadOwner(owner) != null) {
            return "运输补给";
        }
        if (HuntQuest.squadOwner(owner) != null) {
            return "猎杀目标";
        }
        if (CaptureQuest.squadOwner(owner) != null) {
            return "据点占领";
        }
        if (SabotageQuest.squadOwner(owner) != null) {
            return "破坏目标";
        }
        return "任务";
    }

    /** 票够了就真撤：四个电话任务一起收摊，然后全队看一句"任务已取消" */
    private static void settleIfEnough(Vote v, List<ServerPlayer> members) {
        if (v.yes.size() < v.required) {
            return;
        }
        ServerPlayer owner = null;
        for (ServerPlayer p : members) {
            if (p.getUUID().equals(v.owner)) {
                owner = p;
                break;
            }
        }
        VOTES.remove(v.owner);
        String who = v.starter;
        LOG.info("[vote] 「{}」投票通过（{}/{}/需 {}），任务取消", v.title, v.yes.size(), v.total, v.required);
        if (owner == null) {
            return;
        }
        cancelNow(owner, "投票通过 " + v.yes.size() + "/" + v.total + "（需 " + v.required + " 人）");
    }

    /** 把四个电话任务都过一遍取消（哪个有单就撤哪个），再给全队一句提示 */
    private static void cancelNow(ServerPlayer owner, String reason) {
        VOTES.remove(owner.getUUID());
        CaptureQuest.onCancel(owner);
        HuntQuest.onCancel(owner);
        DeliverQuest.onCancel(owner);
        SabotageQuest.onCancel(owner);
        for (ServerPlayer p : QuestTeam.members(owner)) {
            if (!QuestTeam.connected(p)) {
                continue;
            }
            sendState(p, false, 0, 0, 0);
            p.sendSystemMessage(Component.literal("任务已取消（" + reason + "）")
                    .withStyle(ChatFormatting.YELLOW));
        }
        LOG.info("[vote] 任务已取消：接单人={} 原因={}", owner.getScoreboardName(), reason);
    }

    /** 黄色提示一行：谁想取消 + 已同意/队伍人数（需几票）+ 可点的「同意取消 / 撤销同意」 */
    private static void announce(Vote v, List<ServerPlayer> members, String who, String verb) {
        for (ServerPlayer p : members) {
            if (!QuestTeam.connected(p)) {
                continue;
            }
            boolean voted = v.yes.contains(p.getUUID());
            sendState(p, voted, v.yes.size(), v.total, v.required);
            Component click = Component.literal(voted ? "[ 撤销同意 ]" : "[ 同意取消 ]").withStyle(s -> {
                s = s.withColor(voted ? ChatFormatting.GREEN : ChatFormatting.YELLOW).withBold(true);
                return s.withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/jiuwei quest vote"))
                        .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                                Component.literal(voted ? "点我撤销我的同意" : "点我同意取消当前任务")));
            });
            // 发起人固定显示 starter，后投同意 / 撤销的人用括号标出来，别让提示看着像"换人发起了"
            boolean selfNote = who == null || (who.equals(v.starter) && "已同意".equals(verb));
            Component tail = selfNote
                    ? Component.literal("")
                    : Component.literal("（" + who + " " + verb + "）").withStyle(ChatFormatting.YELLOW);
            p.sendSystemMessage(Component.literal("")
                    .append(Component.literal(v.starter + " 想取消任务「" + v.title + "」 · 已同意 ")
                            .withStyle(ChatFormatting.YELLOW))
                    .append(Component.literal(v.yes.size() + "/" + v.total + "（需 " + v.required + " 人）")
                            .withStyle(ChatFormatting.GOLD))
                    .append(tail)
                    .append(Component.literal("   "))
                    .append(click));
        }
    }

    private static int tickOf(ServerPlayer p) {
        return p.getServer() == null ? 0 : p.getServer().getTickCount();
    }
}
