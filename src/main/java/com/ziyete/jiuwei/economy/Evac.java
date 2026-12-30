package com.ziyete.jiuwei.economy;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.UUID;

/**
 * 紧急撤离（商店页两个选项的服务端实现）。
 *
 * 立即撤离  $35000：扣费 → 直接传回复活点 → 余额按 economyToXp 折经验（先扣 5% 损耗）
 * 紧急撤离  $11000：扣费 → 100 格内立据点（绿光柱 + 地面圆环，半径默认 12）
 *                   → 45 秒倒计时（屏幕中央大标题，500 格内可见）
 *                   → 结束时把圈内玩家一起传回复活点，各自结算经济
 *
 * 复活点口径：床 / 重生锚优先，没有就回世界出生点。
 * 配置文件：config/jiuwei-evac.properties
 */
public final class Evac {

    private static final Path FILE = FMLPaths.CONFIGDIR.get().resolve("jiuwei-evac.properties");

    // ---- 可调参数（读取配置文件） ----
    private static int economyToXp = 5;
    private static int lossPercent = 5;
    private static int costImmediate = 35000;
    private static int costBeacon = 11000;
    private static int radius = 12;
    private static int countdown = 45;
    private static int beaconRange = 100;
    private static int visibleRange = 150;
    private static boolean spawnMonsters = true;
    private static int spawnIntervalTicks = 60;
    private static int maxMonsters = 15;
    private static int spawnRadiusExtra = 10;
    private static int alertRange = 5000;

    /** 当前据点（同一时间只允许一个） */
    private static Task task;

    private Evac() {}

    /** 一次撤离据点 */
    private static final class Task {
        final ServerLevel level;
        final double x;
        final double y;
        final double z;
        final int radius;
        final long endTick;
        final long startTick;
        final UUID owner;
        int spawned;

        Task(ServerLevel level, double x, double y, double z, int radius, long startTick, long endTick,
             UUID owner) {
            this.level = level;
            this.x = x;
            this.y = y;
            this.z = z;
            this.radius = radius;
            this.startTick = startTick;
            this.endTick = endTick;
            this.owner = owner;
        }
    }

    // ---------------- 配置 ----------------

    public static synchronized void load() {
        try {
            if (!Files.exists(FILE)) {
                save();
                return;
            }
            Properties p = new Properties();
            try (InputStream in = Files.newInputStream(FILE)) {
                p.load(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8));
            }
            economyToXp = intOf(p, "economyToXp", 5, 0, 1000);
            lossPercent = intOf(p, "lossPercent", 5, 0, 100);
            costImmediate = intOf(p, "costImmediate", 35000, 0, 1_000_000);
            costBeacon = intOf(p, "costBeacon", 11000, 0, 1_000_000);
            radius = intOf(p, "radius", 12, 2, 64);
            countdown = intOf(p, "countdown", 45, 5, 600);
            beaconRange = intOf(p, "beaconRange", 100, 10, 100);
            visibleRange = intOf(p, "visibleRange", 150, 32, 2000);
            spawnMonsters = Boolean.parseBoolean(p.getProperty("spawnMonsters", "true").trim());
            spawnIntervalTicks = intOf(p, "spawnIntervalTicks", 60, 10, 1200);
            maxMonsters = intOf(p, "maxMonsters", 15, 0, 100);
            spawnRadiusExtra = intOf(p, "spawnRadiusExtra", 10, 2, 48);
            alertRange = intOf(p, "alertRange", 5000, 100, 20000);
        } catch (Exception e) {
            com.mojang.logging.LogUtils.getLogger().warn("[九尾撤离] 读取配置失败：{}", e.toString());
        }
    }

    public static synchronized void save() {
        Properties p = new Properties();
        p.setProperty("economyToXp", String.valueOf(economyToXp));
        p.setProperty("lossPercent", String.valueOf(lossPercent));
        p.setProperty("costImmediate", String.valueOf(costImmediate));
        p.setProperty("costBeacon", String.valueOf(costBeacon));
        p.setProperty("radius", String.valueOf(radius));
        p.setProperty("countdown", String.valueOf(countdown));
        p.setProperty("beaconRange", String.valueOf(beaconRange));
        p.setProperty("visibleRange", String.valueOf(visibleRange));
        p.setProperty("spawnMonsters", String.valueOf(spawnMonsters));
        p.setProperty("spawnIntervalTicks", String.valueOf(spawnIntervalTicks));
        p.setProperty("maxMonsters", String.valueOf(maxMonsters));
        p.setProperty("spawnRadiusExtra", String.valueOf(spawnRadiusExtra));
        p.setProperty("alertRange", String.valueOf(alertRange));
        try {
            Files.createDirectories(FILE.getParent());
            try (OutputStream out = Files.newOutputStream(FILE)) {
                p.store(new java.io.OutputStreamWriter(out, java.nio.charset.StandardCharsets.UTF_8),
                        "jiuwei emergency evacuation");
            }
        } catch (Exception e) {
            com.mojang.logging.LogUtils.getLogger().warn("[九尾撤离] 保存配置失败：{}", e.toString());
        }
    }

    private static int intOf(Properties p, String key, int fallback, int min, int max) {
        try {
            int v = Integer.parseInt(p.getProperty(key, String.valueOf(fallback)).trim());
            return Math.max(min, Math.min(max, v));
        } catch (Exception ignored) {
            return fallback;
        }
    }

    // ---------------- 两个入口 ----------------

    /** 立即撤离：扣 35000 → 直接传送 → 结算 */
    public static void immediate(ServerPlayer player) {
        if (pending(player)) {
            player.displayClientMessage(Component.literal("已有展开中的撤离据点，等它结束再来")
                    .withStyle(ChatFormatting.YELLOW), true);
            return;
        }
        if (!Wallet.spend(player, costImmediate)) {
            return;
        }
        settle(player);
        teleportHome(player);
        player.playNotifySound(SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 1.0F, 1.2F);
        player.displayClientMessage(Component.literal("已撤离至记录点").withStyle(ChatFormatting.GREEN), true);
    }

    /** 紧急撤离：扣 11000 → 立据点 → 45 秒后圈内一起走 */
    public static void beacon(ServerPlayer player) {
        if (pending(player)) {
            player.displayClientMessage(Component.literal("已有展开中的撤离据点，等它结束再来")
                    .withStyle(ChatFormatting.YELLOW), true);
            return;
        }
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }
        if (!Wallet.spend(player, costBeacon)) {
            return;
        }
        BlockPos spot = findSpot(level, player);
        if (spot == null) {
            Wallet.add(player, costBeacon);
            player.displayClientMessage(Component.literal("附近找不到能立据点的平地，钱已退回")
                    .withStyle(ChatFormatting.RED), true);
            return;
        }
        long end = level.getServer().getTickCount() + countdown * 20L;
        long start = level.getServer() == null ? level.getGameTime() : level.getServer().getTickCount();
        task = new Task(level, spot.getX() + 0.5D, spot.getY(), spot.getZ() + 0.5D,
                radius, start, end, player.getUUID());

        player.displayClientMessage(Component.literal(
                "撤离点已标记：站进 " + radius + " 格圈内，" + countdown + " 秒后集体撤离")
                .withStyle(ChatFormatting.GREEN), false);
        player.playNotifySound(SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 1.0F, 1.0F);
        drawMark(task);                       // 立刻画一次地面圈，不用等下一个 tick 边界
        broadcastHud(level, task, countdown, true);
        alertNearby(level, task);             // 监视者通报：附近玩家收到一个模糊坐标
    }

    /**
     * 撤离点立起后通报附近玩家（默认 5000 格内）：
     * 「监视者：有人在（x，y，z）有人呼叫了紧急撤离」
     * 坐标是模糊过的——每轴随机偏 30~60 格；若正好偏成 0,0,0，就报 30,0,30。
     */
    private static void alertNearby(ServerLevel level, Task t) {
        var random = level.getRandom();
        int fuzz = 30 + random.nextInt(31);
        int cx = (int) Math.floor(t.x) + (random.nextBoolean() ? fuzz : -fuzz);
        int cz = (int) Math.floor(t.z) + (random.nextBoolean() ? fuzz : -fuzz);
        int cy = (int) Math.floor(t.y);
        if (cx == 0 && cy == 0 && cz == 0) {
            cx = 30;
            cz = 30;
        }
        String line = "有人在（" + cx + "，" + cy + "，" + cz + "）附近有人呼叫了紧急撤离";
        Component chat = Component.literal("监视者：" + line).withStyle(ChatFormatting.GOLD);
        for (ServerPlayer p : new java.util.ArrayList<>(level.players())) {
            if (p.distanceToSqr(t.x, t.y, t.z) <= (double) alertRange * alertRange) {
                com.ziyete.jiuwei.network.JiuweiNetwork.sendDialogueTimed(p, "监视者", line, 0, 6000L);
                p.displayClientMessage(chat, false);       // 字幕放完，聊天栏也留一条
            }
        }
    }

    private static boolean pending(ServerPlayer player) {
        return busy();
    }

    /** 有没有正在倒数的据点（地图撤离点激活前也要查这个） */
    public static boolean busy() {
        Task t = task;
        // 据点还活着就算占用（哪怕发起者换了维度）
        return t != null && t.level.getServer() != null && t.level.getServer().getTickCount() < t.endTick;
    }

    /**
     * 地图撤离点起身：点位已经在地上（{@code economy.EvacPoints} 生成的），
     * 这里不收费、不找地，只负责立倒计时 + 光柱 + 结算，和付费据点共用同一个 Task。
     */
    public static boolean startPoint(ServerPlayer player, BlockPos spot, int seconds,
                                     boolean alert, String title) {
        if (busy()) {
            player.displayClientMessage(Component.literal("已有展开中的撤离据点，等它结束再来")
                    .withStyle(ChatFormatting.YELLOW), true);
            return false;
        }
        if (!(player.level() instanceof ServerLevel level) || level.getServer() == null) {
            return false;
        }
        boolean urgent = TYPE_URGENT_TITLE.equals(title);
        long start = level.getServer().getTickCount();
        long end = start + (long) seconds * 20L;
        task = new Task(level, spot.getX() + 0.5D, spot.getY(), spot.getZ() + 0.5D,
                radius, start, end, player.getUUID());

        player.displayClientMessage(Component.literal(
                        title + "已激活：站进 " + radius + " 格圈内，" + seconds + " 秒后集体撤离")
                .withStyle(urgent ? ChatFormatting.GOLD : ChatFormatting.GREEN), false);
        player.playNotifySound(SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.9F,
                urgent ? 1.3F : 1.0F);
        drawMark(task);                       // 立刻画一次地面圈，不用等下一个 tick 边界
        broadcastHud(level, task, seconds, true);
        if (alert) {
            alertNearby(level, task);         // 只给紧急撤离发模糊坐标通报，普通点保持低调
        }
        // 只要开始倒计时就一定刷怪：起手先丢一只到圈外，后面按 spawnIntervalTicks 继续
        if (spawnMonsters && spawnIntervalTicks > 0) {
            spawnAt(task);
        }
        return true;
    }

    /** 紧急撤离用的标题字，避免各处硬编码中文对不上 */
    public static final String TYPE_URGENT_TITLE = "紧急撤离";

    // ---------------- 每 tick 推进 ----------------

    public static void tick(MinecraftServer server) {
        Task t = task;
        if (t == null) {
            return;
        }
        long now = server.getTickCount();
        if (now >= t.endTick) {
            // 跨维度传送会把玩家从当前 level 的 players 列表里摘掉，必须遍历副本，否则 CME 崩服
            for (ServerPlayer player : new java.util.ArrayList<>(t.level.players())) {
                if (inside(player, t)) {
                    // 先单独清掉他自己的 HUD：跨维度传送后他就收不到下面的广播了
                    com.ziyete.jiuwei.network.JiuweiNetwork.sendEvacHud(player, 0, false, false, t.x, t.y, t.z);
                    settle(player);
                    teleportHome(player);
                    player.playNotifySound(SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 1.0F, 1.2F);
                    player.displayClientMessage(Component.literal("撤离完成").withStyle(ChatFormatting.GREEN), true);
                }
            }
            broadcastHud(t.level, t, 0, false);
            task = null;
            return;
        }
        int remain = (int) ((t.endTick - now + 19L) / 20L);
        if (now % 20 == 0) {
            drawMark(t);
        }
        if (now % 20 == 0) {
            broadcastHud(t.level, t, remain, true);
        }
        // 撤离点激活期间持续涌怪：每 spawnIntervalTicks 一只，总数封顶（地图绿色点不涌）
        if (spawnMonsters && spawnIntervalTicks > 0) {
            long elapsed = now - t.startTick;
            int shouldHave = (int) (elapsed / spawnIntervalTicks);
            int attempts = 0;
            while (t.spawned < shouldHave && t.spawned < maxMonsters && attempts < 6) {
                attempts++;
                spawnAt(t);
            }
        }
    }

    /** 在据点圈外一圈随机位置刷一只敌对生物，目标锁定最近的圈内玩家 */
    private static void spawnAt(Task t) {
        t.spawned++;                      // 先记一次，找不到落点也算掉，避免调用方死循环
        ServerLevel level = t.level;
        var random = level.getRandom();
        double angle = random.nextDouble() * Math.PI * 2.0D;
        double dist = t.radius + 2.0D + random.nextDouble() * Math.max(1, spawnRadiusExtra);
        int x = (int) Math.floor(t.x + Math.cos(angle) * dist);
        int z = (int) Math.floor(t.z + Math.sin(angle) * dist);
        BlockPos pos = usable(level, x, z, t.y);
        if (pos == null) {
            return;
        }
        int roll = random.nextInt(10);
        net.minecraft.world.entity.Entity entity = roll < 6
                ? net.minecraft.world.entity.EntityType.ZOMBIE.create(level)
                : (roll < 8 ? net.minecraft.world.entity.EntityType.HUSK.create(level)
                : net.minecraft.world.entity.EntityType.SKELETON.create(level));
        if (entity == null) {
            return;
        }
        entity.moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D,
                random.nextFloat() * 360.0F, 0.0F);
        if (entity instanceof net.minecraft.world.entity.monster.Monster monster) {
            ServerPlayer nearest = null;
            double best = Double.MAX_VALUE;
            for (ServerPlayer p : level.players()) {
                if (!p.isAlive()) {
                    continue;
                }
                double d = p.distanceToSqr(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D);
                if (d < best) {
                    best = d;
                    nearest = p;
                }
            }
            if (nearest != null) {
                monster.setTarget(nearest);
            }
        }
        level.addFreshEntity(entity);
    }

    /** 绿光柱 + 地面圆环：只发给 visibleRange 内的玩家 */
    private static void drawMark(Task t) {
        ServerLevel level = t.level;
        for (ServerPlayer viewer : level.players()) {
            if (viewer.distanceToSqr(t.x, t.y, t.z) > (double) visibleRange * visibleRange) {
                continue;
            }
            // 地面圈：48 个点
            int points = 48;
            for (int i = 0; i < points; i++) {
                double angle = Math.PI * 2.0D * i / points;
                double px = t.x + Math.cos(angle) * t.radius;
                double pz = t.z + Math.sin(angle) * t.radius;
                double py = groundY(level, px, pz, t.y);
                level.sendParticles(viewer, ParticleTypes.HAPPY_VILLAGER, true,
                        px, py + 0.35D, pz, 2, 0.0D, 0.0D, 0.0D, 0.0D);
            }
            // 光柱由客户端 JiuweiEvacBeam 用原版信标绘制（不放方块），这里只补几粒末影光点做即时定位
            for (int dy = 0; dy <= 36; dy += 6) {
                level.sendParticles(viewer, ParticleTypes.END_ROD, true,
                        t.x, t.y + dy, t.z, 2, 0.10D, 0.35D, 0.10D, 0.005D);
            }
        }
    }

    private static void broadcastHud(ServerLevel level, Task t, int seconds, boolean active) {
        for (ServerPlayer viewer : level.players()) {
            if (viewer.distanceToSqr(t.x, t.y, t.z) > (double) visibleRange * visibleRange) {
                continue;
            }
            com.ziyete.jiuwei.network.JiuweiNetwork.sendEvacHud(viewer, seconds, active,
                    inside(viewer, t), t.x, t.y, t.z);
        }
    }

    // ---------------- 结算 / 传送 ----------------

    /**
     * 结算：经验按「撤离时全部经济 × economyToXp」给，经济只扣 lossPercent 不清零。
     * 例：1000 经济 → 经验 +5000，经济保留 950。
     */
    public static void settle(ServerPlayer player) {
        int coins = Wallet.get(player);
        if (coins <= 0) {
            return;
        }
        int xp = coins * economyToXp;
        int loss = coins * lossPercent / 100;
        int keep = coins - loss;
        Wallet.set(player, keep);
        if (xp > 0) {
            player.giveExperiencePoints(xp);
        }
        player.displayClientMessage(Component.literal(
                "撤离结算：经济 " + coins + " → 保留 " + keep + "（扣 " + lossPercent + "%） · 经验 +" + xp)
                .withStyle(ChatFormatting.GRAY), false);
    }

    /**
     * 复活点：床/重生锚优先，否则世界出生点。
     * 落点不信任存档里存的任何 y：先强加载目标区块，再按「脚下实心 + 两格空气」现扫一列。
     * 老版本直接拿 getHeight 当 y，遇到空柱（恶地洞、被掏空的地皮、虚空边缘、未生成区块）会返回
     * 世界最低点 -64，人就被丢进虚空；下界还会返回 127 把人放到基岩天花板上面。
     */
    public static void teleportHome(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        BlockPos respawn = player.getRespawnPosition();
        ServerLevel target = null;
        BlockPos landing = null;
        if (respawn != null) {
            target = server.getLevel(player.getRespawnDimension());
            if (target != null && !validRespawnBlock(target, respawn)) {
                target = null;   // 床被拆了 / 锚点不在：这条记录作废，别按它的坐标落
            }
            if (target != null) {
                landing = safeLanding(target, respawn.getX(), respawn.getZ(), respawn.getY() + 1);
            }
        }
        if (target == null || landing == null) {
            target = server.overworld();
            BlockPos spawn = target.getSharedSpawnPos();
            landing = safeLanding(target, spawn.getX(), spawn.getZ(), spawn.getY());
        }
        player.teleportTo(target, landing.getX() + 0.5D, landing.getY(), landing.getZ() + 0.5D,
                player.getYRot(), player.getXRot());
        player.fallDistance = 0.0F;
        player.setDeltaMovement(0.0D, 0.0D, 0.0D);
    }

    /** 床或重生锚还在原位才算有效（1.20.1 里被拆掉的床不会自动清空 respawn 记录） */
    private static boolean validRespawnBlock(ServerLevel level, BlockPos pos) {
        net.minecraft.world.level.block.state.BlockState state = level.getBlockState(pos);
        return state.getBlock() instanceof net.minecraft.world.level.block.BedBlock
                || state.is(net.minecraft.world.level.block.Blocks.RESPAWN_ANCHOR);
    }

    /**
     * 找一个真能站住的落点：先在 hintY 附近上下扫（保住地下基地这种不在水平面的家），
     * 附近没有就整列从顶往下扫；整列都没有固体地面（虚空、空区块）返回 null 交给世界出生点兜底。
     */
    private static BlockPos safeLanding(ServerLevel level, int x, int z, int hintY) {
        level.getChunk(x >> 4, z >> 4);                    // 先把区块加载出来再量，不然读到的全是空
        boolean nether = level.dimension().equals(Level.NETHER);
        int min = level.getMinBuildHeight();
        int maxY = level.getMaxBuildHeight() - 3;
        if (nether) {
            maxY = Math.min(maxY, 120);                    // 天花板以下，别又落到基岩顶上
        }
        int hint = Math.max(min + 2, Math.min(maxY, hintY));
        BlockPos near = scanColumn(level, x, z, Math.min(maxY, hint + 6), Math.max(min + 2, hint - 12));
        if (near != null) {
            return near;
        }
        BlockPos any = scanColumn(level, x, z, maxY, min + 2);
        if (any != null) {
            return any;
        }
        // 一列里连一块实心都没有：这片是虚空/空区块，退回世界出生点再算一次
        return null;
    }

    // ---------------- 据点选址 ----------------

    private static BlockPos findSpot(ServerLevel level, ServerPlayer player) {
        java.util.Random random = new java.util.Random(player.getUUID().getLeastSignificantBits() ^ level.getGameTime());
        // 先在正前方 4~10 格找：点完立刻能看见圆环和光柱
        double yaw = Math.toRadians(player.getYRot());
        double fx = -Math.sin(yaw);
        double fz = Math.cos(yaw);
        for (int attempt = 0; attempt < 40; attempt++) {
            double dist = 4.0D + random.nextDouble() * 6.0D;
            double side = (random.nextDouble() - 0.5D) * dist;      // 左右各半个距离
            int x = (int) Math.floor(player.getX() + fx * dist - fz * side);
            int z = (int) Math.floor(player.getZ() + fz * dist + fx * side);
            BlockPos pos = usable(level, x, z, player.getY());
            if (pos != null) {
                return pos;
            }
        }
        // 前方没地方再退回周围随机（12 ~ beaconRange）
        for (int attempt = 0; attempt < 48; attempt++) {
            double angle = random.nextDouble() * Math.PI * 2.0D;
            double dist = 12 + random.nextDouble() * Math.max(1, beaconRange - 20);
            int x = (int) Math.floor(player.getX() + Math.cos(angle) * dist);
            int z = (int) Math.floor(player.getZ() + Math.sin(angle) * dist);
            BlockPos pos = usable(level, x, z, player.getY());
            if (pos != null) {
                return pos;
            }
        }
        return null;
    }

    /**
     * 这一格能不能立点：脚下实心、本格与上方一格是空气。
     * 下界不能用 getHeight —— 它会返回基岩天花板顶（y=127），撤离点会飘在头顶上，
     * 所以下界改成从接近玩家的高度往下扫一列。
     */
    private static BlockPos usable(ServerLevel level, int x, int z, double nearY) {
        if (level.dimension().equals(Level.NETHER)) {
            int from = Math.min(level.getMaxBuildHeight() - 4, (int) Math.floor(nearY) + 16);
            int to = Math.max(level.getMinBuildHeight() + 3, (int) Math.floor(nearY) - 40);
            BlockPos found = scanColumn(level, x, z, from, to);
            if (found != null) {
                return found;
            }
            return scanColumn(level, x, z, level.getMaxBuildHeight() - 4, level.getMinBuildHeight() + 3);
        }
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        BlockPos pos = new BlockPos(x, y, z);
        if (!level.getBlockState(pos.below()).isSolid()) {
            return null;
        }
        if (!level.getBlockState(pos).isAir() || !level.getBlockState(pos.above()).isAir()) {
            return null;
        }
        return pos;
    }

    /** 从高往低扫一列，返回第一个「脚下实心 + 本格与上方是空气」的位置 */
    private static BlockPos scanColumn(ServerLevel level, int x, int z, int fromY, int toY) {
        for (int y = fromY; y >= toY; y--) {
            BlockPos p = new BlockPos(x, y, z);
            if (level.getBlockState(p).isAir() && level.getBlockState(p.above()).isAir()
                    && level.getBlockState(p.below()).isSolid()) {
                return p;
            }
        }
        return null;
    }

    /** 地面高度：下界不能取 getHeight（会给基岩天花板），直接用据点高度 */
    private static double groundY(ServerLevel level, double x, double z, double fallbackY) {
        if (level.dimension().equals(Level.NETHER)) {
            return fallbackY;
        }
        return level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                (int) Math.floor(x), (int) Math.floor(z));
    }

    private static boolean inside(ServerPlayer player, Task t) {
        if (player.level() != t.level) {
            return false;
        }
        double dx = player.getX() - t.x;
        double dz = player.getZ() - t.z;
        double dy = Math.abs(player.getY() - t.y);
        return dx * dx + dz * dz <= (double) t.radius * t.radius && dy <= 24.0D;
    }
}
