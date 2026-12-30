package com.ziyete.jiuwei.dialogue;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.block.RedTornClothesBlock;
import com.ziyete.jiuwei.economy.Wallet;
import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import com.ziyete.jiuwei.network.JiuweiNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CandleBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * 红衣学姐任务线。
 *
 * 流程：
 * 1) 右键地上的红衣服 -> 紫夜（variant=1）现身，讲一段，然后叫你清场：30 格内杀 10 只敌对生物。
 * 2) 清完 -> 给 2000 经济点 + 随机物品，转入交货阶段。
 * 3) 带着 8 根蜡烛（或 3 根火把）+ 12 块桃花木 + 1 个打火石回来，
 *    准星对着紫夜按 F 交货 -> 给 3500 经济点 + 随机物品，紫夜点火烧掉衣服，然后散成紫雾。
 *
 * 任务没做完之前，那件衣服挖不掉（见 onBreak）。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class RedDressQuest {

    /** 字幕配色：0 = 紫夜（紫），2 = 玩家（浅蓝） */
    private static final int KIND_FOX = 0;
    private static final int KIND_PLAYER = 2;

    private static final int PHASE_KILL = 0;
    private static final int PHASE_OFFER = 1;
    private static final int PHASE_FINAL = 2;
    private static final int PHASE_DONE = 3;

    /** 阶段一：30 格内清 10 只 */
    private static final int KILL_TARGET = 10;
    private static final double KILL_RANGE = 30.0D;
    /** 说话 / 收场的距离：32 格内说话，64 格外只钉住不说话 */
    private static final double TALK_RANGE = 32.0D;
    /** 任务中紫夜 250 格内自动夜视，每次续 60 秒 */
    private static final double NIGHT_VISION_RANGE = 250.0D;
    private static final int NIGHT_VISION_TICKS = 1200;

    private record Line(int kind, String speaker, String text) {}

    /** 现身：把"红衣学姐"的来历讲一半，然后派活 */
    private static final Line[] INTRO = new Line[] {
            new Line(KIND_FOX, "紫夜", "这件衣服……你从哪儿翻出来的？"),
            new Line(KIND_PLAYER, null, "就在这儿，地上。"),
            new Line(KIND_FOX, "紫夜", "那就先别收起来。她走的那天，穿的就是这一件。"),
            new Line(KIND_FOX, "紫夜", "别人都说是她自己要走的。可我知道，是有人一句话一句话把她推下去的。"),
            new Line(KIND_FOX, "紫夜", "先把附近清干净吧，三十格，十只。清完我们再谈她的事。"),
            new Line(KIND_FOX, "紫夜", "别踩这件衣服。也别想着把它挖走。"),
    };

    /** 阶段一完成 */
    private static final Line[] KILL_DONE = new Line[] {
            new Line(KIND_FOX, "紫夜", "十只，够了。"),
            new Line(KIND_FOX, "紫夜", "你挡得住，她当年挡不住。"),
            new Line(KIND_FOX, "紫夜", "两千点，拿去。再挑件东西走。"),
            new Line(KIND_FOX, "紫夜", "接下来：八根蜡烛，或者三根火把。"),
            new Line(KIND_FOX, "紫夜", "桃花木十二块，打火石一个。"),
            new Line(KIND_FOX, "紫夜", "凑齐了回来，准星对着我，按 F。"),
    };

    /** 物资不够 */
    private static final Line[] NOT_ENOUGH = new Line[] {
            new Line(KIND_FOX, "紫夜", "东西不够。"),
            new Line(KIND_FOX, "紫夜", "八根蜡烛，或者三根火把；桃花木十二块，打火石一个。"),
            new Line(KIND_FOX, "紫夜", "别空手来，我点不起来。"),
    };

    /** 交货成功 -> 点火前的话 */
    private static final Line[] FINALE_TALK = new Line[] {
            new Line(KIND_FOX, "紫夜", "够了。摆地上就行，我来点。"),
            new Line(KIND_FOX, "紫夜", "她怕黑。走廊那两盏灯坏了半个月，报修的单子没人接。"),
            new Line(KIND_FOX, "紫夜", "她每天绕远路，只走有灯的那一侧。"),
            new Line(KIND_FOX, "紫夜", "那天晚上，灯全灭了。"),
            new Line(KIND_FOX, "紫夜", "烧了吧。烧完她就不用再穿着这件衣服站在雨里了。"),
            new Line(KIND_PLAYER, null, "……走吧。"),
            new Line(KIND_FOX, "紫夜", "记住一件事：有人在雨里站着不动，别绕开。"),
    };

    private static final List<Mission> MISSIONS = new ArrayList<>();

    private RedDressQuest() {}

    /** 这个玩家手上是不是还有没做完的红衣任务（一人同时只接一单） */
    public static boolean isBusy(ServerPlayer player) {
        for (Mission m : MISSIONS) {
            if (!m.finished && m.player == player) {
                return true;
            }
        }
        return false;
    }

    /** 这件衣服是不是正被某个没做完的任务锁着（挖不掉） */
    public static boolean isLocked(Level level, BlockPos pos) {
        for (Mission m : MISSIONS) {
            if (!m.finished && m.level == level && m.clothes.equals(pos)) {
                return true;
            }
        }
        return false;
    }

    public static void start(ServerLevel level, BlockPos clothesPos, ServerPlayer player) {
        // 电话任务一次只接一单：手上有据点 / 猎杀 / 运输 / 破坏任意一单，就不给接红衣
        if (CaptureQuest.isBusy(player) || HuntQuest.isBusy(player)
                || DeliverQuest.isBusy(player) || SabotageQuest.isBusy(player)) {
            JiuweiNetwork.sendDialogueTimed(player, "紫夜", "一次只接一单。电话那件事了了再来找我。", KIND_FOX, 3500L);
            return;
        }
        for (Mission m : MISSIONS) {
            if (m.finished) {
                continue;
            }
            // 一个人 / 一个队伍，同时只能有一条没做完的任务
            if (m.member(player)) {
                JiuweiNetwork.sendDialogueTimed(player, "紫夜", "你先把手上的事做完。一个人，一次只接一件。", KIND_FOX, 3500L);
                return;
            }
            if (m.level == level && m.clothes.equals(clothesPos)) {
                JiuweiNetwork.sendDialogueTimed(player, "紫夜", "这件衣服在等别人。你再找一件。", KIND_FOX, 3500L);
                return;
            }
        }

        JiuweiFoxEntity actor = JiuweiMod.JIUWEI_FOX.get().create(level);
        if (actor == null) {
            return;
        }
        BlockPos stand = findStand(level, clothesPos);
        actor.moveTo(stand.getX() + 0.5D, stand.getY(), stand.getZ() + 0.5D, yawTo(stand, player), 0.0F);
        actor.setVariant(1);
        actor.setNoAi(true);
        actor.setInvulnerable(true);
        actor.setPersistenceRequired();
        // 任务中的紫夜自带发光轮廓，远处也能看见她在哪儿
        actor.setGlowingTag(true);
        level.addFreshEntity(actor);

        level.sendParticles(ParticleTypes.PORTAL,
                stand.getX() + 0.5D, stand.getY() + 1.0D, stand.getZ() + 0.5D,
                36, 0.55D, 0.9D, 0.55D, 0.45D);
        level.sendParticles(ParticleTypes.WITCH,
                stand.getX() + 0.5D, stand.getY() + 1.0D, stand.getZ() + 0.5D,
                18, 0.4D, 0.7D, 0.4D, 0.02D);
        level.playSound(null, clothesPos, SoundEvents.ENDERMAN_TELEPORT, SoundSource.NEUTRAL, 0.7F, 0.6F);

        Mission mission = new Mission(level, player, clothesPos, actor, stand);
        MISSIONS.add(mission);
        mission.play(INTRO);
        mission.sync();
    }

    /** 打开背包时问一次：服务端告诉客户端当前有没有任务 */
    public static void onQuery(ServerPlayer player) {
        Mission mission = findMember(player);
        if (mission == null) {
            JiuweiNetwork.sendQuestSync(player, false, 0, 0, KILL_TARGET, BlockPos.ZERO, false, "");
            return;
        }
        mission.sendTo(player, true);
    }

    /** 背包面板点"取消任务"：人和演员都撤，衣服留在原地可以重新接 */
    public static void onCancel(ServerPlayer player) {
        Mission mission = findMember(player);
        if (mission == null) {
            JiuweiNetwork.sendQuestSync(player, false, 0, 0, KILL_TARGET, BlockPos.ZERO, false, "");
            return;
        }
        mission.abort();
        MISSIONS.remove(mission);
        JiuweiNetwork.sendDialogueTimed(player, "紫夜", "行吧。这件衣服我先留着，你想好了再来。", KIND_FOX, 3500L);
    }

    private static Mission findMember(ServerPlayer player) {
        for (Mission m : MISSIONS) {
            if (!m.finished && m.member(player)) {
                return m;
            }
        }
        return null;
    }

    /** 客户端按 F（准星对着任务紫夜）-> 服务端交货 */
    public static void onSubmit(ServerPlayer player, int actorId) {
        Mission mission = null;
        for (Mission m : MISSIONS) {
            if (!m.finished && m.member(player) && m.actor.getId() == actorId) {
                mission = m;
                break;
            }
        }
        if (mission == null || mission.phase != PHASE_OFFER) {
            return;
        }
        if (!mission.hasEverything()) {
            mission.play(NOT_ENOUGH);
            return;
        }
        mission.offerKind = mission.consumeOffer();
        mission.phase = PHASE_FINAL;
        mission.sync();
        Wallet.add(player, 3500);
        player.displayClientMessage(Component.literal("紫夜：+3500 经济点"), true);
        mission.play(FINALE_TALK);
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        tickSelfTest();
        if (MISSIONS.isEmpty()) {
            return;
        }
        Iterator<Mission> it = MISSIONS.iterator();
        while (it.hasNext()) {
            Mission mission = it.next();
            if (!mission.tick()) {
                it.remove();
            }
        }
    }

    // ===== 自检 /jiuwei killtest：验证"枪械子弹打死的也算数" =====
    // 不依赖瞄准：直接造一颗"伤害挂在子弹上、子弹主人是玩家"的伤害源，把僵尸秒掉，
    // 走的是和 tacz 子弹完全一样的事件路径（LivingDeathEvent 里 getEntity() 是弹道实体）。

    private static ServerPlayer testPlayer;
    private static int testTick = -1;
    private static final List<LivingEntity> testTargets = new ArrayList<>();

    /** 当前任务阶段一的计数（没有任务返回 -1） */
    public static int selfTestKills(ServerPlayer player) {
        Mission m = findMember(player);
        return m == null ? -1 : m.kills;
    }

    /** 在玩家脚下放一件衣服、接任务、刷 10 只僵尸，然后自动用"子弹"一只只打死 */
    public static String selfTest(ServerPlayer player) {
        if (!(player.level() instanceof ServerLevel level)) {
            return "只能在服务端世界里跑";
        }
        testTargets.clear();
        BlockPos clothes = player.blockPosition();
        level.setBlock(clothes, JiuweiMod.RED_TORN_CLOTHES.get().defaultBlockState(), 3);
        start(level, clothes, player);
        if (findMember(player) == null) {
            return "接任务失败：身上可能已经有没做完的任务，先取消再来";
        }
        for (int i = 0; i < KILL_TARGET; i++) {
            net.minecraft.world.entity.monster.Zombie z =
                    EntityType.ZOMBIE.create(level);
            if (z == null) {
                break;
            }
            double x = player.getX() + ((i % 5) - 2) * 2.0D;
            double zz = player.getZ() + (double) (i / 5) * 3.0D + 3.0D;
            z.moveTo(x, player.getY(), zz);
            z.setNoAi(true);
            z.setPersistenceRequired();
            level.addFreshEntity(z);
            testTargets.add(z);
        }
        testPlayer = player;
        testTick = 0;
        JiuweiNetwork.sendDialogueTimed(player, "紫夜",
                "自检开始：" + KILL_TARGET + " 只，每只都从子弹打过去。", KIND_FOX, 3000L);
        return "已开自检：脚下放了衣服并接了任务，刷了 " + testTargets.size()
                + " 只僵尸，每秒用一颗子弹打死一只（不用你动手）";
    }

    private static void tickSelfTest() {
        if (testTick < 0 || testPlayer == null) {
            return;
        }
        testTick++;
        if (testTick % 20 != 10) {
            return;
        }
        LivingEntity target = null;
        for (LivingEntity e : testTargets) {
            if (e.isAlive()) {
                target = e;
                break;
            }
        }
        if (target == null || !(testPlayer.level() instanceof ServerLevel level)) {
            com.mojang.logging.LogUtils.getLogger().info("[任务自检] 结束，最终计数 = {}（应 = {）",
                    selfTestKills(testPlayer), KILL_TARGET);
            testTick = -1;
            testTargets.clear();
            testPlayer = null;
            return;
        }
        int before = selfTestKills(testPlayer);
        // 子弹：主人是玩家，但伤害源里记的是这颗子弹（getEntity() == bullet）
        net.minecraft.world.entity.projectile.Arrow bullet =
                new net.minecraft.world.entity.projectile.Arrow(level, testPlayer);
        bullet.setPos(target.getX(), target.getY() + 1.2D, target.getZ());
        net.minecraft.world.damagesource.DamageSource src =
                new net.minecraft.world.damagesource.DamageSource(
                        level.damageSources().generic().typeHolder(), bullet, bullet);
        target.hurt(src, 1.0E4F);
        int after = selfTestKills(testPlayer);
        com.mojang.logging.LogUtils.getLogger().info(
                "[任务自检] 弹道实体={} 解析射手={} 计数 {} -> {}",
                com.ziyete.jiuwei.util.KillerResolver.describe(bullet),
                com.ziyete.jiuwei.util.KillerResolver.playerOf(src), before, after);
        testPlayer.displayClientMessage(
                Component.literal("紫夜：还剩 " + (KILL_TARGET - after) + " 只（自检）"), true);
    }

    /** 阶段一：30 格内杀敌对生物 */
    @SubscribeEvent
    public static void onLivingDeath(LivingDeathEvent event) {
        if (MISSIONS.isEmpty()) {
            return;
        }
        if (!(event.getEntity() instanceof Enemy)) {
            return;
        }
        // 枪械/弓箭打死时伤害挂在子弹实体上，这里顺着 owner 找回开枪的人
        ServerPlayer killer = com.ziyete.jiuwei.util.KillerResolver.playerOf(event.getSource());
        if (killer == null) {
            return;
        }
        for (Mission mission : MISSIONS) {
            if (mission.finished || !mission.member(killer) || mission.phase != PHASE_KILL) {
                continue;
            }
            if (mission.clothes.distSqr(event.getEntity().blockPosition()) > KILL_RANGE * KILL_RANGE) {
                continue;
            }
            mission.kills++;
            if (mission.kills >= KILL_TARGET) {
                mission.rewardKillStage();
            } else {
                killer.displayClientMessage(Component.literal("紫夜：还剩 "
                        + (KILL_TARGET - mission.kills) + " 只"), true);
                mission.sync();
            }
        }
    }

    /** 任务没做完的衣服挖不掉 */
    @SubscribeEvent
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (!(event.getState().getBlock() instanceof RedTornClothesBlock)) {
            return;
        }
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        if (!isLocked(level, event.getPos())) {
            return;
        }
        event.setCanceled(true);
        if (event.getPlayer() instanceof ServerPlayer player) {
            player.displayClientMessage(Component.literal("紫夜：这件衣服还没烧，别动它。"), true);
        }
    }

    private static final class Mission {
        private final ServerLevel level;
        private final ServerPlayer player;
        private final BlockPos clothes;
        private final JiuweiFoxEntity actor;
        private final BlockPos stand;
        /** 接取人所在的计分板队伍名，没队伍就是 null：一个队伍共用一条任务 */
        private final String team;

        private int phase = PHASE_KILL;
        private int kills;
        private String offerKind = "";
        private boolean finished;

        private Line[] script;
        private int index;
        private int wait;
        private boolean scriptDone = true;
        private int hintTick;
        /** 任务开始时的世界时间，用来算"拖了多久"的强化档位 */
        private final long startTime;

        private Mission(ServerLevel level, ServerPlayer player, BlockPos clothes,
                        JiuweiFoxEntity actor, BlockPos stand) {
            this.startTime = level.getGameTime();
            this.level = level;
            this.player = player;
            this.clothes = clothes;
            this.actor = actor;
            this.stand = stand;
            this.team = player.getTeam() != null ? player.getTeam().getName() : null;
        }

        /** 这个人算不算"这条任务的人"：接取人本人，或者他的队友 */
        private boolean member(ServerPlayer other) {
            if (other == player) {
                return true;
            }
            if (team == null) {
                return false;
            }
            net.minecraft.world.scores.Team t = other.getTeam();
            return t != null && team.equals(t.getName());
        }

        /** 推给队里在线的所有人 */
        private void sync() {
            for (ServerPlayer p : level.players()) {
                if (member(p)) {
                    sendTo(p, true);
                }
            }
        }

        private void syncClear() {
            for (ServerPlayer p : level.players()) {
                if (member(p)) {
                    sendTo(p, false);
                }
            }
        }

        private void sendTo(ServerPlayer target, boolean active) {
            JiuweiNetwork.sendQuestSync(target, active,
                    active ? phase : 0, active ? kills : 0, KILL_TARGET,
                    clothes, active, player.getScoreboardName());
        }

        /** 任务进行中：离紫夜 250 格以内的人一直亮着夜视，出去就让它自己走完 */
        private void maintainNightVision() {
            for (ServerPlayer p : level.players()) {
                if (!member(p)) {
                    continue;
                }
                if (p.distanceToSqr(actor) > NIGHT_VISION_RANGE * NIGHT_VISION_RANGE) {
                    continue;
                }
                MobEffectInstance cur = p.getEffect(MobEffects.NIGHT_VISION);
                if (cur != null && cur.getDuration() > 600) {
                    continue;
                }
                p.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, NIGHT_VISION_TICKS, 0, false, false, false));
            }
        }

        /** 任务收场：再送 60 秒，之后自己消失 */
        private void farewellNightVision() {
            for (ServerPlayer p : level.players()) {
                if (member(p)) {
                    p.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, NIGHT_VISION_TICKS, 0, false, false, false));
                }
            }
        }

        /** 取消任务：演员散场，衣服不动，全队的面板清空 */
        private void abort() {
            if (finished) {
                return;
            }
            finished = true;
            double x = actor.getX();
            double y = actor.getY() + 1.0D;
            double z = actor.getZ();
            level.sendParticles(ParticleTypes.PORTAL, x, y, z, 32, 0.5D, 0.8D, 0.5D, 0.3D);
            level.sendParticles(ParticleTypes.WITCH, x, y, z, 18, 0.4D, 0.6D, 0.4D, 0.02D);
            level.playSound(null, actor.blockPosition(), SoundEvents.ENDERMAN_TELEPORT,
                    SoundSource.NEUTRAL, 0.6F, 0.5F);
            actor.discard();
            farewellNightVision();
            syncClear();
        }

        private void play(Line[] lines) {
            this.script = lines;
            this.index = 0;
            this.wait = 20;
            this.scriptDone = false;
        }

        /** 返回 false 表示这场结束（演员已收） */
        private boolean tick() {
            if (finished) {
                return false;
            }
            if (!actor.isAlive()) {
                finished = true;
                farewellNightVision();
                syncClear();
                return false;
            }
            if (finishIfBurnOut()) {
                return false;
            }

            // 紫夜 250 格内一直挂夜视，每 60 秒续一次
            if (level.getGameTime() % 20L == 0L) {
                maintainNightVision();
            }
            // 拖得越久，这单周围来的人越狠（通用强化，最高 5 档，红衣学姐这单也一样）
            if (level.getGameTime() % 40L == 0L) {
                int tier = QuestScaling.tier(level.getGameTime() - startTime);
                if (tier > 0) {
                    QuestScaling.buffArea(level, actor.getBoundingBox().inflate(40.0D), tier);
                }
            }

            // 玩家走远 / 换维度：演员留着站岗，话先停下
            boolean near = player.isAlive() && player.level() == level
                    && player.distanceToSqr(stand.getX() + 0.5D, stand.getY() + 0.5D, stand.getZ() + 0.5D)
                    <= TALK_RANGE * TALK_RANGE;
            if (near) {
                pin();
                speak();
                hint();
            } else if (player.level() == level
                    && player.distanceToSqr(stand.getX() + 0.5D, stand.getY() + 0.5D, stand.getZ() + 0.5D) <= 64.0D * 64.0D) {
                pin();
            }
            return true;
        }

        /** 交货之后：等 FINALE_TALK 念完，再点火烧衣服 */
        private boolean finishIfBurnOut() {
            if (phase != PHASE_FINAL || !scriptDone) {
                return false;
            }
            finale();
            return true;
        }

        private void speak() {
            if (scriptDone || script == null) {
                return;
            }
            if (wait > 0) {
                wait--;
                return;
            }
            if (index >= script.length) {
                scriptDone = true;
                return;
            }
            Line line = script[index++];
            String who = line.speaker != null ? line.speaker : player.getDisplayName().getString();
            int hold = PurpleEggTalk.holdTicks(line.text);
            JiuweiNetwork.sendDialogueTimed(player, who, line.text, line.kind, hold * 50L);
            wait = hold + 10;
        }

        private void hint() {
            if (++hintTick % 40 != 0) {
                return;
            }
            if (phase == PHASE_KILL) {
                player.displayClientMessage(Component.literal("紫夜的任务：30 格内清场 "
                        + kills + "/" + KILL_TARGET), true);
            } else if (phase == PHASE_OFFER) {
                player.displayClientMessage(Component.literal(
                        "紫夜的任务：准星对着她按 F，交蜡烛/火把 + 桃花木 + 打火石"), true);
            }
        }

        private void rewardKillStage() {
            phase = PHASE_OFFER;
            Wallet.add(player, 2000);
            giveRandomLoot(player, 2);
            player.displayClientMessage(Component.literal("紫夜：+2000 经济点"), true);
            play(KILL_DONE);
            sync();
        }

        /** 交的东西够不够：8 蜡烛 / 3 火把，12 桃花木，1 打火石 */
        private boolean hasEverything() {
            int candles = 0;
            int torches = 0;
            int wood = 0;
            int flint = 0;
            for (ItemStack stack : player.getInventory().items) {
                switch (kindOf(stack)) {
                    case "candle" -> candles += stack.getCount();
                    case "torch" -> torches += stack.getCount();
                    case "wood" -> wood += stack.getCount();
                    case "flint" -> flint += stack.getCount();
                    default -> { }
                }
            }
            return (candles >= 8 || torches >= 3) && wood >= 12 && flint >= 1;
        }

        /** 扣掉玩家交的东西，返回用了哪种照明（candle / torch） */
        private String consumeOffer() {
            String light = countOf("candle") >= 8 ? "candle" : "torch";
            consumeKind(light.equals("candle") ? "candle" : "torch", light.equals("candle") ? 8 : 3);
            consumeKind("wood", 12);
            consumeKind("flint", 1);
            return light;
        }

        private int countOf(String kind) {
            int n = 0;
            for (ItemStack stack : player.getInventory().items) {
                if (kindOf(stack).equals(kind)) {
                    n += stack.getCount();
                }
            }
            return n;
        }

        private void consumeKind(String kind, int amount) {
            int left = amount;
            for (ItemStack stack : player.getInventory().items) {
                if (left <= 0) {
                    break;
                }
                if (!kindOf(stack).equals(kind)) {
                    continue;
                }
                int take = Math.min(left, stack.getCount());
                stack.shrink(take);
                left -= take;
            }
            player.getInventory().setChanged();
        }

        /** 交货念完：摆装饰、烧衣服、发奖励、紫夜消散 */
        private void finale() {
            phase = PHASE_DONE;
            placeDecor();
            BlockPos pos = clothes;
            double cx = pos.getX() + 0.5D;
            double cy = pos.getY() + 0.3D;
            double cz = pos.getZ() + 0.5D;

            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
            level.sendParticles(ParticleTypes.FLAME, cx, cy, cz, 70, 0.85D, 0.55D, 0.85D, 0.02D);
            level.sendParticles(ParticleTypes.LARGE_SMOKE, cx, cy + 0.4D, cz, 34, 0.7D, 0.5D, 0.7D, 0.02D);
            level.sendParticles(ParticleTypes.SMOKE, cx, cy + 0.6D, cz, 24, 0.6D, 0.6D, 0.6D, 0.03D);
            level.playSound(null, pos, SoundEvents.FIRE_AMBIENT, SoundSource.BLOCKS, 1.0F, 0.7F);
            level.playSound(null, pos, SoundEvents.GENERIC_EXTINGUISH_FIRE, SoundSource.BLOCKS, 1.0F, 0.8F);

            giveRandomLoot(player, 3);

            level.sendParticles(ParticleTypes.PORTAL, actor.getX(), actor.getY() + 1.0D, actor.getZ(),
                    48, 0.5D, 0.85D, 0.5D, 0.35D);
            level.sendParticles(ParticleTypes.WITCH, actor.getX(), actor.getY() + 1.0D, actor.getZ(),
                    30, 0.45D, 0.75D, 0.45D, 0.02D);
            level.playSound(null, actor.blockPosition(), SoundEvents.ENDERMAN_TELEPORT,
                    SoundSource.NEUTRAL, 0.8F, 0.5F);
            actor.discard();
            farewellNightVision();
            syncClear();
            finished = true;
        }

        /** 把玩家交的东西摆在衣服周围：蜡烛点着、火把插着、桃花木堆着 */
        private void placeDecor() {
            BlockState decor = switch (offerKind) {
                case "candle" -> Blocks.CANDLE.defaultBlockState().setValue(CandleBlock.LIT, true);
                case "torch" -> Blocks.TORCH.defaultBlockState();
                default -> Blocks.CHERRY_LOG.defaultBlockState();
            };
            int[] dx = {2, -2, 0, 0, 2, 2, -2, -2};
            int[] dz = {0, 0, 2, -2, 2, -2, 2, -2};
            for (int i = 0; i < dx.length; i++) {
                BlockPos p = clothes.offset(dx[i], 0, dz[i]);
                if (level.isEmptyBlock(p) && !level.isEmptyBlock(p.below())) {
                    level.setBlock(p, decor, 3);
                }
            }
        }

        private void pin() {
            actor.setDeltaMovement(0.0D, 0.0D, 0.0D);
            actor.moveTo(stand.getX() + 0.5D, stand.getY(), stand.getZ() + 0.5D, yawTo(stand, player), 0.0F);
        }
    }

    /** 把物品分到蜡烛 / 火把 / 桃花木 / 打火石四类里 */
    private static String kindOf(ItemStack stack) {
        if (stack.isEmpty()) {
            return "";
        }
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        String path = id.getPath();
        if (path.contains("candle") && !path.contains("cake")) {
            return "candle";
        }
        if (path.equals("torch")) {
            return "torch";
        }
        if (path.equals("cherry_log") || path.equals("cherry_wood")
                || path.equals("stripped_cherry_log") || path.equals("stripped_cherry_wood")) {
            return "wood";
        }
        if (path.equals("flint_and_steel")) {
            return "flint";
        }
        return "";
    }

    private static void giveRandomLoot(ServerPlayer player, int rolls) {
        RandomSource rand = player.getRandom();
        for (int i = 0; i < rolls; i++) {
            ItemStack stack = rollLoot(rand);
            if (!player.addItem(stack)) {
                player.drop(stack, false);
            }
        }
    }

    private static ItemStack rollLoot(RandomSource rand) {
        // 统一走混合奖励池（10% 枪 / 10% 其他模组物品 / 80% 原版材料）
        return CaptureQuest.rollLoot(rand);
    }

    private static ItemStack unusedLegacyLoot(RandomSource rand) {
        int r = rand.nextInt(100);
        if (r < 2) {
            return new ItemStack(Items.DIAMOND, 1);
        }
        if (r < 10) {
            return new ItemStack(Items.EXPERIENCE_BOTTLE, 2 + rand.nextInt(3));
        }
        if (r < 20) {
            return new ItemStack(Items.ENDER_PEARL, 1);
        }
        if (r < 40) {
            return new ItemStack(Items.GOLD_INGOT, 1 + rand.nextInt(2));
        }
        if (r < 65) {
            return new ItemStack(Items.IRON_INGOT, 2 + rand.nextInt(3));
        }
        if (r < 80) {
            return new ItemStack(Items.BREAD, 3 + rand.nextInt(3));
        }
        if (r < 92) {
            return new ItemStack(Items.TORCH, 4 + rand.nextInt(5));
        }
        return new ItemStack(Items.CANDLE, 2 + rand.nextInt(3));
    }

    private static BlockPos findStand(ServerLevel level, BlockPos clothesPos) {
        for (Direction d : new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST}) {
            BlockPos pos = clothesPos.relative(d);
            if (canStand(level, pos)) {
                return pos;
            }
        }
        return clothesPos.above();
    }

    private static boolean canStand(ServerLevel level, BlockPos pos) {
        return level.isEmptyBlock(pos) && level.isEmptyBlock(pos.above()) && !level.isEmptyBlock(pos.below());
    }

    private static float yawTo(BlockPos from, ServerPlayer player) {
        double dx = player.getX() - (from.getX() + 0.5D);
        double dz = player.getZ() - (from.getZ() + 0.5D);
        return (float) (Mth.atan2(dz, dx) * (180.0D / Math.PI)) - 90.0F;
    }
}

