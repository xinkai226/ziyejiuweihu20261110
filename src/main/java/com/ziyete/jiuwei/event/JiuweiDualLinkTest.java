package com.ziyete.jiuwei.event;

import com.mojang.logging.LogUtils;
import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import com.ziyete.jiuwei.link.FoxBinding;
import com.ziyete.jiuwei.link.LinkState;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;

import java.util.List;

/**
 * 双人链接自测（只在环境变量 JIUWEI_DUALLINK=1 时生效）：
 * 两名玩家都建好一只自己的九尾并进入合体态，然后每 3 秒把"每只九尾贴在谁身上、
 * 隐身没隐身"打出来。用来确认多人时两只九尾不会互相串。
 *
 * 配合 QuestSelfTest 的 JIUWEI_SELFTEST=linkonly + -PublishPort 使用：
 * 主机开局域网，第二台客户端连进来，这里再给两边各建一只。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class JiuweiDualLinkTest {

    private static final Logger LOG = LogUtils.getLogger();
    private static final boolean ENABLED = "1".equals(System.getenv("JIUWEI_DUALLINK"));

    private static int t;
    private static boolean armed;
    private static int beat;
    private static boolean chantIsolated;

    private JiuweiDualLinkTest() {}

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (!ENABLED || event.phase != TickEvent.Phase.END) {
            return;
        }
        List<ServerPlayer> players = event.getServer().getPlayerList().getPlayers();
        if (players.size() < 2) {
            return;
        }
        // 等两边都加载完（第二个人刚连进来时实体还没同步）
        if (++t < 150) {
            return;
        }
        if (!armed) {
            armed = true;
            for (ServerPlayer p : players) {
                setup(p);
            }
            LOG.info("[双链测] {} 名玩家都建好九尾并进入合体态", players.size());
        }
        if (++beat % 60 == 0) {
            for (ServerPlayer p : players) {
                // 自测期间强制维持合体态（QuestSelfTest 的 autotest 会把旧九尾清掉、顺带断链，
                // 不这样兜一下，观察窗口里链接会莫名其妙消失）
                if (!chantIsolated || "Tester".equals(p.getScoreboardName())) {
                    if (FoxBinding.findAnywhere(p) == null) {
                        setup(p);
                    } else if (!p.getPersistentData().getBoolean(LinkState.TAG_LINKED)) {
                        LinkState.setLinked(p, true);
                    }
                }
                JiuweiFoxEntity f = FoxBinding.findAnywhere(p);
                if (f == null) {
                    LOG.info("[双链测] {} 名下没有九尾", p.getScoreboardName());
                    continue;
                }
                LOG.info("[双链测] {} 九尾={} 距离={} 隐身={} noai={} 九尾位置=({},{},{}) 玩家位置=({},{},{}) 速度=({},{},{}) 载具={} 倒地={}",
                        p.getScoreboardName(), f.getUUID().toString().substring(0, 8),
                        String.format("%.2f", Math.sqrt(f.distanceToSqr(p.getX(), p.getY(), p.getZ()))),
                        f.isInvisible(), f.isNoAi(),
                        String.format("%.1f", f.getX()), String.format("%.1f", f.getY()),
                        String.format("%.1f", f.getZ()),
                        String.format("%.2f", p.getX()), String.format("%.2f", p.getY()),
                        String.format("%.2f", p.getZ()),
                        String.format("%.3f", p.getDeltaMovement().x),
                        String.format("%.3f", p.getDeltaMovement().y),
                        String.format("%.3f", p.getDeltaMovement().z),
                        p.getVehicle() == null ? "无" : p.getVehicle().getType().toString(),
                        com.ziyete.jiuwei.link.Downed.isDowned(p));
            }
        }
        // 吟唱救队友自测（JIUWEI_CHANTTEST=1），两段：
        // 阶段1 两人同队 → 应该被拉起；阶段2 把队友踢出队伍 → 不应该被拉起（只救队友）
        if ("1".equals(System.getenv("JIUWEI_CHANTTEST")) && beat == 300) {
            ServerPlayer host = players.get(0);
            ServerPlayer mate = players.get(1);
            putInSameSquad(host, mate);
            // 隔离变量：先把队友的九尾收走，否则他一倒地，自己的九尾守卫吟唱会先把他拉起来，
            // 测不到"主人主动吟唱跨 60 格救人"这条路径
            chantIsolated = true;
            LinkState.setLinked(mate, false);
            JiuweiFoxEntity mf = FoxBinding.findAnywhere(mate);
            if (mf != null) {
                mf.discard();
            }
            FoxBinding.clear(mate);
            mate.teleportTo(host.getX() + 60.0D, host.getY(), host.getZ());
            com.ziyete.jiuwei.link.Downed.enter(mate);
            LOG.info("[吟唱测] 阶段1（同队）队友九尾已收走，倒地并挪到 {} 格，主人开始吟唱",
                    String.format("%.1f", mate.distanceTo(host)));
            com.ziyete.jiuwei.skill.JiuweiSkills.startChant(host);
        }
        if ("1".equals(System.getenv("JIUWEI_CHANTTEST")) && beat >= 300 && beat <= 620) {
            // 吟唱要求主体处于合体态（JiuweiSkills.tick 里 !isLinked 会直接清掉读条），
            // 这里每 tick 兜一下，避免读条被中途清掉导致"根本没唱完"
            if (!players.get(0).getPersistentData().getBoolean(LinkState.TAG_LINKED)) {
                LinkState.setLinked(players.get(0), true);
            }
        }
        if ("1".equals(System.getenv("JIUWEI_CHANTTEST")) && beat == 380) {
            ServerPlayer host = players.get(0);
            LOG.info("[吟唱测] 阶段1 中途：主人 chant={} linked={} 队友倒地={} 距离={}",
                    host.getPersistentData().getInt(LinkState.TAG_CHANT),
                    host.getPersistentData().getBoolean(LinkState.TAG_LINKED),
                    com.ziyete.jiuwei.link.Downed.isDowned(players.get(1)),
                    String.format("%.1f", players.get(1).distanceTo(host)));
        }
        if ("1".equals(System.getenv("JIUWEI_CHANTTEST")) && beat == 430) {
            ServerPlayer host = players.get(0);
            ServerPlayer mate = players.get(1);
            LOG.info("[吟唱测] 阶段1 结果（同队应被救）：队友倒地={} 血={}/{} 距离={} 格 · 主人 chant={} · 队伍={}",
                    com.ziyete.jiuwei.link.Downed.isDowned(mate),
                    String.format("%.1f", mate.getHealth()), String.format("%.1f", mate.getMaxHealth()),
                    String.format("%.1f", mate.distanceTo(host)),
                    host.getPersistentData().getInt(LinkState.TAG_CHANT),
                    teamName(host));
        }
        if ("1".equals(System.getenv("JIUWEI_CHANTTEST")) && beat == 480) {
            ServerPlayer host = players.get(0);
            ServerPlayer mate = players.get(1);
            // 阶段2：把队友踢出队伍（主人还在 jw_ 队里），再倒地 + 再吟唱
            net.minecraft.world.scores.PlayerTeam team = com.ziyete.jiuwei.link.SquadTeams.teamOf(host);
            if (team != null && host.getServer() != null) {
                host.getServer().getScoreboard().removePlayerFromTeam(mate.getScoreboardName(), team);
            }
            mate.teleportTo(host.getX() + 60.0D, host.getY(), host.getZ());
            com.ziyete.jiuwei.link.Downed.enter(mate);
            LOG.info("[吟唱测] 阶段2（非同队）队友已踢出队伍，再次倒地并挪到 {} 格，主人开始吟唱",
                    String.format("%.1f", mate.distanceTo(host)));
            com.ziyete.jiuwei.skill.JiuweiSkills.startChant(host);
        }
        if ("1".equals(System.getenv("JIUWEI_CHANTTEST")) && beat == 610) {
            ServerPlayer host = players.get(0);
            ServerPlayer mate = players.get(1);
            LOG.info("[吟唱测] 阶段2 结果（非同队不该被救）：队友倒地={} 血={}/{}/ 距离={} 格 · 主人 chant={} · 队友队伍={}",
                    com.ziyete.jiuwei.link.Downed.isDowned(mate),
                    String.format("%.1f", mate.getHealth()), String.format("%.1f", mate.getMaxHealth()),
                    String.format("%.1f", mate.distanceTo(host)),
                    host.getPersistentData().getInt(LinkState.TAG_CHANT),
                    teamName(mate));
        }
    }

    /** 自测用：临时凑一支 jw_ 队，把两个人塞进去（只有 host 当队长） */
    private static String teamName(ServerPlayer p) {
        net.minecraft.world.scores.PlayerTeam t = com.ziyete.jiuwei.link.SquadTeams.teamOf(p);
        return t == null ? "无" : t.getName();
    }

    private static void putInSameSquad(ServerPlayer a, ServerPlayer b) {
        if (a.getServer() == null) {
            return;
        }
        net.minecraft.world.scores.Scoreboard sb = a.getServer().getScoreboard();
        net.minecraft.world.scores.PlayerTeam team = sb.getPlayerTeam("jw_selftest");
        if (team == null) {
            team = sb.addPlayerTeam("jw_selftest");
            team.setDisplayName(net.minecraft.network.chat.Component.literal(a.getName().getString()));
        }
        com.ziyete.jiuwei.link.SquadTeams.markAsSquad(team);
        sb.addPlayerToTeam(a.getScoreboardName(), team);
        sb.addPlayerToTeam(b.getScoreboardName(), team);
        LOG.info("[吟唱测] 已组队 {}：{}", team.getName(), team.getPlayers());
    }

    private static void setup(ServerPlayer p) {
        if (!(p.level() instanceof ServerLevel level)) {
            return;
        }
        JiuweiFoxEntity f = FoxBinding.getBound(p);
        if (f == null) {
            f = JiuweiMod.JIUWEI_FOX.get().create(level);
            if (f == null) {
                return;
            }
            f.moveTo(p.getX() + 2.0D, p.getY(), p.getZ(), p.getYRot(), 0.0F);
            level.addFreshEntity(f);
            f.tame(p);
            FoxBinding.bind(p, f);
        }
        LinkState.setLinked(p, true);
    }
}
