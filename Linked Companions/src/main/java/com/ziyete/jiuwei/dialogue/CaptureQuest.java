package com.ziyete.jiuwei.dialogue;

import com.mojang.logging.LogUtils;
import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.JiuweiSounds;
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
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * 「据点」任务：电话响起来，紫夜让你去守一个点。
 *
 * 流程：右键话机 → 铃响、紫夜说话 → 话机消失 → 附近 26~40 格找一块空地当据点
 *      → 走过去站进圈里累计 60 秒（总限时 8 分钟）→ 完成给 2500 经济 + 3 件随机物品。
 *
 * 标识：地面一圈 END_ROD 光环、中心一道向上 60 格的光柱、屏幕上方 Boss 进度条 + 剩余时间。
 * 压力：圈里每 3 秒补一次怪（圈内怪少于 8 只时才补），守得越久补得越多、越凶。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID)
public final class CaptureQuest {

    /** 据点半径（格） */
    private static final double RADIUS = 8.0D;
    /** 站满多久算占领（tick），1200 = 60 秒 */
    public static final int HOLD_TICKS = 1200;
    /** 总限时（tick），9600 = 8 分钟 */
    public static final int TIME_LIMIT = 9600;
    /** 一次最多同时补几只怪 */
    private static final int CROWD_CAP = 20;

    private static final int KIND_FOX = 0;
    private static final int KIND_PLAYER = 2;

    private static final org.slf4j.Logger LOG = LogUtils.getLogger();
    private static final List<Mission> MISSIONS = new ArrayList<>();

    /** 最近一次任务的据点中心（自测用） */
    public static BlockPos LAST_CENTER;

    private CaptureQuest() {}

    public static boolean isBusy(ServerPlayer player) {
        for (Mission m : MISSIONS) {
            if (!m.done && m.player == player) {
                return true;
            }
        }
        return false;
    }

    /**
     * 电话接通后调用：找点、建任务。
     * @return true 表示任务已经开了（话机可以消失）
     */
    public static boolean start(ServerLevel level, BlockPos phonePos, ServerPlayer player) {
        if (isBusy(player)) {
            JiuweiNetwork.sendDialogueTimed(player, "紫夜",
                    "你手上还压着一件事。先把那个了了，再打这个号。", KIND_FOX, 3200L);
            return false;
        }
        if (com.ziyete.jiuwei.dialogue.HuntQuest.isBusy(player)
                || com.ziyete.jiuwei.dialogue.DeliverQuest.isBusy(player)
                || com.ziyete.jiuwei.dialogue.SabotageQuest.isBusy(player)
                || com.ziyete.jiuwei.dialogue.RedDressQuest.isBusy(player)) {
            JiuweiNetwork.sendDialogueTimed(player, "紫夜",
                    "一次只接一单。你手上那件事了了再来。", KIND_FOX, 3200L);
            return false;
        }
        BlockPos spot = findSpot(level, phonePos);
        if (spot == null) {
            LOG.warn("[quest] 据点任务找不到落点，话机位置={}", phonePos);
            JiuweiNetwork.sendDialogueTimed(player, "紫夜",
                    "这附近没有能站人的空地。换个地方再打。", KIND_FOX, 3200L);
            return false;
        }
        LAST_CENTER = spot;
        LOG.info("[quest] 据点任务开始：{} 接在 {}", player.getScoreboardName(), spot);
        // 新单开始，上一单的取消投票作废
        QuestCancelVote.reset(player);
        Mission mission = new Mission(level, player, spot);
        MISSIONS.add(mission);
        mission.begin();
        return true;
    }

    /** 面板上的「取消任务」：据点这单直接作废 */
    public static void onCancel(ServerPlayer player) {
        Mission m = find(player);
        if (m == null) {
            return;
        }
        JiuweiNetwork.sendQuestSync(player, false, 0, 0, 0, BlockPos.ZERO, false, "");
        JiuweiNetwork.sendDialogueTimed(player, "紫夜",
                "挂了。那块地我不守了，你自己保重。", KIND_FOX, 3200L);
        m.abort();
    }

    /** 打开背包时把手上这单的卡片重推一次，否则背包面板里既没内容也没"取消任务" */
    public static boolean resync(ServerPlayer player) {
        Mission m = find(player);
        if (m == null) {
            return false;
        }
        JiuweiNetwork.sendPhoneQuestCard(player, "占领据点",
                "在绿光柱底下守满 60 秒",
                "据点 " + m.center.getX() + " " + m.center.getY() + " " + m.center.getZ(),
                "奖励 2500 经济 + 3 件补给", true);
        return true;
    }

    /** 玩家退出/死亡/换维度时收掉 */
    private static Mission find(ServerPlayer player) {
        for (Mission m : MISSIONS) {
            if (!m.done && m.player == player) {
                return m;
            }
        }
        return null;
    }

    /** 队伍任务：这个人所在的进行中据点单的接单人（自己接的优先，其次队友接的；没有返回 null） */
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

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (MISSIONS.isEmpty()) {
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

    /** 把"距据点 XX 格 · 东北"塞进动作栏，每 20 tick 一次 */
    private static String bearing(ServerPlayer player, BlockPos center) {
        double dx = center.getX() + 0.5D - player.getX();
        double dz = center.getZ() + 0.5D - player.getZ();
        double dist = Math.sqrt(dx * dx + dz * dz);
        double deg = Mth.atan2(dz, dx) * 180.0D / Math.PI;
        // 屏幕坐标：+x = 东，-z = 北
        String dir;
        double a = (deg + 360.0D) % 360.0D;
        if (a < 22.5D || a >= 337.5D) dir = "东";
        else if (a < 67.5D) dir = "东南";
        else if (a < 112.5D) dir = "南";
        else if (a < 157.5D) dir = "西南";
        else if (a < 202.5D) dir = "西";
        else if (a < 247.5D) dir = "西北";
        else if (a < 292.5D) dir = "北";
        else dir = "东北";
        return "据点 " + Mth.floor(dist) + " 格 · " + dir;
    }

    /** 在电话附近 14~55 格找一块空地：能站人、上面两格是空气；随机失败再环形兜底 */
    private static BlockPos findSpot(ServerLevel level, BlockPos origin) {
        RandomSource rand = level.random;
        for (int i = 0; i < 64; i++) {
            BlockPos p = probe(level, origin, rand.nextDouble() * Math.PI * 2.0D, 14 + rand.nextInt(42));
            if (p != null) {
                return p;
            }
        }
        for (int ring = 14; ring <= 48; ring += 4) {
            for (int k = 0; k < 16; k++) {
                BlockPos p = probe(level, origin, k * Math.PI / 8.0D, ring);
                if (p != null) {
                    LOG.info("[quest] 据点随机取点失败，环形兜底命中 距话机 {} 格", ring);
                    return p;
                }
            }
        }
        return null;
    }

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

    /** 可站立：没有碰撞体积、也不在水里（草/花/藤都算通过） */
    private static boolean free(ServerLevel level, BlockPos p) {
        net.minecraft.world.level.block.state.BlockState s = level.getBlockState(p);
        return s.getCollisionShape(level, p).isEmpty() && s.getFluidState().isEmpty();
    }

    /** 别的模组的"非方块物品"池：懒加载一次，后面直接随机抽 */
    private static java.util.List<net.minecraft.world.item.Item> MODDED_POOL = null;

    private static java.util.List<net.minecraft.world.item.Item> moddedPool() {
        if (MODDED_POOL == null) {
            java.util.List<net.minecraft.world.item.Item> list = new java.util.ArrayList<>();
            for (net.minecraft.world.item.Item it : net.minecraftforge.registries.ForgeRegistries.ITEMS) {
                net.minecraft.resources.ResourceLocation id =
                        net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(it);
                if (id == null) {
                    continue;
                }
                String ns = id.getNamespace();
                if (ns.equals("minecraft") || ns.equals("jiuwei")) {
                    continue;
                }
                if (it instanceof net.minecraft.world.item.BlockItem) {
                    continue;
                }
                // 刷怪蛋不进奖励池：不然任务奖励能白嫖一整只 Boss
                if (it instanceof net.minecraft.world.item.SpawnEggItem) {
                    continue;
                }
                if (new ItemStack(it).isEmpty()) {
                    continue;
                }
                list.add(it);
            }
            MODDED_POOL = list;
        }
        return MODDED_POOL;
    }

    private static ItemStack randomGun() {
        try {
            ItemStack gun = com.ziyete.jiuwei.item.TaczShop.randomGun();
            return gun == null ? ItemStack.EMPTY : gun;
        } catch (Throwable t) {
            return ItemStack.EMPTY;
        }
    }

    /**
     * 任务奖励池（混池）：
     * 10% TACZ 枪随机一把 / 10% 其他模组的非方块物品 / 80% 原版材料表。
     */
    public static ItemStack rollLoot(RandomSource rand) {
        int special = rand.nextInt(100);
        if (special < 10) {
            ItemStack gun = randomGun();
            if (!gun.isEmpty()) {
                return gun;
            }
        } else if (special < 20) {
            java.util.List<net.minecraft.world.item.Item> pool = moddedPool();
            if (!pool.isEmpty()) {
                net.minecraft.world.item.Item it = pool.get(rand.nextInt(pool.size()));
                return new ItemStack(it, 1 + rand.nextInt(3));
            }
        }
        int r = rand.nextInt(100);
        if (r < 4) return new ItemStack(Items.DIAMOND, 1);
        if (r < 12) return new ItemStack(Items.GOLDEN_APPLE, 1);
        if (r < 22) return new ItemStack(Items.EMERALD, 2 + rand.nextInt(3));
        if (r < 34) return new ItemStack(Items.ENDER_PEARL, 1 + rand.nextInt(2));
        if (r < 46) return new ItemStack(Items.EXPERIENCE_BOTTLE, 2 + rand.nextInt(3));
        if (r < 60) return new ItemStack(Items.GOLD_INGOT, 2 + rand.nextInt(3));
        if (r < 76) return new ItemStack(Items.IRON_INGOT, 3 + rand.nextInt(4));
        if (r < 90) return new ItemStack(Items.GUNPOWDER, 3 + rand.nextInt(4));
        return new ItemStack(Items.ARROW, 8 + rand.nextInt(9));
    }

    private static final class Mission {
        private final ServerLevel level;
        private final ServerPlayer player;
        private final BlockPos center;
        private final ServerBossEvent bar;

        private int elapsed;
        private int hold;
        private boolean done;
        private boolean announced;
        private int hintTick;
        /** 据点那根光柱（隐形实体） */


        private Mission(ServerLevel level, ServerPlayer player, BlockPos center) {
            this.level = level;
            this.player = player;
            this.center = center;
            this.bar = new ServerBossEvent(
                    Component.literal("据点 · 前往"),
                    BossEvent.BossBarColor.YELLOW,
                    BossEvent.BossBarOverlay.PROGRESS);
            this.bar.setProgress(0.0F);
        }

        private void begin() {
            // 队伍任务：进度条挂到全队，谁在圈里都算
            QuestTeam.syncBar(this.bar, player);
            // 铃还在响的时候先把话说掉，免得话机消失得太突然
            QuestTeam.say(player, "……通了。听好了，只说一遍。往那边去，有块空地。队里谁站进去都行。", 3600L);
            QuestTeam.say(player, "撑住一分钟，钱就到了。撑不住，就当没这通电话。", 3400L);
            level.sendParticles(ParticleTypes.PORTAL,
                    center.getX() + 0.5D, center.getY() + 1.0D, center.getZ() + 0.5D,
                    48, 0.6D, 0.9D, 0.6D, 0.3D);
            beamToAll(true);
            // 光柱：直接插一个原版信标（绿玻璃染色），原版自己会把光柱画出来
            QuestBeacon.place(level, center);
            level.playSound(null, center, SoundEvents.ENDERMAN_TELEPORT, SoundSource.NEUTRAL, 0.8F, 0.7F);
            // 面板卡：跟红衣学姐那张一个模子，才看得见进度和取消按钮
            JiuweiNetwork.sendPhoneQuestCard(player, "占领据点",
                    "在绿光柱底下守满 60 秒",
                    "据点 " + center.getX() + " " + center.getY() + " " + center.getZ(),
                    "奖励 2500 经济 + 3 件补给", true);
            // 光柱：只推坐标，客户端自己画信标同款光束（实体同步在实测里看不到）
        }

        private boolean inCircle() {
            if (player.level() != level || player.isDeadOrDying() || player.isSpectator()) {
                return false;
            }
            double dx = player.getX() - (center.getX() + 0.5D);
            double dz = player.getZ() - (center.getZ() + 0.5D);
            double dy = player.getY() - center.getY();
            return dx * dx + dz * dz <= RADIUS * RADIUS && Math.abs(dy) <= 8.0D;
        }

        private boolean tick() {
            if (done) {
                return false;
            }
            // 队伍任务：接单人不在现场也没关系，只要他还活着这单就继续
            if (!player.isAlive()) {
                abort();
                return false;
            }
            elapsed++;
            if (elapsed % 20 == 0) {
                QuestTeam.syncBar(bar, player);
            }
            // 拖得越久，圈里这些怪越狠（通用强化，最高 5 档）
            if (elapsed % 100 == 0) {
                int tier = QuestScaling.tier(elapsed);
                if (tier > 0) {
                    QuestScaling.buffArea(level, new AABB(
                            center.getX() - 32.0D, center.getY() - 12.0D, center.getZ() - 32.0D,
                            center.getX() + 32.0D, center.getY() + 16.0D, center.getZ() + 32.0D), tier);
                }
            }
            ServerPlayer standing = insideWho();
            boolean inside = standing != null;
            if (inside) {
                hold++;
                if (!announced) {
                    announced = true;
                    bar.setColor(BossEvent.BossBarColor.BLUE);
                    QuestTeam.toastIn(level, player, "占点中 · 别出去");
                    level.playSound(null, center, SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.BLOCKS, 1.0F, 1.2F);
                }
            }

            if (hold >= HOLD_TICKS) {
                finish();
                return false;
            }
            if (elapsed >= TIME_LIMIT) {
                fail();
                return false;
            }

            // 一圈光点 + 一道光柱
            if (elapsed % 5 == 0) {
                ring();
            }
            // 光柱坐标每秒重推一次，客户端换维度 / 重连后也能补上
            if (elapsed % 20 == 0) {
                beamToAll(true);
            }
            // 圈里补怪
            if (elapsed % 60 == 0) {
                reinforce(inside);
            }
            // 进度条 + 动作栏方向
            float pct = Mth.clamp(hold / (float) HOLD_TICKS, 0.0F, 1.0F);
            int left = Math.max(0, (TIME_LIMIT - elapsed) / 20);
            bar.setProgress(pct);
            if (inside) {
                bar.setName(Component.literal("据点 · 占领 " + Mth.floor(pct * 100.0F) + "%   剩 "
                        + (left / 60) + ":" + String.format("%02d", left % 60)
                        + QuestScaling.tag(QuestScaling.tier(elapsed))));
            } else {
                bar.setName(Component.literal("据点 · 前往   剩 " + (left / 60) + ":"
                        + String.format("%02d", left % 60)
                        + QuestScaling.tag(QuestScaling.tier(elapsed))));
                if (--hintTick <= 0) {
                    hintTick = 20;
                    // 每个队员各自算"自己"相对据点的方位
                    for (ServerPlayer p : QuestTeam.membersIn(level, player)) {
                        p.displayClientMessage(Component.literal(bearing(p, center)), true);
                    }
                }
            }
            return true;
        }

        /** 地面光环 */
        private void ring() {
            double cx = center.getX() + 0.5D;
            double cy = center.getY() + 0.12D;
            double cz = center.getZ() + 0.5D;
            int points = 64;
            for (int i = 0; i < points; i++) {
                double a = i * Math.PI * 2.0D / points;
                level.sendParticles(ParticleTypes.END_ROD,
                        cx + Math.cos(a) * RADIUS, cy, cz + Math.sin(a) * RADIUS, 1, 0.0D, 0.0D, 0.0D, 0.0D);
            }
        }

        /** 中心光柱：向上 60 格，每 5 格一个点 */
        /** 据点光柱：绿色，一路冲上天，好让别人看见这个点 */
        private void beam() {
            double cx = center.getX() + 0.5D;
            double cz = center.getZ() + 0.5D;
            for (int y = 1; y <= 90; y += 2) {
                level.sendParticles(ParticleTypes.HAPPY_VILLAGER, cx, center.getY() + y, cz,
                        1, 0.07D, 0.0D, 0.07D, 0.0D);
            }
            for (int y = 5; y <= 90; y += 10) {
                level.sendParticles(ParticleTypes.GLOW, cx, center.getY() + y, cz,
                        1, 0.05D, 0.0D, 0.05D, 0.0D);
            }
        }

        /**
         * 队里谁站在圈里：占圈判定对全队开放 —— 接单人蹲家里，队员站进去一样算进度。
         * 返回圈内的那个人（给"别出去"这句提示用），没人站着返回 null。
         */
        private ServerPlayer insideWho() {
            for (ServerPlayer p : QuestTeam.membersIn(level, player)) {
                double dx = p.getX() - (center.getX() + 0.5D);
                double dz = p.getZ() - (center.getZ() + 0.5D);
                double dy = p.getY() - center.getY();
                if (dx * dx + dz * dz <= RADIUS * RADIUS && Math.abs(dy) <= 8.0D) {
                    return p;
                }
            }
            return null;
        }

        /** 光柱推给队里同维度的人 */
        private void beamToAll(boolean on) {
            for (ServerPlayer p : QuestTeam.membersIn(level, player)) {
                JiuweiNetwork.sendBeam(p, center, on);
            }
        }

        /** 队里离据点最近的那个活人（补怪仇恨跟着他） */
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

        /** 圈内补怪：人越多守得越久，补得越凶 */
        private void reinforce(boolean inside) {
            AABB box = new AABB(center.getX() - RADIUS, center.getY() - 4.0D, center.getZ() - RADIUS,
                    center.getX() + RADIUS, center.getY() + 6.0D, center.getZ() + RADIUS);
            int cap = QuestScaling.rampCap(hold, 8, CROWD_CAP);
            if (QuestGear.count(level, box) >= cap) {
                return;
            }
            int count = QuestScaling.waveSize(hold, 4, 6) + (inside ? 1 : 0);
            RandomSource rand = level.random;
            for (int i = 0; i < count; i++) {
                double a = rand.nextDouble() * Math.PI * 2.0D;
                double r = 2.5D + rand.nextDouble() * (RADIUS - 3.0D);
                int x = center.getX() + Mth.floor(Math.cos(a) * r);
                int z = center.getZ() + Mth.floor(Math.sin(a) * r);
                BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                        new BlockPos(x, center.getY() - 4, z));
                if (!level.getBlockState(top).isAir() || !level.getBlockState(top.above()).isAir()) {
                    continue;
                }
                EntityType<?> type = pickType(rand);
                Entity entity = type.create(level);
                if (entity == null) {
                    continue;
                }
                entity.moveTo(top.getX() + 0.5D, top.getY(), top.getZ() + 0.5D, rand.nextFloat() * 360.0F, 0.0F);
                if (entity instanceof Mob mob) {
                    mob.setPersistenceRequired();
                    if (mob instanceof Monster) {
                        mob.setTarget(lead());
                    }
                    // 头盔必有（白天不晒火），其余按拖堂档位概率配装
                    QuestGear.mark(mob);
                    QuestGear.dress(mob, rand, QuestScaling.tier(hold));
                }
                level.addFreshEntity(entity);
                level.sendParticles(ParticleTypes.SMOKE,
                        top.getX() + 0.5D, top.getY() + 0.6D, top.getZ() + 0.5D, 10, 0.3D, 0.4D, 0.3D, 0.01D);
            }
        }

        private EntityType<?> pickType(RandomSource rand) {
            int r = rand.nextInt(100);
            // 守得越久，越容易出硬怪
            int hard = Math.min(35, hold / 40);
            if (r < hard) {
                return rand.nextBoolean() ? EntityType.WITCH : EntityType.CREEPER;
            }
            if (r < 45) {
                return EntityType.SKELETON;
            }
            if (r < 70) {
                return EntityType.SPIDER;
            }
            return EntityType.ZOMBIE;
        }

        private void finish() {
            System.out.println("[capture] 占领完成，+2500 经济");
            beamToAll(false);
            QuestBeacon.remove(level);
            done = true;
            bar.setColor(BossEvent.BossBarColor.GREEN);
            bar.setProgress(1.0F);
            bar.setName(Component.literal("据点 · 已占领"));
            bar.removeAllPlayers();

            RandomSource rand = player.getRandom();
            // 接单人 2500 + 3 件；队员协作 1000 + 2 件（谁站在圈里守住的都算）
            QuestTeam.reward(player, 2500, 1000, 3, 2, rand);
            // 完成任务：九尾复活倒计时减 5 秒
            com.ziyete.jiuwei.link.FoxRevive.onQuestDone(player);
            com.ziyete.jiuwei.link.PlayerRevive.onQuestDone(player);
            QuestTeam.say(player, "守住了。接单的 2500 点，队里的都记协作奖，东西在背包里。", 3600L);
            JiuweiNetwork.sendQuestSync(player, false, 0, 0, 0, BlockPos.ZERO, false, "");

            double cx = center.getX() + 0.5D;
            double cy = center.getY() + 1.0D;
            double cz = center.getZ() + 0.5D;
            level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, cx, cy, cz, 40, 0.5D, 1.2D, 0.5D, 0.15D);
            level.sendParticles(ParticleTypes.FIREWORK, cx, cy + 2.0D, cz, 60, 1.2D, 1.8D, 1.2D, 0.12D);
            level.playSound(null, center, SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 1.0F, 1.0F);
            level.playSound(null, center, SoundEvents.BELL_BLOCK, SoundSource.BLOCKS, 1.2F, 0.8F);
        }

        private void fail() {
            System.out.println("[capture] 超时失败");
            beamToAll(false);
            QuestBeacon.remove(level);
            done = true;
            bar.setColor(BossEvent.BossBarColor.RED);
            bar.setName(Component.literal("据点 · 失守"));
            bar.removeAllPlayers();
            QuestTeam.say(player, "时间到了。那边现在空着，这通电话算白打。", 3400L);
            QuestTeam.toastIn(level, player, "据点失守");
            JiuweiNetwork.sendQuestSync(player, false, 0, 0, 0, BlockPos.ZERO, false, "");
            level.playSound(null, center, SoundEvents.BELL_BLOCK, SoundSource.BLOCKS, 1.0F, 0.6F);
        }

        private void abort() {
            beamToAll(false);
            QuestBeacon.remove(level);
            done = true;
            bar.removeAllPlayers();
            JiuweiNetwork.sendQuestSync(player, false, 0, 0, 0, BlockPos.ZERO, false, "");
        }
    }
}











