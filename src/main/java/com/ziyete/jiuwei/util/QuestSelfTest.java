package com.ziyete.jiuwei.util;

import com.mojang.logging.LogUtils;
import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;

/**
 * 只在启动环境变量 JIUWEI_SELFTEST=1 时才干活的自测：
 * 进世界 6 秒后自动下发一张据点任务，并把玩家挪到据点外 8 格、抬头 20 度，
 * 用来验证「任务面板卡 + 信标光柱」是不是真的画出来了。
 *
 * 正式包里玩家正常启动时没有这个环境变量，什么都不会发生。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID)
public final class QuestSelfTest {

    private static final Logger LOG = LogUtils.getLogger();

    private static ServerPlayer player;
    private static int timer = -1;
    /** 第二阶段：猎杀任务下单后再等 10 秒，自动把目标打死，验证结算发奖 */
    private static int killTimer = -1;
    /** 当前自测是不是"运输"单：到点了就把玩家挪到目的地，而不是杀怪 */
    private static boolean deliverMode;
    /** 当前自测是不是"破坏"单；sabotageFuel 时 35 秒后自动把三个点全点了，验结算 */
    private static boolean sabotageMode;
    private static boolean sabotageFuel;
    /** deliverfake：不放接单人过去，改成塞一个"模拟队员"到目的地，验"队员完成也算数" */
    private static boolean fakeMateMode;
    /** votefake：接单人点取消 -> 1/2 不撤；模拟队员投同意 -> 2/2 撤单，验投票门槛 */
    private static boolean voteFakeMode;
    /** votesolo：单人点取消 —— 不该进投票，应该立刻撤单 */
    private static boolean soloVoteMode;
    private static int voteStage;
    private static int voteDelay;
    private static ServerPlayer fakeMate;
    /** 双客户端自测：把单机世界开成局域网（-Djiuwei.publishport=25577），第二台客户端才能连进来 */
    private static final int PUBLISH_PORT = Integer.getInteger("jiuwei.publishport", 0);
    private static boolean published;

    private QuestSelfTest() {}

    @SubscribeEvent
    public static void onJoin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer sp)) {
            return;
        }
        // 第二台客户端连进来：不动主自测的计时器，只把他拉进自测队，当成真队员
        if (player != null && sp != player) {
            if (sp.getServer() != null) {
                var team = sp.getServer().getScoreboard().getPlayerTeam("jw_selftest");
                if (team != null) {
                    sp.getServer().getScoreboard().addPlayerToTeam(sp.getScoreboardName(), team);
                    LOG.info("[selftest] 第二名玩家 {} 已加入 {}，现在成员={}",
                            sp.getScoreboardName(), team.getName(), team.getPlayers());
                }
            }
            // 自测用：队员切成创造模式并挪到接单人旁边，免得被恐怖怪打死、把背包界面顶掉
            sp.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
            sp.teleportTo((ServerLevel) player.level(),
                    player.getX() + 2.0D, player.getY(), player.getZ() + 2.0D, 0.0F, 0.0F);
            LOG.info("[selftest] 第二名玩家已设为创造模式并挪到接单人旁边");
            return;
        }
        if (System.getenv("JIUWEI_SELFTEST") == null) {
            return;
        }
        player = sp;
        timer = 0;
        LOG.info("[selftest] 自测已武装，6 秒后下发据点任务");
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        // 双客户端自测：世界一进来就开局域网，日志里写出端口，第二台客户端照着连
        if (PUBLISH_PORT > 0 && !published && player != null && player.getServer() != null) {
            published = true;
            try {
                net.minecraft.server.MinecraftServer server = player.getServer();
                // 离线账号（--accessToken 0）进来会被"无效会话"踢掉：局域网必须关掉正版验证
                server.setUsesAuthentication(false);
                boolean ok = server.publishServer(net.minecraft.world.level.GameType.SURVIVAL, true, PUBLISH_PORT);
                LOG.info("[selftest] 已开局域网 port={} ok={}（客户端用 127.0.0.1:{} 进入）",
                        PUBLISH_PORT, ok, PUBLISH_PORT);
            } catch (Throwable t) {
                LOG.warn("[selftest] 开局域网失败：{}", t.toString());
            }
        }
        // 第二阶段：猎杀单等 35 秒把目标打死 / 运输单等 35 秒把玩家挪到目的地，验证结算发奖
        if (killTimer >= 0) {
            if (++killTimer >= 700) {
                killTimer = -1;
                ServerPlayer sp = player;
                if (sp != null) {
                    if (deliverMode) {
                        if (soloVoteMode) {
                            // 单人自测：点取消应当直接撤，不该出现投票提示
                            com.ziyete.jiuwei.dialogue.QuestCancelVote.request(sp);
                            LOG.info("[selftest] 单人取消已点（应直接撤单，不投票）");
                        } else if (voteFakeMode) {
                            // 队伍投票自测：先塞一个不干活的队员，再让接单人点取消（应为 1/2，不撤）
                            fakeMate = placeFakeMate(sp, sp.blockPosition().offset(4, 0, 0));
                            com.ziyete.jiuwei.dialogue.QuestCancelVote.request(sp);
                            voteStage = 1;
                            voteDelay = 60;
                            LOG.info("[selftest] 取消投票：接单人已发起，1 秒后模拟队员投票");
                        } else if (fakeMateMode) {
                            placeFakeMate(sp, null);
                        } else {
                            boolean arrived = com.ziyete.jiuwei.dialogue.DeliverQuest.selfTestArrive(sp);
                            LOG.info("[selftest] 自动送达={}", arrived);
                        }
                    } else if (sabotageMode) {
                        int n = com.ziyete.jiuwei.dialogue.SabotageQuest.selfTestIgniteAll(sp);
                        LOG.info("[selftest] 破坏自测：自动点了 {} 个点位", n);
                    } else {
                        boolean hit = com.ziyete.jiuwei.dialogue.HuntQuest.selfTestKill(sp);
                        LOG.info("[selftest] 自动击杀目标={}", hit);
                    }
                }
            }
            return;
        }
        // 取消投票自测：发起后 1 秒让"模拟队员"投同意，看门槛 2/2 是否真的撤单
        if (voteStage > 0) {
            if (--voteDelay <= 0) {
                if (voteStage == 1) {
                    voteStage = 2;
                    voteDelay = 60;
                    if (fakeMate != null) {
                        com.ziyete.jiuwei.dialogue.QuestCancelVote.vote(fakeMate);
                        LOG.info("[selftest] 模拟队员 {} 已投同意", fakeMate.getScoreboardName());
                    }
                } else {
                    voteStage = 0;
                }
            }
            return;
        }
        if (timer < 0) {
            return;
        }
        if (++timer < 120) {
            return;
        }
        timer = -1;
        ServerPlayer sp = player;
        if (sp == null || !(sp.level() instanceof ServerLevel level)) {
            return;
        }
        BlockPos phone = sp.blockPosition();
        String raw = System.getenv("JIUWEI_SELFTEST");
        // linkonly：只开局域网 + 让第二台客户端能进来（给双人链接自测用），不下任务
        if ("linkonly".equals(raw)) {
            LOG.info("[selftest] linkonly：只开局域网等第二台客户端，不下任务");
            return;
        }
        // 队伍自测：mode 以 "team" 结尾时先把玩家塞进一支 jw_ 队伍，
        // 让任务走一遍"队伍成员"的代码路径（成员解析 / 进度条名单 / 结算名单）
        boolean teamMode = raw != null && raw.endsWith("team") && raw.length() > 4;
        fakeMateMode = "deliverfake".equals(raw);
        voteFakeMode = "votefake".equals(raw);
        soloVoteMode = "votesolo".equals(raw);
        if (fakeMateMode || voteFakeMode) {
            teamMode = true;
        }
        String mode = fakeMateMode || voteFakeMode || soloVoteMode
                ? "deliver"
                : (teamMode ? raw.substring(0, raw.length() - 4) : raw);
        if (teamMode) {
            joinSelfTeam(sp);
        }
        // 话机自测：把玩家挪到最近一台模组话机西边 6 格，平视它
        if ("phone".equals(mode)) {
            BlockPos spot = com.ziyete.jiuwei.block.PhoneSpawner.firstSpot(level);
            if (spot == null) {
                LOG.info("[selftest] 话机自测：记录里还没有话机");
                return;
            }
            BlockPos stand = spot.offset(-6, 0, 0);
            BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, stand);
            sp.teleportTo(level, top.getX() + 0.5D, top.getY() + 1.0D, top.getZ() + 0.5D, -90.0F, 0.0F);
            LOG.info("[selftest] 话机自测：站在话机西边 6 格 话机={} 方块={}", spot, level.getBlockState(spot));
            return;
        }
        boolean hunt = "hunt".equals(mode);
        boolean deliver = "deliver".equals(mode);
        sabotageMode = "sabotage".equals(mode) || "sabotagefuel".equals(mode);
        sabotageFuel = "sabotagefuel".equals(mode);
        deliverMode = deliver;
        boolean ok = hunt
                ? com.ziyete.jiuwei.dialogue.HuntQuest.start(level, phone, sp)
                : (deliver
                ? com.ziyete.jiuwei.dialogue.DeliverQuest.start(level, phone, sp)
                : (sabotageMode
                ? com.ziyete.jiuwei.dialogue.SabotageQuest.start(level, phone, sp)
                : com.ziyete.jiuwei.dialogue.CaptureQuest.start(level, phone, sp)));
        LOG.info("[selftest] {} 任务下发={}", deliver ? "运输" : (hunt ? "猎杀"
                : (sabotageMode ? "破坏" : "据点")), ok);
        BlockPos c = hunt
                ? com.ziyete.jiuwei.dialogue.HuntQuest.LAST_POS
                : (deliver
                ? com.ziyete.jiuwei.dialogue.DeliverQuest.LAST_DEST
                : (sabotageMode
                ? (com.ziyete.jiuwei.dialogue.SabotageQuest.LAST_POINTS.isEmpty() ? null
                    : com.ziyete.jiuwei.dialogue.SabotageQuest.LAST_POINTS.get(0))
                : com.ziyete.jiuwei.dialogue.CaptureQuest.LAST_CENTER));
        if (!ok || c == null) {
            return;
        }
        // 破坏单站在 A 点西边 3 格、比 C4 高一格，低头 25 度：准星正好压在 C4 正面，方便验长按 F
        // 其他任务站 32 格外平视，把整根光柱收进画面
        if (sabotageMode) {
            // 自测：直接站到 C4 顶上低头 89 度正对 C4，准星必中，方便验长按 F
            sp.teleportTo(level, c.getX() + 0.5D, c.getY() + 1.0D, c.getZ() + 0.5D, -90.0F, 0.0F);
            sp.setYRot(-90.0F);
            sp.setXRot(89.0F);
            sp.setYHeadRot(-90.0F);
            net.minecraft.world.phys.HitResult hit = sp.pick(6.0D, 1.0F, false);
            LOG.info("[selftest] 站在 C4 顶上低头 89 度，点位={} 方块={} 准星={} 命中方块={}", c, level.getBlockState(c),
                    hit.getType(), hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK
                            ? ((net.minecraft.world.phys.BlockHitResult) hit).getBlockPos() : "无");
            if (sabotageFuel) {
                killTimer = 0;
            }
            return;
        }
        BlockPos side = c.offset(-32, 0, 0);
        BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, side);
        sp.teleportTo(level, top.getX() + 0.5D, top.getY() + 3.0D, top.getZ() + 0.5D, -90.0F, 0.0F);
        LOG.info("[selftest] 已把玩家送到任务点西边 32 格平视光柱，任务点={} 方块={}", c, level.getBlockState(c));
        if (hunt || deliver || sabotageFuel) {
            killTimer = 0;
        }
    }

    /**
     * 队伍自测：接单人留在原地不动，只在目的地塞一个"模拟队员"（FakePlayer）。
     *
     * 能验的就这一件事：运输任务的到达判定真的按"队伍成员"扫，而不是只认接单人。
     * 如果日志里出现"送达人=MateTest"，说明队员完成也算数这条分支真的通了。
     */
    private static ServerPlayer placeFakeMate(ServerPlayer sp, BlockPos at) {
        try {
            BlockPos dest = at != null ? at : com.ziyete.jiuwei.dialogue.DeliverQuest.selfTestDest(sp);
            if (dest == null) {
                LOG.warn("[selftest] 拿不到运输目的地，放弃模拟队员");
                return null;
            }
            ServerLevel level = (ServerLevel) sp.level();
            var fake = net.minecraftforge.common.util.FakePlayerFactory.get(level,
                    new com.mojang.authlib.GameProfile(
                            java.util.UUID.nameUUIDFromBytes("jiuwei_mate".getBytes()), "MateTest"));
            fake.moveTo(dest.getX() + 0.5D, dest.getY(), dest.getZ() + 0.5D, 0.0F, 0.0F);
            var sb = sp.getServer().getScoreboard();
            var team = sb.getPlayerTeam("jw_selftest");
            if (team != null) {
                sb.addPlayerToTeam("MateTest", team);
            }
            com.ziyete.jiuwei.dialogue.QuestTeam.TEST_MATES.add(fake);
            LOG.info("[selftest] 模拟队员 MateTest 已放到 {}，接单人 {} 仍在 {} 格外的原地",
                    dest, sp.getScoreboardName(),
                    (int) Math.sqrt(dest.distSqr(sp.blockPosition())));
            return fake;
        } catch (Throwable t) {
            LOG.warn("[selftest] 模拟队员放置失败：{}", t.toString());
            return null;
        }
    }

    /** 自测用：把玩家放进一支 jw_ 底色的队伍，让队伍任务分支真正跑到 */
    private static void joinSelfTeam(ServerPlayer sp) {
        try {
            var sb = sp.getServer().getScoreboard();
            var team = sb.getPlayerTeam("jw_selftest");
            if (team == null) {
                team = sb.addPlayerTeam("jw_selftest");
                team.setDisplayName(net.minecraft.network.chat.Component.literal("自测队"));
            }
            com.ziyete.jiuwei.link.SquadTeams.markAsSquad(team);
            sb.addPlayerToTeam(sp.getScoreboardName(), team);
            LOG.info("[selftest] 队伍自测：{} 已加入 {}，成员={}", sp.getScoreboardName(),
                    team.getName(), team.getPlayers());
        } catch (Throwable t) {
            LOG.warn("[selftest] 建队失败：{}", t.toString());
        }
    }
}


