package com.ziyete.jiuwei.worldgen;

import com.ziyete.jiuwei.link.SquadTeams;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.scores.PlayerTeam;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 辐射区进场闸门：紫信标右键 / F 键发起，队伍要全员在 {@value #CONFIRM_SECONDS} 秒内确认，
 * 全部确认后 {@value #COUNTDOWN_SECONDS} 秒倒计时传送；没齐就自动取消。
 *
 * <p>单人不组队时不用走确认，直接在 10 秒后传进去。
 * <p>确认/取消都走聊天可点按钮（{@code /jiuwei radenter yes|no}），不弹 GUI，免得和面板抢键位。
 */
public final class RadEntry {

    /** 确认窗口（秒） */
    public static final int CONFIRM_SECONDS = 30;
    /** 全员确认后的倒计时（秒） */
    public static final int COUNTDOWN_SECONDS = 10;

    private static final class Req {
        final Set<UUID> all = new HashSet<>();
        final Set<UUID> yes = new HashSet<>();
        net.minecraft.server.MinecraftServer server;
        long deadline;
        long teleportAt = -1L;
    }

    private static final Map<String, Req> REQS = new HashMap<>();

    private RadEntry() {}

    // ===== 发起 =====

    /** 紫信标交互入口。返回 true 表示受理了（单人直接倒数 / 队伍已发确认）。 */
    public static boolean request(ServerPlayer player) {
        if (player.level().dimension().equals(com.ziyete.jiuwei.command.JiuweiCommands.RAD_DIM)) {
            player.displayClientMessage(Component.literal("§7你已经在辐射区里了"), true);
            return false;
        }
        long now = player.level().getGameTime();
        PlayerTeam team = SquadTeams.teamOf(player);
        String key;
        Req req = new Req();
        if (team == null || team.getPlayers().size() <= 1) {
            key = "solo:" + player.getUUID();
            req.all.add(player.getUUID());
            req.yes.add(player.getUUID());
        } else {
            key = "team:" + team.getName();
            ServerLevel level = player.serverLevel();
            for (String name : new ArrayList<>(team.getPlayers())) {
                ServerPlayer mate = level.getServer().getPlayerList().getPlayerByName(name);
                if (mate != null) {
                    req.all.add(mate.getUUID());
                }
            }
            req.all.add(player.getUUID());
        }
        req.deadline = now + CONFIRM_SECONDS * 20L;
        req.server = player.getServer();
        REQS.put(key, req);

        if (req.yes.size() >= req.all.size()) {
            startCountdown(key, req, now);
            return true;
        }
        player.sendSystemMessage(Component.literal(
                "§5☢ 你发起了进场请求，§b" + CONFIRM_SECONDS + " §5秒内全队都要确认"));
        broadcast(req, Component.literal("§5☢ §e" + player.getName().getString()
                + " §5想进辐射区，全队确认后才开门（" + CONFIRM_SECONDS + " 秒内）"));
        sendPrompt(req);
        return true;
    }

    // ===== 确认 / 取消 =====

    /** yes=false 表示取消；返回 true 表示这次点击真的起作用了 */
    public static boolean answer(ServerPlayer player, boolean yes) {
        String key = findKey(player.getUUID());
        if (key == null) {
            player.displayClientMessage(Component.literal("§7没有待确认的进场请求"), true);
            return false;
        }
        Req req = REQS.get(key);
        if (req == null || req.teleportAt > 0) {
            player.displayClientMessage(Component.literal("§7已经开始倒计时了，改不了"), true);
            return false;
        }
        if (!yes) {
            REQS.remove(key);
            broadcast(req, Component.literal("§c☢ 进场取消：§e" + player.getName().getString()
                    + "§c 点了取消"));
            return true;
        }
        if (!req.yes.add(player.getUUID())) {
            player.displayClientMessage(Component.literal("§7你已经确认过了，等队友"), true);
            return false;
        }
        int need = req.all.size() - req.yes.size();
        if (need > 0) {
            broadcast(req, Component.literal("§a✔ §e" + player.getName().getString()
                    + "§a 已确认，还差 §b" + need + " §a人"));
            return true;
        }
        startCountdown(key, req, player.level().getGameTime());
        return true;
    }

    private static void startCountdown(String key, Req req, long now) {
        req.teleportAt = now + COUNTDOWN_SECONDS * 20L;
        broadcast(req, Component.literal("§5☢ 全员确认完毕，§b" + COUNTDOWN_SECONDS + " §5秒后进场"));
    }

    // ===== 推进 =====

    /** 由维度 tick 调用（只处理主世界，信标只认主世界） */
    public static void tick(ServerLevel level) {
        if (!level.dimension().equals(net.minecraft.world.level.Level.OVERWORLD) || REQS.isEmpty()) {
            return;
        }
        long now = level.getGameTime();
        List<String> done = new ArrayList<>();
        for (Map.Entry<String, Req> e : REQS.entrySet()) {
            String key = e.getKey();
            Req req = e.getValue();
            if (req.teleportAt > 0) {
                if (now >= req.teleportAt) {
                    done.add(key);
                    teleport(req, level);
                } else if (now % 20 == 0) {
                    int left = (int) Math.ceil((req.teleportAt - now) / 20.0D);
                    actionbar(req, "§5☢ 进场倒计时 §e" + left + " §5秒");
                }
                continue;
            }
            if (now > req.deadline) {
                done.add(key);
                broadcast(req, Component.literal("§c☢ 进场取消：时间到还没全员确认"));
            }
        }
        for (String key : done) {
            REQS.remove(key);
        }
    }

    private static void teleport(Req req, ServerLevel level) {
        int moved = 0;
        for (UUID id : req.yes) {
            ServerPlayer p = level.getServer().getPlayerList().getPlayer(id);
            if (p == null) {
                continue;
            }
            if (com.ziyete.jiuwei.command.JiuweiCommands.enterRad(p)) {
                moved++;
            }
        }
        broadcast(req, Component.literal("§5☢ 进场完成：§b" + moved + " §5人被送进辐射区"));
    }

    // ===== 工具 =====

    private static String findKey(UUID id) {
        for (Map.Entry<String, Req> e : REQS.entrySet()) {
            if (e.getValue().all.contains(id)) {
                return e.getKey();
            }
        }
        return null;
    }

    private static Collection<ServerPlayer> online(Req req) {
        List<ServerPlayer> list = new ArrayList<>();
        if (req.server == null) {
            return list;
        }
        for (UUID id : req.all) {
            ServerPlayer p = req.server.getPlayerList().getPlayer(id);
            if (p != null) {
                list.add(p);
            }
        }
        return list;
    }

    private static void broadcast(Req req, Component msg) {
        for (ServerPlayer p : online(req)) {
            p.sendSystemMessage(msg);
        }
    }

    private static void actionbar(Req req, String text) {
        for (ServerPlayer p : online(req)) {
            p.displayClientMessage(Component.literal(text), true);
        }
    }

    private static void sendPrompt(Req req) {
        for (ServerPlayer p : online(req)) {
            p.sendSystemMessage(Component.literal("[✔ 确认进场]")
                    .withStyle(style -> style.withColor(ChatFormatting.GREEN)
                            .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND,
                                    "/jiuwei radenter yes"))));
            p.sendSystemMessage(Component.literal("[✘ 取消]")
                    .withStyle(style -> style.withColor(ChatFormatting.RED)
                            .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND,
                                    "/jiuwei radenter no"))));
        }
    }
}
