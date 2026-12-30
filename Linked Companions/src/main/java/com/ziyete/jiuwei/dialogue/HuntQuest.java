package com.ziyete.jiuwei.dialogue;

import com.mojang.logging.LogUtils;
import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.economy.Wallet;
import com.ziyete.jiuwei.network.JiuweiNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * 猎杀高价值目标：电话里接到这单，紫夜会告诉你哪片林子里有个"穿着满配的家伙"。
 *
 * 规则（按需求定）：
 * - 目标可以是原版僵尸 / 骷髅，也可以是带 TACZ 枪的模组化怪物；
 * - 满配装备、血量随机 2~3 倍，模组化目标再 ×2；
 * - 不管是被谁打死的、还是自己消失了，接单人一样拿奖励；
 * - 奖励 3500 经济 + 1~4 件随机补给；
 * - 目标周围一直在刷怪，刷出来的怪不晒太阳（给了头盔）。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID)
public final class HuntQuest {

    /** 总限时（tick）：6 分钟 */
    public static final int TIME_LIMIT = 7200;
    private static final int KIND_FOX = 0;
    private static final int GUARD_CAP = 20;
    /** 普通高价值目标 = 原版 20 血 × 随机 2~3 倍 */
    private static final double HP_MUL_MIN = 2.0D;
    /** 模组化目标（随机 TACZ 装备那只）在此基础上再 ×2 */
    private static final double HP_MUL_MODDED = 2.0D;

    private static final org.slf4j.Logger LOG = LogUtils.getLogger();
    private static final List<Mission> MISSIONS = new ArrayList<>();

    /** 最近一次的目标点（自测脚本要传送到那儿） */
    public static BlockPos LAST_POS;

    private HuntQuest() {}

    public static boolean isBusy(ServerPlayer player) {
        for (Mission m : MISSIONS) {
            if (!m.done && m.player == player) {
                return true;
            }
        }
        return false;
    }

    /** 这个实体是不是"高价值目标"——九尾狐别拿它当优先猎物 */
    public static boolean isGuarded(Entity entity) {
        for (Mission m : MISSIONS) {
            if (m.done) {
                continue;
            }
            for (LivingEntity t : m.targets) {
                if (t == entity) {
                    return true;
                }
            }
        }
        return false;
    }

    public static boolean start(ServerLevel level, BlockPos phonePos, ServerPlayer player) {
        if (isBusy(player)) {
            JiuweiNetwork.sendDialogueTimed(player, "紫夜",
                    "你手上还压着一件事。先把那个了了，再打这个号。", KIND_FOX, 3200L);
            return false;
        }
        if (com.ziyete.jiuwei.dialogue.CaptureQuest.isBusy(player)
                || com.ziyete.jiuwei.dialogue.DeliverQuest.isBusy(player)
                || com.ziyete.jiuwei.dialogue.SabotageQuest.isBusy(player)
                || com.ziyete.jiuwei.dialogue.RedDressQuest.isBusy(player)) {
            JiuweiNetwork.sendDialogueTimed(player, "紫夜",
                    "一次只接一单。你手上那件事了了再来。", KIND_FOX, 3200L);
            return false;
        }
        BlockPos spot = findSpot(level, phonePos);
        if (spot == null) {
            LOG.warn("[quest] 猎杀任务找不到目标点，话机位置={}", phonePos);
            JiuweiNetwork.sendDialogueTimed(player, "紫夜",
                    "那片林子现在没人接。换个地方再打。", KIND_FOX, 3200L);
            return false;
        }
        LAST_POS = spot;
        LOG.info("[quest] 猎杀任务开始：{} 目标点 {}", player.getScoreboardName(), spot);
        // 新单开始，上一单的取消投票作废
        QuestCancelVote.reset(player);
        Mission mission = new Mission(level, player, spot);
        MISSIONS.add(mission);
        mission.begin();
        return true;
    }

    public static void onCancel(ServerPlayer player) {
        Mission m = find(player);
        if (m == null) {
            return;
        }
        JiuweiNetwork.sendQuestSync(player, false, 0, 0, 0, BlockPos.ZERO, false, "");
        JiuweiNetwork.sendDialogueTimed(player, "紫夜",
                "挂了。那家伙还在林子里跑，这单我给别人了。", KIND_FOX, 3200L);
        m.abort();
    }

    private static Mission find(ServerPlayer player) {
        for (Mission m : MISSIONS) {
            if (!m.done && m.player == player) {
                return m;
            }
        }
        return null;
    }

    /** 队伍任务：这个人所在的进行中猎杀单的接单人（自己接的优先，其次队友接的；没有返回 null） */
    public static ServerPlayer squadOwner(ServerPlayer actor) {
        Mission own = find(actor);
        if (own != null) {
            return own.player;
        }
        for (Mission m : MISSIONS) {
            if (!m.done && m.level == actor.level() && QuestTeam.sameTeam(m.player, actor)) {
                return m.player;
            }
        }
        return null;
    }

    /** 打开背包时把手上这单的卡片重推一次，否则背包面板里既没内容也没"取消任务" */
    public static boolean resync(ServerPlayer player) {
        Mission m = find(player);
        if (m == null) {
            return false;
        }
        m.card();
        return true;
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || MISSIONS.isEmpty()) {
            return;
        }
        Iterator<Mission> it = MISSIONS.iterator();
        while (it.hasNext()) {
            Mission m = it.next();
            if (!m.tick()) {
                it.remove();
            }
        }
    }

    private static BlockPos findSpot(ServerLevel level, BlockPos origin) {
        RandomSource rand = level.random;
        LOG.info("[quest] 取点开始 维度={} 话机={}", level.dimension().location(), origin);
        // 第一轮：随机方向，16~55 格，近处优先，玩家好找
        for (int i = 0; i < 64; i++) {
            BlockPos p = probe(level, origin, rand.nextDouble() * Math.PI * 2.0D, 16 + rand.nextInt(40));
            if (p != null) {
                return p;
            }
        }
        // 第二轮：环形兜底，村庄/水面这类地形随机全失败时也能派单
        for (int ring = 16; ring <= 48; ring += 4) {
            for (int k = 0; k < 16; k++) {
                BlockPos p = probe(level, origin, k * Math.PI / 8.0D, ring);
                if (p != null) {
                    LOG.info("[quest] 随机取点失败，环形兜底命中 距话机 {} 格", ring);
                    return p;
                }
            }
        }
        LOG.warn("[quest] 取点失败，开始逐格诊断");
        dump(level, origin.getX() + 16, origin.getZ());
        dump(level, origin.getX(), origin.getZ() + 16);
        dump(level, origin.getX() + 40, origin.getZ() + 40);
        return null;
    }

    private static void dump(ServerLevel level, int x, int z) {
        level.getChunk(x >> 4, z >> 4);
        BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                new BlockPos(x, level.getMinBuildHeight(), z));
        LOG.info("[quest] dump x={} z={} topY={}", x, z, top.getY());
        int hi = Math.min(top.getY() + 2, level.getMaxBuildHeight() - 3);
        int lo = Math.max(level.getMinBuildHeight() + 4, top.getY() - 12);
        for (int y = hi; y >= lo; y--) {
            BlockPos p = new BlockPos(x, y, z);
            BlockState s = level.getBlockState(p);
            LOG.info("[quest]  y={} {} free={} upFree={} belowSturdy={}", y, s.getBlock(),
                    free(level, p), free(level, p.above()),
                    level.getBlockState(p.below()).isFaceSturdy(level, p.below(), Direction.UP));
        }
    }
    /** 探测一个候选落点：从高度图往下找"可站立 + 上方可站立 + 脚下踩实 + 不在水里"的格子 */
    private static BlockPos probe(ServerLevel level, BlockPos origin, double ang, int dist) {
        int x = origin.getX() + Mth.floor(Math.cos(ang) * dist);
        int z = origin.getZ() + Mth.floor(Math.sin(ang) * dist);
        level.getChunk(x >> 4, z >> 4);
        BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                new BlockPos(x, level.getMinBuildHeight(), z));
        int topY = top.getY();
        if (topY <= level.getMinBuildHeight() + 3 || topY >= level.getMaxBuildHeight() - 6) {
            return null;
        }
        // 草/花/藤这类“无碰撞但占位”的方块算通过，别因为一片草地就找不到点
        int hi = Math.min(topY + 2, level.getMaxBuildHeight() - 3);
        int lo = Math.max(level.getMinBuildHeight() + 4, topY - 12);
        for (int y = hi; y >= lo; y--) {
            BlockPos p = new BlockPos(x, y, z);
            if (!free(level, p) || !free(level, p.above())) {
                continue;
            }
            BlockPos below = p.below();
            if (level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) {
                return p;
            }
        }
        return null;
    }

    /** 可站立：没有碰撞体积、也不在水里 */
    private static boolean free(ServerLevel level, BlockPos p) {
        BlockState s = level.getBlockState(p);
        return s.getCollisionShape(level, p).isEmpty() && s.getFluidState().isEmpty();
    }

    /** 装备附上保护 IV，怪别那么快被枪打死 */
    private static ItemStack full(net.minecraft.world.item.Item item, int level) {
        ItemStack stack = new ItemStack(item);
        stack.enchant(net.minecraft.world.item.enchantment.Enchantments.ALL_DAMAGE_PROTECTION, level);
        return stack;
    }

    /** 一件随机 TACZ 枪；拿不到就退化成铁剑 */
    private static ItemStack randomGun(RandomSource rand) {
        try {
            ItemStack gun = com.ziyete.jiuwei.item.TaczShop.randomGun();
            if (gun != null && !gun.isEmpty()) {
                return gun;
            }
        } catch (Throwable ignored) {
        }
        return new ItemStack(Items.IRON_SWORD);
    }

    /** 自测专用：把当前玩家那单的目标直接打死，用来验证"目标没了就结算发奖" */
    public static boolean selfTestKill(ServerPlayer player) {
        boolean any = false;
        for (Mission m : MISSIONS) {
            if (m.done || m.player != player) {
                continue;
            }
            for (LivingEntity t : m.targets) {
                if (t != null && t.isAlive() && !t.isRemoved()) {
                    // 用 kill() 而不是 hurt()：某些模组给怪加了"闪避/减伤"特性，脚本伤害打不死
                    t.kill();
                    any = true;
                }
            }
        }
        return any;
    }

    private static final class Mission {
        private final ServerLevel level;
        private final ServerPlayer player;
        private final BlockPos center;
        private final ServerBossEvent bar;
        private final List<LivingEntity> targets = new ArrayList<>();
        private int elapsed;
        private boolean done;
        private int guardTimer;
        /** 光柱当前立在哪儿（隐形标记方块的位置）；猎杀任务要求光柱跟着目标走 */
        private BlockPos beamPos;
        private int beamTimer;
        /** 任务刷出来的杂兵，强化时要一起抬 */
        private final List<Mob> guards = new ArrayList<>();

        private Mission(ServerLevel level, ServerPlayer player, BlockPos center) {
            this.level = level;
            this.player = player;
            this.center = center;
            this.bar = new ServerBossEvent(
                    Component.literal("猎杀目标"),
                    BossEvent.BossBarColor.YELLOW,
                    BossEvent.BossBarOverlay.PROGRESS);
            this.bar.setProgress(1.0F);
        }

        private void begin() {
            // 队伍任务：进度条挂到全队，队员屏幕上也是同一条
            QuestTeam.syncBar(this.bar, player);

            RandomSource rand = level.random;
            int count = rand.nextInt(100) < 45 ? 2 : 1;

            for (int i = 0; i < count; i++) {
                EntityType<?> type = rand.nextBoolean() ? EntityType.ZOMBIE : EntityType.SKELETON;
                Entity entity = type.create(level);
                if (!(entity instanceof Monster mob)) {
                    continue;
                }
                double ox = (i == 0 ? 0.0D : 2.5D);
                mob.moveTo(center.getX() + 0.5D + ox, center.getY(), center.getZ() + 0.5D,
                        rand.nextFloat() * 360.0F, 0.0F);
                // 满配：附魔钻石全家桶 + TACZ 枪（骷髅也拿枪，不再是弓箭）
                // 注意：视觉满配，但护甲/附魔一律不给减伤——不然 TACZ 子弹全被吃掉，血条卡住不动
                mob.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.DIAMOND_HELMET));
                mob.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.DIAMOND_CHESTPLATE));
                mob.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.DIAMOND_LEGGINGS));
                mob.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.DIAMOND_BOOTS));
                if (mob.getAttribute(Attributes.ARMOR) != null) {
                    mob.getAttribute(Attributes.ARMOR).setBaseValue(0.0D);
                }
                if (mob.getAttribute(Attributes.ARMOR_TOUGHNESS) != null) {
                    mob.getAttribute(Attributes.ARMOR_TOUGHNESS).setBaseValue(0.0D);
                }
                mob.setItemSlot(EquipmentSlot.MAINHAND, randomGun(rand));
                for (EquipmentSlot slot : new EquipmentSlot[]{
                        EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
                        EquipmentSlot.FEET}) {
                    mob.setDropChance(slot, 0.12F);
                }
                // 手里那把枪才掉；掉率从 30% 压到 8%（再叠一层 GunDropTune 的全局过滤）
                mob.setDropChance(EquipmentSlot.MAINHAND, 0.08F);
                // 血量：2~3 倍随机；模组化目标（带 TACZ 枪械那只）再 ×2
                boolean modular = i > 0 || rand.nextInt(100) < 30;
                double roll = HP_MUL_MIN + rand.nextDouble();
                double mul = modular ? roll * HP_MUL_MODDED : roll;
                double max = 20.0D * mul;
                if (mob.getAttribute(Attributes.MAX_HEALTH) != null) {
                    mob.getAttribute(Attributes.MAX_HEALTH).setBaseValue(max);
                }
                mob.setHealth((float) max);
                // 打上高价值标记：大招遇到它只按百分比上限结算，不会被一发秒掉
                mob.getPersistentData().putBoolean("jiuwei:hvt", true);
                LOG.info("[quest] 目标 {} 血量={} 倍率={} 档={}", type, (int) max,
                        String.format(java.util.Locale.ROOT, "%.2f", mul), modular ? "模组化×2" : "普通");
                if (mob.getAttribute(Attributes.FOLLOW_RANGE) != null) {
                    mob.getAttribute(Attributes.FOLLOW_RANGE).setBaseValue(40.0D);
                }
                if (mob.getAttribute(Attributes.KNOCKBACK_RESISTANCE) != null) {
                    mob.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(0.6D);
                }
                // 不吃抗性提升：以前抗性 III + 保护 IV 会把子弹压到 0，血条看着"卡住"
                // 白天的太阳晒不死它们（任务怪不该因为天亮就自己掉血）
                mob.setPersistenceRequired();
                // 发光轮廓：目标跑远了也能隔着地形看到，别让人对着固定光柱瞎找
                mob.setGlowingTag(true);
                mob.setTarget(lead());
                level.addFreshEntity(mob);
                targets.add(mob);
                level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME,
                        mob.getX(), mob.getY() + 1.2D, mob.getZ(), 24, 0.5D, 0.6D, 0.5D, 0.02D);
            }

            if (targets.isEmpty()) {
                QuestTeam.say(player, "那边的人已经走了。这单先记着，回头再说。", 3000L);
                done = true;
                bar.removeAllPlayers();
                return;
            }

            QuestTeam.say(player, "有个人在那片林子里穿了满配的甲，血还厚得离谱。队里谁去把他做了都算。", 3600L);
            QuestTeam.say(player, "六分钟。他要是一路跑，别追太远——反正最后死了，钱一样是你们的。", 3400L);
            JiuweiNetwork.sendPhoneQuestCard(player, "猎杀高价值目标",
                    "目标 " + aliveCount() + " 只 · 剩 " + clock(), targetPos(beamPos == null ? center : beamPos), "奖励 3500 经济（队员 1200）", true);
            beamToAll(true);
            // 光柱落在目标脚下：隐形标记方块 + 客户端渲染器画绿柱（不是信标、没有掉落、挖不走）
            // 目标走动时这块标记会跟着挪（见 tick 里的 followBeam），光柱自然就一直罩在它头上
            beamPos = beamSpot(targets.get(0));
            QuestBeacon.place(level, beamPos == null ? center : beamPos);
            if (beamPos != null) {
                LOG.info("[quest] 光柱初始位置 {} 跟随目标", beamPos);
            }
            level.playSound(null, center, SoundEvents.WITHER_SPAWN, SoundSource.HOSTILE, 0.5F, 1.4F);
            level.sendParticles(ParticleTypes.SOUL, center.getX() + 0.5D, center.getY() + 1.0D,
                    center.getZ() + 0.5D, 18, 0.4D, 0.6D, 0.4D, 0.02D);
        }

        private String targetPos(BlockPos c) {
            return "目标 " + c.getX() + " " + c.getY() + " " + c.getZ();
        }

        private int aliveCount() {
            int n = 0;
            for (LivingEntity t : targets) {
                if (t != null && t.isAlive() && !t.isRemoved()) {
                    n++;
                }
            }
            return Math.max(1, n);
        }

        private String clock() {
            int left = Math.max(0, (TIME_LIMIT - elapsed) / 20);
            return (left / 60) + ":" + String.format("%02d", left % 60);
        }

        /** 重推任务卡：剩余时间、目标坐标都按当前状态来（坐标跟光柱一起跟着目标） */
        private void card() {
            JiuweiNetwork.sendPhoneQuestCard(player, "猎杀高价值目标",
                    "目标 " + aliveCount() + " 只 · 剩 " + clock(),
                    targetPos(beamPos == null ? center : beamPos),
                    "奖励 3500 经济（队员协作 1200）", true);
        }

        /** 队里离战场最近的那个活人：目标仇恨、追兵都跟着他走，谁在打就盯谁 */
        private ServerPlayer lead() {
            ServerPlayer best = player;
            double bestD = center.distSqr(player.blockPosition());
            for (ServerPlayer p : QuestTeam.membersIn(level, player)) {
                double d = center.distSqr(p.blockPosition());
                if (d < bestD) {
                    bestD = d;
                    best = p;
                }
            }
            return best;
        }

        /** 光柱推给队里同维度的人（跟着目标走，所以每次都用当前 beamPos） */
        private void beamToAll(boolean on) {
            BlockPos at = beamPos != null ? beamPos : center;
            for (ServerPlayer p : QuestTeam.membersIn(level, player)) {
                JiuweiNetwork.sendBeam(p, at, on);
            }
        }

        /** 光柱落点：目标脚下那一格；被方块占了就往上找，最多两格 */        private BlockPos beamSpot(LivingEntity t) {
            BlockPos p = t.blockPosition();
            for (int dy = 0; dy <= 2; dy++) {
                BlockPos q = p.above(dy);
                BlockState s = level.getBlockState(q);
                if (s.getCollisionShape(level, q).isEmpty() && s.getFluidState().isEmpty()) {
                    return q;
                }
            }
            return null;
        }

        /** 每 0.5 秒看一次目标：挪了超过 2 格就把标记方块搬过去，光柱跟着走 */
        private void followBeam() {
            LivingEntity t = firstTarget();
            if (t == null) {
                return;
            }
            BlockPos want = beamSpot(t);
            if (want == null) {
                return;
            }
            if (beamPos != null && beamPos.distManhattan(want) <= 2) {
                return;
            }
            QuestBeacon.place(level, want);
            beamPos = want;
            LOG.info("[quest] 光柱跟随目标 -> {}", want);
        }

        private boolean tick() {
            if (done) {
                return false;
            }
            // 队伍任务：接单人可以待在家里，队员照样在外面打；只要接单人还活着这单就不散
            if (!player.isAlive()) {
                abort();
                return false;
            }
            elapsed++;
            if (elapsed % 20 == 0) {
                QuestTeam.syncBar(bar, player);
            }

            // 目标只要不在了（被谁打死、被清掉、掉出加载区）就算完事——需求：被瓜分也给钱
            boolean anyLeft = false;
            for (LivingEntity t : targets) {
                if (t != null && t.isAlive() && !t.isRemoved() && t.level() == level) {
                    anyLeft = true;
                    break;
                }
            }
            if (!anyLeft) {
                finish();
                return false;
            }

            if (elapsed >= TIME_LIMIT) {
                fail();
                return false;
            }

            int left = Math.max(0, (TIME_LIMIT - elapsed) / 20);
            bar.setProgress(1.0F - (float) elapsed / TIME_LIMIT);
            bar.setName(Component.literal("猎杀目标 · 剩 " + (left / 60) + ":" + String.format("%02d", left % 60)
                    + QuestScaling.tag(QuestScaling.tier(elapsed))));
            // 拖得越久，目标和杂兵都往上强化（通用强化，最高 5 档）
            if (elapsed % 40 == 0) {
                int tier = QuestScaling.tier(elapsed);
                if (tier > 0) {
                    for (LivingEntity t : targets) {
                        if (t instanceof Mob mob) {
                            QuestScaling.apply(mob, tier);
                        }
                    }
                    for (Mob g : guards) {
                        QuestScaling.apply(g, tier);
                    }
                }
            }

            if (elapsed % 20 == 0) {
                LivingEntity first = firstTarget();
                if (first != null) {
                    // 每个队员看到的都是"自己"到目标的距离，不用拿接单人的距离估
                    for (ServerPlayer p : QuestTeam.membersIn(level, player)) {
                        p.displayClientMessage(Component.literal(
                                "目标 " + Mth.floor(p.distanceTo(first)) + " 格 · " + bearing(p, first)), true);
                    }
                    beamToAll(true);
                }
            }
            // 光柱跟着目标走：标记方块搬到目标脚下，卡片坐标每 3 秒跟着刷新一次
            if (++beamTimer >= 10) {
                beamTimer = 0;
                followBeam();
                if (elapsed % 60 == 0) {
                    card();
                }
            }
            // 目标周围一直有人往上扑：5 秒一波
            if (++guardTimer >= 60) {
                guardTimer = 0;
                reinforce();
            }
            return true;
        }

        private LivingEntity firstTarget() {
            for (LivingEntity t : targets) {
                if (t != null && t.isAlive() && !t.isRemoved()) {
                    return t;
                }
            }
            return null;
        }

        private double distance(LivingEntity t) {
            return player.distanceTo(t);
        }

        private String bearing(ServerPlayer from, LivingEntity t) {
            double dx = t.getX() - from.getX();
            double dz = t.getZ() - from.getZ();
            double deg = Mth.atan2(dz, dx) * 180.0D / Math.PI;
            double a = (deg + 360.0D) % 360.0D;
            if (a < 22.5D || a >= 337.5D) return "东";
            if (a < 67.5D) return "东南";
            if (a < 112.5D) return "南";
            if (a < 157.5D) return "西南";
            if (a < 202.5D) return "西";
            if (a < 247.5D) return "西北";
            if (a < 292.5D) return "北";
            return "东北";
        }

        /** 目标身边持续刷杂兵：半径 15~30 格散开，拖得越久上限越高 */
        private void reinforce() {
            LivingEntity anchor = firstTarget();
            if (anchor == null) {
                return;
            }
            int curTier = Math.max(0, QuestScaling.tier(elapsed));
            AABB box = anchor.getBoundingBox().inflate(32.0D);
            // 拖得越久守卫上限越高（每档 +1，最多 +5）
            int cap = QuestScaling.rampCap(elapsed, 7, GUARD_CAP);
            if (QuestGear.count(level, box) >= cap) {
                return;
            }
            RandomSource rand = level.random;
            int wave = QuestScaling.waveSize(elapsed, 2, 4);
            for (int i = 0; i < wave; i++) {
                double ang = rand.nextDouble() * Math.PI * 2.0D;
                double r = 15.0D + rand.nextDouble() * 15.0D;
                BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                        new BlockPos(Mth.floor(anchor.getX() + Math.cos(ang) * r),
                                (int) anchor.getY(), Mth.floor(anchor.getZ() + Math.sin(ang) * r)));
                if (!level.getBlockState(top).isAir() || !level.getBlockState(top.above()).isAir()) {
                    continue;
                }
                EntityType<?> type = rand.nextInt(3) == 0 ? EntityType.SKELETON : EntityType.ZOMBIE;
                Entity entity = type.create(level);
                if (!(entity instanceof Mob mob)) {
                    continue;
                }
                mob.moveTo(top.getX() + 0.5D, top.getY(), top.getZ() + 0.5D, rand.nextFloat() * 360.0F, 0.0F);
                QuestGear.mark(mob);
                QuestGear.dress(mob, rand, curTier);
                mob.setPersistenceRequired();
                mob.setTarget(lead());
                level.addFreshEntity(mob);
                guards.add(mob);
                level.sendParticles(ParticleTypes.SMOKE,
                        mob.getX(), mob.getY() + 0.6D, mob.getZ(), 10, 0.3D, 0.4D, 0.3D, 0.01D);
            }
        }

        private void finish() {
            done = true;
            bar.removeAllPlayers();

            RandomSource rand = player.getRandom();
            int n = 1 + rand.nextInt(4);
            // 接单人 3500 + 1~4 件；队员协作 1200 + 2 件（目标谁打死的都算）
            QuestTeam.reward(player, 3500, 1200, n, 2, rand);
            // 完成任务：九尾复活倒计时减 5 秒
            com.ziyete.jiuwei.link.FoxRevive.onQuestDone(player);
            com.ziyete.jiuwei.link.PlayerRevive.onQuestDone(player);
            QuestTeam.say(player, "高价值目标被瓜分，奖励照发：接单的 3500 点，队里的都记协作奖，东西在背包里。", 4200L);
            JiuweiNetwork.sendQuestSync(player, false, 0, 0, 0, BlockPos.ZERO, false, "");
            beamToAll(false);
            QuestBeacon.remove(level);

            double cx = center.getX() + 0.5D;
            double cy = center.getY() + 1.0D;
            double cz = center.getZ() + 0.5D;
            level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, cx, cy, cz, 40, 0.5D, 1.2D, 0.5D, 0.15D);
            level.playSound(null, center, SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 1.0F, 1.0F);
        }

        private void fail() {
            done = true;
            bar.removeAllPlayers();
            QuestTeam.say(player, "六分钟到了。那家伙还活着，这单算砸我手里。", 3600L);
            JiuweiNetwork.sendQuestSync(player, false, 0, 0, 0, BlockPos.ZERO, false, "");
            beamToAll(false);
            QuestBeacon.remove(level);
            cleanupTargets();
        }

        private void abort() {
            done = true;
            bar.removeAllPlayers();
            beamToAll(false);
            QuestBeacon.remove(level);
            cleanupTargets();
        }

        /** 任务收掉时把目标留下的杂兵一起清干净，免得站在村里一堆怪 */
        private void cleanupTargets() {
            for (LivingEntity t : targets) {
                if (t != null && t.isAlive() && !t.isRemoved()) {
                    AABB box = t.getBoundingBox().inflate(12.0D);
                    for (Monster m : level.getEntitiesOfClass(Monster.class, box)) {
                        m.discard();
                    }
                    t.discard();
                }
            }
        }
    }
}





