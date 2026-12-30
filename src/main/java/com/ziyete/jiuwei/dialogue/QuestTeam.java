package com.ziyete.jiuwei.dialogue;

import com.mojang.logging.LogUtils;
import com.ziyete.jiuwei.economy.Wallet;
import com.ziyete.jiuwei.network.JiuweiNetwork;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.scores.Team;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;

/**
 * 队伍任务：一条任务全队共用，队员也能去完成。
 *
 * 以前每个电话任务都只挂在"接单人"身上：进度条只有接单人看得见，结算判定只认接单人的坐标 / 操作，
 * 队友就算把货送到、把怪打死、把 C4 点着，任务也不会动。这里把三件事抽出来：
 *
 * 1) {@link #members(ServerPlayer)}：这条任务算谁的人 —— 接单人 + 同队在线玩家（含不同维度）；
 * 2) {@link #syncBar} / {@link #say} / {@link #toast}：进度条、紫夜台词、动作栏提示推给全队，
 *    每 20 tick 调一次 syncBar，中途入队的人下一 tick 就能看见，退队的人立刻摘掉；
 * 3) {@link #reward}：结算时接单人拿全额，队员拿"协作奖"（钱 + 少量补给）。
 *
 * 任务本身的到达 / 点火 / 占圈判定由各自的 Mission 调 members() 逐个检查 —— 谁完成都算数。
 */
public final class QuestTeam {

    private static final Logger LOG = LogUtils.getLogger();
    /** 紫夜台词的说话人编号（各任务统一用这个） */
    public static final int KIND_FOX = 0;

    /**
     * 仅供自测使用的"模拟队员"（离线的 FakePlayer，不在玩家列表里）。
     *
     * 正式包里这个列表永远是空的；只有 {@code QuestSelfTest} 在
     * -DJIUWEI_SELFTEST=deliverfake 这类自测模式下往里塞人，用来在没有第二个
     * 客户端的情况下验证"队员完成也算数"这条分支。接入时不做发奖/发包，
     * 免得给不在服务器上的玩家发网络包。
     */
    public static final List<ServerPlayer> TEST_MATES = new ArrayList<>();

    private QuestTeam() {}

    /** 玩家所在队伍名；没队伍返回 null（计分板团队，jw_ 队伍和 /team 的队伍都认） */
    public static String teamName(ServerPlayer player) {
        if (player == null) {
            return null;
        }
        Team team = player.getTeam();
        if (team == null || team.getName().isEmpty()) {
            return null;
        }
        return team.getName();
    }

    /** 这两个人算同一条任务的人吗（同一支队伍；没队伍的只有自己） */
    public static boolean sameTeam(ServerPlayer a, ServerPlayer b) {
        if (a == null || b == null) {
            return false;
        }
        if (a == b) {
            return true;
        }
        String t = teamName(a);
        return t != null && t.equals(teamName(b));
    }

    /**
     * 这条任务的成员：接单人 + 同队在线玩家。
     *
     * 接单人永远排在第一个（结算时按它拿全额）；即使他掉线了，也不会影响队友继续做任务，
     * 只是结算时找不到人就跳过他的那份。
     */
    public static List<ServerPlayer> members(ServerPlayer owner) {
        List<ServerPlayer> out = new ArrayList<>(4);
        if (owner == null) {
            return out;
        }
        String team = teamName(owner);
        MinecraftServer server = owner.getServer();
        if (server == null) {
            out.add(owner);
            return out;
        }
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p == owner) {
                continue;
            }
            if (team != null && team.equals(teamName(p))) {
                out.add(p);
            }
        }
        out.add(0, owner);
        // 自测专用：模拟队员（正式包里这个表是空的）
        for (ServerPlayer p : TEST_MATES) {
            if (p != owner && team != null && team.equals(teamName(p))) {
                out.add(p);
            }
        }
        return out;
    }

    /** 这个玩家是真的接了网络的客户端吗（FakePlayer 没有 connection，不能收包/发奖） */
    public static boolean connected(ServerPlayer p) {
        return p != null && p.connection != null;
    }

    /** 同队、且和接单人一个维度、还活着的成员（做坐标判定用） */
    public static List<ServerPlayer> membersIn(net.minecraft.server.level.ServerLevel level, ServerPlayer owner) {
        List<ServerPlayer> out = new ArrayList<>(4);
        for (ServerPlayer p : members(owner)) {
            if (p.level() != level || p.isSpectator()) {
                continue;
            }
            if (p.isDeadOrDying()) {
                continue;
            }
            out.add(p);
        }
        return out;
    }

    /**
     * 把进度条同步到全队：新入队的加进来，退队 / 掉线的摘掉。
     *
     * 每 20 tick 调一次就够了，不用每 tick。
     */
    public static void syncBar(ServerBossEvent bar, ServerPlayer owner) {
        if (bar == null || owner == null) {
            return;
        }
        List<ServerPlayer> want = members(owner);
        bar.setVisible(true);
        for (ServerPlayer p : want) {
            bar.addPlayer(p);
        }
        for (ServerPlayer p : new ArrayList<>(bar.getPlayers())) {
            if (!want.contains(p)) {
                bar.removePlayer(p);
            }
        }
    }

    /** 紫夜台词：全队都听到（不同维度的也听得到，方便知道队友在做什么） */
    public static void say(ServerPlayer owner, String text, long ms) {
        for (ServerPlayer p : members(owner)) {
            if (!connected(p)) {
                continue;
            }
            JiuweiNetwork.sendDialogueTimed(p, "紫夜", text, KIND_FOX, ms);
        }
    }

    /** 动作栏提示：全队都看到（"还剩 3 个点位"这类实时读数） */
    public static void toast(ServerPlayer owner, String text) {
        for (ServerPlayer p : members(owner)) {
            if (!connected(p)) {
                continue;
            }
            p.displayClientMessage(Component.literal(text), true);
        }
    }

    /** 动作栏提示，只给队里某个维度的人（带坐标/方位的那种） */
    public static void toastIn(net.minecraft.server.level.ServerLevel level, ServerPlayer owner, String text) {
        for (ServerPlayer p : membersIn(level, owner)) {
            if (!connected(p)) {
                continue;
            }
            p.displayClientMessage(Component.literal(text), true);
        }
    }

    /**
     * 接单人那边推任务卡（{@code sendQuestSync}）时，顺手把"队友视角"的同一张卡也推给同队的人。
     *
     * 背包面板（含行囊页）只认 {@code QuestClientState}，以前队友只收到 HUD 那条"队友任务"，
     * 面板里是空的，所以点不到「取消任务」。这里让队友的客户端也拿到 active=true / canCancel=true。
     */
    public static void syncCardToMates(ServerPlayer owner, boolean active, int kills, int target,
                                       String title, String line1, String line2, String line3) {
        if (owner == null) {
            return;
        }
        String ownerName = owner.getScoreboardName();
        String t = title == null ? "" : title;
        for (ServerPlayer p : members(owner)) {
            if (p == owner || !connected(p)) {
                continue;
            }
            JiuweiNetwork.CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> p),
                    new JiuweiNetwork.QuestSyncPacket(active, 0, kills, target,
                            net.minecraft.core.BlockPos.ZERO, active && !t.isEmpty(), ownerName,
                            t, line1 == null ? "" : line1, line2 == null ? "" : line2,
                            line3 == null ? "" : line3));
        }
    }

    /** 任务结束 / 取消：把队友面板里的卡和 HUD 上的"队友任务"一起清掉 */
    public static void clearCards(ServerPlayer owner) {
        if (owner == null) {
            return;
        }
        syncCardToMates(owner, false, 0, 0, "", "", "", "");
        JiuweiNetwork.clearSquadQuest(owner);
    }

    /**
     * 队友打开背包来问"我有哪一单"：把接单人那一单以队伍卡的形式回给他（带取消按钮）。
     *
     * @return true 表示这个玩家确实挂在某条队伍任务上，卡片已经发下去了
     */
    public static boolean sendTeamCard(ServerPlayer actor) {
        if (actor == null) {
            return false;
        }
        ServerPlayer owner = DeliverQuest.squadOwner(actor);
        String title = "运输补给";
        String hint = "把货送到紫夜给的光柱，谁送到都算";
        if (owner == null || owner == actor) {
            owner = HuntQuest.squadOwner(actor);
            title = "猎杀目标";
            hint = "击杀紫夜点名的目标，全队共享进度";
        }
        if (owner == null || owner == actor) {
            owner = CaptureQuest.squadOwner(actor);
            title = "据点占领";
            hint = "站进光柱圈里占点，谁站都算";
        }
        if (owner == null || owner == actor) {
            owner = SabotageQuest.squadOwner(actor);
            title = "破坏目标";
            hint = "长按 F 点燃 3 个点位，谁点都算";
        }
        if (owner == null || owner == actor) {
            return false;
        }
        String ownerName = owner.getScoreboardName();
        JiuweiNetwork.CHANNEL.send(
                net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> actor),
                new JiuweiNetwork.QuestSyncPacket(true, 0, 0, 1, net.minecraft.core.BlockPos.ZERO, true,
                        ownerName, "队友任务 · " + title, "接单人 " + ownerName, hint,
                        "进度全队共享 · 取消要投票"));
        return true;
    }

    /**
     * 结算：接单人拿全额，队员拿协作奖。
     *
     * @param owner     接单人
     * @param ownerCoins 接单人的钱
     * @param mateCoins  队员的钱（0 = 不给）
     * @param ownerItems 接单人的补给件数
     * @param mateItems  队员的补给件数
     */
    public static void reward(ServerPlayer owner, int ownerCoins, int mateCoins,
                              int ownerItems, int mateItems, RandomSource rand) {
        List<ServerPlayer> list = members(owner);
        int mates = Math.max(0, list.size() - 1);
        for (ServerPlayer p : list) {
            boolean self = p == owner;
            int coins = self ? ownerCoins : mateCoins;
            int items = self ? ownerItems : mateItems;
            if (!connected(p)) {
                // 自测用的模拟队员：只算名单，不发钱不发包
                LOG.info("[quest] 队友 {} 不在线（模拟队员），跳过发奖", p.getScoreboardName());
                continue;
            }
            if (coins > 0) {
                Wallet.add(p, coins);
                p.displayClientMessage(Component.literal("紫夜：+" + coins + " 经济点"), true);
            }
            for (int i = 0; i < items; i++) {
                ItemStack stack = CaptureQuest.rollLoot(rand);
                if (!p.addItem(stack)) {
                    p.drop(stack, false);
                }
            }
        }
        LOG.info("[quest] 队伍结算：接单人={} 队员={} 人 全额={} 协作={}",
                owner.getScoreboardName(), mates, ownerCoins, mateCoins);
    }
}
