package com.ziyete.jiuwei.link;

import com.mojang.logging.LogUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import org.slf4j.Logger;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * 队伍：九尾面板里邀请 / 同意 / 退出 / 踢人。
 *
 * 落库用原版计分板队伍（名字统一 "jw_" 前缀），这样：
 * - 重启后队伍还在；
 * - 连杀模组 killstreakcod 的"队友保护"认的就是计分板队伍，不用再单独喂它；
 * - Squad.sameSquad 也直接认这些人（九尾不咬队友、求救只喊队友）。
 *
 * 队长 = 建队的人，写在队伍显示名里；踢人权限给队长 + OP。
 */
public final class SquadTeams {

    private static final Logger LOG = LogUtils.getLogger();
    private static final String PREFIX = "jw_";
    /** 邀请有效期（30 秒） */
    private static final long INVITE_TICKS = 600L;
    /** 邀请范围：32 格 */
    public static final double INVITE_RANGE = 32.0D;
    /** 默认人数上限，OP 可以用 /jiuwei squad max <n> 改 */
    public static final int DEFAULT_MAX = 4;
    private static final Path MAX_FILE = Path.of("config", "jiuwei-squad-max.txt");

    private record Invite(String fromName, String leaderName, long expireAt) {}

    private static final Map<UUID, Invite> INVITES = new HashMap<>();
    private static volatile int maxSize = -1;

    private SquadTeams() {}

    // ===== 人数上限 =====

    public static int maxSize() {
        if (maxSize < 0) {
            int v = DEFAULT_MAX;
            try {
                if (Files.exists(MAX_FILE)) {
                    v = Integer.parseInt(Files.readString(MAX_FILE, StandardCharsets.UTF_8).trim());
                }
            } catch (Exception ignored) {
            }
            maxSize = Math.max(1, Math.min(64, v));
        }
        return maxSize;
    }

    public static void setMaxSize(int value) {
        maxSize = Math.max(1, Math.min(64, value));
        try {
            Files.writeString(MAX_FILE, Integer.toString(maxSize), StandardCharsets.UTF_8);
        } catch (Exception e) {
            LOG.warn("[队伍] 写入人数上限失败：{}", e.getMessage());
        }
    }

    // ===== 读状态 =====

    /** 我这个队伍（不是我建的就不算"我的队伍"，返回 null） */
    public static PlayerTeam teamOf(ServerPlayer player) {
        if (player == null) {
            return null;
        }
        net.minecraft.world.scores.Team raw = player.getTeam();
        return raw instanceof PlayerTeam team && team.getName().startsWith(PREFIX) ? team : null;
    }

    public static boolean inSquad(ServerPlayer player) {
        return teamOf(player) != null;
    }

    /**
     * 是不是"自己人"：本人、同队玩家、自己或队友名下的九尾。
     *
     * <p>专门给"状态效果"这类不走伤害层的东西用 —— 友伤已经被队伍 friendlyFire
     * 挡在 hurt 的最前面了，但 {@code addEffect} 是另一条路，不过滤就会把减速/麻痹
     * 挂到队友身上（用户实测：站队友旁边会被他的紫夜光环麻痹）。
     */
    public static boolean isAlly(net.minecraft.world.entity.LivingEntity actor,
                                 net.minecraft.world.entity.LivingEntity other) {
        if (actor == null || other == null) {
            return false;
        }
        UUID a = ownerId(actor);
        UUID b = ownerId(other);
        if (a == null || b == null) {
            return a == b;
        }
        if (a.equals(b)) {
            return true;
        }
        if (!(actor.level() instanceof net.minecraft.server.level.ServerLevel level)) {
            return false;
        }
        ServerPlayer pa = level.getServer().getPlayerList().getPlayer(a);
        ServerPlayer pb = level.getServer().getPlayerList().getPlayer(b);
        return pa != null && pb != null && Squad.sameSquad(pa, pb);
    }

    /** 玩家的 UUID；九尾就取它主人的 UUID（没主人返回 null） */
    private static UUID ownerId(net.minecraft.world.entity.LivingEntity e) {
        if (e instanceof com.ziyete.jiuwei.entity.JiuweiFoxEntity fox) {
            return fox.getOwnerUUID();
        }
        return e.getUUID();
    }

    /**
     * 队伍开关：关掉"允许友伤"。
     *
     * 这是原版自己做的那套（/team modify <队> friendlyFire false）：MC 在玩家 hurt 的
     * 最前面就查 isAlliedTo + allowFriendlyFire，直接 return false —— 连 LivingAttack /
     * LivingHurt 事件都不会走到，所有模组的伤害路径（枪械、爆炸、技能）都拦得住。
     * 各家队伍模组（FTB Teams 一类）也都是拿这个当底，再补事件层。
     */
    public static void markAsSquad(PlayerTeam team) {
        if (team == null) {
            return;
        }
        if (team.isAllowFriendlyFire()) {
            team.setAllowFriendlyFire(false);
        }
        if (!team.canSeeFriendlyInvisibles()) {
            team.setSeeFriendlyInvisibles(true);
        }
    }

    /** 把开着的队伍全部补一遍友伤开关（每 3 秒 syncAll 时顺手做，旧存档也能自愈） */
    public static void enforceSettings(MinecraftServer server) {
        if (server == null) {
            return;
        }
        for (PlayerTeam team : server.getScoreboard().getPlayerTeams()) {
            if (team.getName().startsWith(PREFIX)) {
                markAsSquad(team);
            }
        }
    }

    public static String leaderName(PlayerTeam team) {
        return team == null ? "" : team.getDisplayName().getString();
    }

    public static boolean isLeader(ServerPlayer player, PlayerTeam team) {
        return player != null && team != null
                && leaderName(team).equalsIgnoreCase(player.getName().getString());
    }

    /** 成员名（排序后返回，HUD 和面板都按这个顺序显示） */
    public static List<String> memberNames(PlayerTeam team) {
        List<String> out = new ArrayList<>();
        if (team == null) {
            return out;
        }
        out.addAll(team.getPlayers());
        // 队长放最前，其余按名字排
        String leader = leaderName(team);
        out.sort((a, b) -> {
            boolean la = a.equalsIgnoreCase(leader);
            boolean lb = b.equalsIgnoreCase(leader);
            if (la != lb) {
                return la ? -1 : 1;
            }
            return a.compareToIgnoreCase(b);
        });
        // 显示名优先用真名（计分板里存的是 scoreboardName，一般就是名字）
        return out;
    }

    // ===== 邀请 / 同意 / 拒绝 =====

    public static boolean invite(ServerPlayer actor, ServerPlayer target) {
        if (actor == null || target == null || actor == target) {
            return false;
        }
        if (target.level() != actor.level() || actor.distanceTo(target) > INVITE_RANGE) {
            actor.displayClientMessage(Component.literal("邀请失败：对方不在 " + (int) INVITE_RANGE + " 格内")
                    .withStyle(net.minecraft.ChatFormatting.RED), true);
            return false;
        }
        // 队里谁都能拉人（以前只放队长，队员想拉人只能干看着）
        PlayerTeam myTeam = teamOf(actor);
        PlayerTeam targetTeam = teamOf(target);
        // 只剩一个人的队伍已经不算队伍了：这种情况下被邀请的人照常收邀请
        if (targetTeam != null && targetTeam.getPlayers().size() > 1) {
            actor.displayClientMessage(Component.literal("对方已经在队伍里了")
                    .withStyle(net.minecraft.ChatFormatting.RED), true);
            return false;
        }
        // 一个人待在队里（幽灵队长 / 别人都退了）= 不算队伍，按"自己新建队"算
        boolean soloTeam = myTeam != null && myTeam.getPlayers().size() <= 1;
        String leader = (myTeam == null || soloTeam) ? actor.getName().getString() : leaderName(myTeam);
        if (myTeam != null && myTeam.getPlayers().size() >= maxSize()) {
            actor.displayClientMessage(Component.literal("队伍满了（上限 " + maxSize() + " 人）")
                    .withStyle(net.minecraft.ChatFormatting.RED), true);
            return false;
        }
        INVITES.put(target.getUUID(),
                new Invite(actor.getName().getString(), leader, actor.level().getGameTime() + INVITE_TICKS));
        target.displayClientMessage(Component.literal("监视者：" + actor.getName().getString()
                + " 邀请你加入队伍 · 打开九尾面板 → 队伍 页同意"), true);
        target.displayClientMessage(Component.literal(actor.getName().getString()
                + " 邀请你加入队伍，30 秒内有效（九尾面板 → 队伍）"), false);
        actor.displayClientMessage(Component.literal("已向 " + target.getName().getString() + " 发出邀请")
                .withStyle(net.minecraft.ChatFormatting.GREEN), true);
        sync(target);
        return true;
    }

    /** 收到的邀请（没过期才返回，给面板显示用） */
    public static Invite pendingInvite(ServerPlayer player) {
        Invite inv = INVITES.get(player.getUUID());
        if (inv == null) {
            return null;
        }
        if (player.level().getGameTime() > inv.expireAt()) {
            INVITES.remove(player.getUUID());
            return null;
        }
        return inv;
    }

    public static String pendingInviteFrom(ServerPlayer player) {
        Invite inv = pendingInvite(player);
        return inv == null ? "" : inv.fromName();
    }

    public static int pendingInviteSeconds(ServerPlayer player) {
        Invite inv = pendingInvite(player);
        if (inv == null) {
            return 0;
        }
        return (int) Math.max(0, (inv.expireAt() - player.level().getGameTime()) / 20L);
    }

    /** 同意：真正把人拉进计分板队伍，并播一句台词 */
    public static boolean accept(ServerPlayer player) {
        Invite inv = pendingInvite(player);
        if (inv == null) {
            player.displayClientMessage(Component.literal("没有待处理的邀请（或已过期）")
                    .withStyle(net.minecraft.ChatFormatting.RED), true);
            return false;
        }
        INVITES.remove(player.getUUID());
        MinecraftServer server = player.getServer();
        if (server == null) {
            return false;
        }
        Scoreboard sb = server.getScoreboard();
        ServerPlayer leaderPlayer = server.getPlayerList().getPlayerByName(inv.leaderName());
        PlayerTeam team = leaderPlayer == null ? null : teamOf(leaderPlayer);
        if (team == null) {
            // 队长离线 / 队伍已经在重启后没了：按队长的名字重建一支，把人放进去
            String tname = (PREFIX + inv.leaderName()).toLowerCase(Locale.ROOT);
            if (tname.length() > 16) {
                tname = tname.substring(0, 16);
            }
            PlayerTeam existing = sb.getPlayerTeam(tname);
            team = existing != null ? existing : sb.addPlayerTeam(tname);
            team.setDisplayName(Component.literal(inv.leaderName()));
            markAsSquad(team);
            if (leaderPlayer != null) {
                sb.addPlayerToTeam(leaderPlayer.getScoreboardName(), team);
            }
        }
        if (team.getPlayers().size() >= maxSize()) {
            player.displayClientMessage(Component.literal("队伍已经满员了（上限 " + maxSize() + " 人）")
                    .withStyle(net.minecraft.ChatFormatting.RED), true);
            return false;
        }
        net.minecraft.world.scores.Team oldRaw = player.getTeam();
        if (oldRaw instanceof PlayerTeam old && old != team) {
            sb.removePlayerFromTeam(player.getScoreboardName(), old);
            if (old.getPlayers().isEmpty()) {
                sb.removePlayerTeam(old);
            }
        }
        sb.addPlayerToTeam(player.getScoreboardName(), team);
        markAsSquad(team);
        String joined = player.getName().getString();
        sayToTeam(server, team, inv.leaderName() + "：" + pick(JOIN_LINES), net.minecraft.ChatFormatting.AQUA);
        LOG.info("[队伍] {} 同意加入 {} 的队伍（现在 {} 人）", joined, inv.leaderName(), team.getPlayers().size());
        syncAll(server);
        return true;
    }

    public static boolean decline(ServerPlayer player) {
        if (INVITES.remove(player.getUUID()) == null) {
            return false;
        }
        player.displayClientMessage(Component.literal("已拒绝邀请").withStyle(net.minecraft.ChatFormatting.GRAY), true);
        sync(player);
        return true;
    }

    /** 退出：从队伍里摘掉，空了就把队伍删了；播一句台词 */
    public static boolean leave(ServerPlayer player) {
        PlayerTeam team = teamOf(player);
        if (team == null || player.getServer() == null) {
            player.displayClientMessage(Component.literal("你现在不在队伍里").withStyle(net.minecraft.ChatFormatting.GRAY), true);
            // 客户端可能还挂着旧名单（比如刚被踢 / 换过存档），这里顺手推一条空状态让它消失
            sync(player);
            return false;
        }
        MinecraftServer server = player.getServer();
        Scoreboard sb = server.getScoreboard();
        String name = player.getName().getString();
        boolean wasLeader = name.equalsIgnoreCase(leaderName(team));
        sb.removePlayerFromTeam(player.getScoreboardName(), team);
        sayToTeam(server, team, name + "：" + pick(LEAVE_LINES), net.minecraft.ChatFormatting.GRAY);
        // 队长自己走了、还有人留下：队长当场换人（以前只有掉线才会交接）
        if (wasLeader && team.getPlayers().size() > 1) {
            handOver(server, team, name);
        }
        // 走完只剩一个人也保留队伍（队员临时掉线/换人时别把保护链断掉）
        sync(player);      // 自己的空状态先发（左下角名单立刻消失）
        syncAll(server);   // 剩下的人重排
        LOG.info("[队伍] {} 退出 {}（剩 {} 人）", name, leaderName(team), team.getPlayers().size());
        return true;
    }

    /**
     * 只剩一个人（或空）就把这支队伍拆掉：把最后那个人摘出计分板队伍、删队伍。
     * 一个人不算队伍，这样"我一个人在队里却邀请不了人 / 别人说我已在队伍中"就不会再出现。
     */
    private static void dissolveIfAlone(MinecraftServer server, Scoreboard sb, PlayerTeam team) {
        // 保留给调试用：真正的清理规则是"队伍空了才删"（见 tickOffline）
        if (team == null || team.getPlayers().size() > 1) {
            return;
        }
        for (String n : new ArrayList<>(team.getPlayers())) {
            sb.removePlayerFromTeam(n, team);
            ServerPlayer p = server.getPlayerList().getPlayerByName(n);
            if (p != null) {
                p.displayClientMessage(Component.literal("队伍只剩你一个人，已自动解散")
                        .withStyle(net.minecraft.ChatFormatting.GRAY), true);
            }
        }
        sb.removePlayerTeam(team);
        LOG.info("[队伍] 队伍 {} 只剩不到 2 人，已解散", team.getName());
    }

    /** 踢人：队长 + OP */
    public static boolean kick(ServerPlayer actor, String targetName) {
        if (actor == null || actor.getServer() == null) {
            return false;
        }
        PlayerTeam team = teamOf(actor);
        if (team == null) {
            actor.displayClientMessage(Component.literal("你不在队伍里").withStyle(net.minecraft.ChatFormatting.RED), true);
            return false;
        }
        if (!isLeader(actor, team) && !actor.hasPermissions(2)) {
            actor.displayClientMessage(Component.literal("只有队长或 OP 能踢人")
                    .withStyle(net.minecraft.ChatFormatting.RED), true);
            return false;
        }
        String victim = findMemberName(team, targetName);
        if (victim == null) {
            actor.displayClientMessage(Component.literal("队伍里没有这个人：" + targetName)
                    .withStyle(net.minecraft.ChatFormatting.RED), true);
            return false;
        }
        if (victim.equalsIgnoreCase(leaderName(team)) && !actor.hasPermissions(2)) {
            actor.displayClientMessage(Component.literal("队长不能被踢，先自己退队")
                    .withStyle(net.minecraft.ChatFormatting.RED), true);
            return false;
        }
        MinecraftServer server = actor.getServer();
        Scoreboard sb = server.getScoreboard();
        sb.removePlayerFromTeam(victim, team);
        sayToTeam(server, team, victim + "：" + pick(LEAVE_LINES), net.minecraft.ChatFormatting.GRAY);
        ServerPlayer online = server.getPlayerList().getPlayerByName(victim);
        if (online != null) {
            online.displayClientMessage(Component.literal("你被 " + actor.getName().getString() + " 移出队伍")
                    .withStyle(net.minecraft.ChatFormatting.GRAY), true);
            sync(online);   // 被踢的人左下角名单要立刻消失
        }
        syncAll(server);
        return true;
    }

    // ===== 同步给客户端（面板 / HUD 用） =====

    public static void syncAll(MinecraftServer server) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            sync(p);
        }
    }

    public static void sync(ServerPlayer player) {
        if (player == null) {
            return;
        }
        PlayerTeam team = teamOf(player);
        List<String> names = memberNames(team);
        // 名字之外还要采血量 / 护甲板：护甲板只在服务端有，远端队员客户端连实体都没有
        java.util.List<com.ziyete.jiuwei.network.JiuweiNetwork.SquadRow> rows = new java.util.ArrayList<>();
        net.minecraft.server.MinecraftServer server = player.getServer();
        for (String n : names) {
            ServerPlayer sp = server == null ? null : server.getPlayerList().getPlayerByName(n);
            if (sp == null) {
                rows.add(new com.ziyete.jiuwei.network.JiuweiNetwork.SquadRow(n, 0.0F, 0.0F, 0, 0, false));
                continue;
            }
            rows.add(new com.ziyete.jiuwei.network.JiuweiNetwork.SquadRow(n,
                    sp.getHealth(), sp.getMaxHealth(),
                    com.ziyete.jiuwei.link.ArmorPlates.getCurrent(sp),
                    com.ziyete.jiuwei.link.ArmorPlates.getMax(sp) * com.ziyete.jiuwei.link.ArmorPlates.PER_PLATE,
                    !sp.isDeadOrDying()));
        }
        com.ziyete.jiuwei.network.JiuweiNetwork.sendSquad(player,
                leaderName(team), rows, maxSize(), pendingInviteFrom(player), pendingInviteSeconds(player));
    }

    // ===== 掉线自动清理 / 队长交接 =====

    /** 掉线多少 tick 后移出队伍（20 tick = 1 秒，1200 = 60 秒） */
    private static final long OFFLINE_TICKS = 1200L;
    /** 掉线 30 秒先喊一声，让其余队员知道有人要没了 */
    private static final long OFFLINE_WARN_TICKS = 600L;

    /** 名字（小写） -> 掉线记录 */
    private record Offline(String name, long since, boolean warned) {}
    private static final Map<String, Offline> OFFLINE = new HashMap<>();

    /**
     * 每秒跑一遍：谁掉线超过 60 秒就移出队伍；掉线的是队长就把队长随机交给还在线的队员。
     * 只认 "jw_" 开头的队伍，别人用计分板建的队不碰。
     */
    public static void tickOffline(MinecraftServer server) {
        if (server == null) {
            return;
        }
        long now = server.overworld().getGameTime();
        Scoreboard sb = server.getScoreboard();
        for (PlayerTeam team : new ArrayList<>(sb.getPlayerTeams())) {
            if (!team.getName().startsWith(PREFIX)) {
                continue;
            }
            // 友伤开关每轮都补一遍（老存档 / 别人手动 /team 改过也能自愈）
            markAsSquad(team);
            for (String n : new ArrayList<>(team.getPlayers())) {
                String key = n.toLowerCase(Locale.ROOT);
                // 在线的人：清掉掉线记录
                if (server.getPlayerList().getPlayerByName(n) != null) {
                    OFFLINE.remove(key);
                    continue;
                }
                Offline off = OFFLINE.get(key);
                if (off == null) {
                    OFFLINE.put(key, new Offline(n, now, false));
                    LOG.info("[队伍] {} 掉线，开始 60 秒倒计时（队 {}）", n, team.getName());
                    continue;
                }
                long elapsed = now - off.since();
                if (elapsed < 0L) {
                    // 服务器重启 / 时间回退
                    OFFLINE.put(key, new Offline(n, now, false));
                    continue;
                }
                if (!off.warned() && elapsed >= OFFLINE_WARN_TICKS) {
                    OFFLINE.put(key, new Offline(n, off.since(), true));
                    sayToTeam(server, team, n + " 掉线 30 秒了，60 秒不回来就自动离队",
                            net.minecraft.ChatFormatting.YELLOW);
                }
                if (elapsed < OFFLINE_TICKS) {
                    continue;
                }
                // 到点：先处理队长交接，再把人摘掉
                if (n.equalsIgnoreCase(leaderName(team))) {
                    handOver(server, team, n);
                }
                sb.removePlayerFromTeam(n, team);
                OFFLINE.remove(key);
                LOG.info("[队伍] {} 掉线满 60 秒，已移出 {}（剩 {} 人）", n, team.getName(),
                        team.getPlayers().size());
            }
            // 队伍空了才删；只剩一个人时**保留**队伍：
            // 之前是"剩一个人立刻解散"，结果队友一退/一掉线，队伍关系整个消失，
            // 友伤保护、九尾不咬队友、蓝框全都跟着失效（玩家看到的就是"又有友伤了"）。
            // 单人队的显示/HUD 已经在客户端隐藏，也不会再拦"邀请入队"，留着没副作用。
            if (team.getPlayers().isEmpty()) {
                sb.removePlayerTeam(team);
                LOG.info("[队伍] 队伍 {} 已空，解散", team.getName());
            }
        }
    }

    /** 队长掉线：随机把队长交给队员（优先在线的），并在队里播一句台词 */
    private static void handOver(MinecraftServer server, PlayerTeam team, String oldLeader) {
        List<String> online = new ArrayList<>();
        List<String> others = new ArrayList<>();
        for (String n : team.getPlayers()) {
            if (n.equalsIgnoreCase(oldLeader)) {
                continue;
            }
            others.add(n);
            if (server.getPlayerList().getPlayerByName(n) != null) {
                online.add(n);
            }
        }
        List<String> pool = online.isEmpty() ? others : online;
        if (pool.isEmpty()) {
            return;
        }
        String newLeader = pool.get((int) (Math.random() * pool.size()));
        team.setDisplayName(Component.literal(newLeader));
        sayToTeam(server, team, newLeader + "：" + pick(TAKEOVER_LINES), net.minecraft.ChatFormatting.AQUA);
        LOG.info("[队伍] 队长 {} 走了，队长交给 {}", oldLeader, newLeader);
    }

    // ===== 工具 =====

    private static String findMemberName(PlayerTeam team, String targetName) {
        for (String n : team.getPlayers()) {
            if (n.equalsIgnoreCase(targetName)) {
                return n;
            }
        }
        return null;
    }

    private static void sayToTeam(MinecraftServer server, PlayerTeam team, String line, net.minecraft.ChatFormatting color) {
        Component c = Component.literal(line).withStyle(color);
        for (String n : team.getPlayers()) {
            ServerPlayer p = server.getPlayerList().getPlayerByName(n);
            if (p != null) {
                p.sendSystemMessage(c);
                p.displayClientMessage(c, true);
            }
        }
    }

    private static final String[] JOIN_LINES = {
            "我们队伍越来越强大", "又多一个能打的", "这下稳了", "并肩子，走", "人齐了，干他们"
    };
    private static final String[] LEAVE_LINES = {
            "我对这个队伍太失望了", "散了散了", "各走各的吧", "这队待不下去了", "我另找活路"
    };
    /** 队长掉线时，接任者说的话 */
    private static final String[] TAKEOVER_LINES = {
            "队长不在，我来带", "现在队伍由我指挥", "跟我走，别散", "队长没了，都听我的", "接上队长的位置了"
    };

    private static String pick(String[] pool) {
        return pool[(int) (Math.random() * pool.length)];
    }

    /** 给命令用：把玩家名安全地转成小写比对 */
    public static String norm(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).trim();
    }
}

