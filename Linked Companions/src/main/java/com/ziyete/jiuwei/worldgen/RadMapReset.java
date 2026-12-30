package com.ziyete.jiuwei.worldgen;

import com.ziyete.jiuwei.block.SupplyCrateBlockEntity;
import com.ziyete.jiuwei.command.JiuweiCommands;
import com.ziyete.jiuwei.economy.EvacPoints;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;

import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 辐射图的"打完即销毁"。
 *
 * <p><b>0.6.0 起的做法：换地盘，不删文件。</b>
 * 上一版是"人走光 → 删维度 region 文件 → 下次重新生成"，但同一台服务器不重启时，
 * 区块还在服务端内存里、RegionFile 也还开着，玩家重进看到的就是内存里那张旧图
 * （Windows 上连文件都未必删得掉）。现在改成：作废时只把轮次 +1，而
 * {@link RadiationChunkGenerator} 会把整张图沿 +X 平移 {@code round * ROUND_SPACING} 格。
 * 新一轮落在一片从未生成过的坐标上，所以**不用重启**也是全新的地形与街区布局。
 *
 * <p>旧区域的文件不会无限涨：服务器启动时调 {@link #cleanupOnStartup} 把不属于当前轮的
 * region / entities / poi 文件删掉（那时没人用、没有文件句柄，删得干净）。
 */
public final class RadMapReset {

    /** 平台半宽（768 的图） */
    private static final int HALF = 384;
    private static final long CHECK_INTERVAL = 20L;

    private static long lastCheck;

    private RadMapReset() {}

    /** 挂在服务端 tick（Forge 的 LevelTick / Fabric 的 END_SERVER_TICK），任意维度都可以调 */
    public static void tick(ServerLevel anyLevel) {
        long now = anyLevel.getGameTime();
        if (now - lastCheck < CHECK_INTERVAL) {
            return;
        }
        lastCheck = now;
        MinecraftServer server = anyLevel.getServer();
        if (server == null) {
            return;
        }
        ServerLevel dim = server.getLevel(JiuweiCommands.RAD_DIM);
        if (dim == null) {
            return;
        }
        RadZoneData data = RadZoneData.get(dim);
        // 生成器是跟着维度注册的单一实例，把当前轮次告诉它（地形哈希与原点都跟它走）
        RadiationChunkGenerator.setRound(data.round);

        if (!dim.players().isEmpty()) {
            if (!data.visited) {
                data.visited = true;
                data.setDirty(true);
            }
            if (data.mapDead) {
                rebuild(dim, data, server);
            }
            return;
        }

        // 图里没人：只有"有人玩过、还没作废"才需要处理这一次
        if (!data.visited || data.mapDead) {
            return;
        }
        clearMonsters(dim);
        RadCrow.clear(dim);
        data.mapDead = true;
        data.visited = false;
        data.round++;
        data.setDirty(true);
        // 轮次镜像到主世界存档：维度自己的 dat 万一没落盘，也不会每次回退到第 0 轮那张旧图
        RadRoundStore.publish(server, data.round);
        // 轮次先涨，再让辐射圈重开一轮 —— 新中心要落在新地盘上
        RadiationChunkGenerator.setRound(data.round);
        RadiationZone.stopForDeadMap(dim);
        announce(server, "§5☢ 辐射区已无人，这张图作废§7（下一轮换到一片全新的街区，不用重启）");
    }

    /** 有人重新进场：新一轮内容全部重置（地形本身是新坐标，这里是重置状态） */
    public static void rebuild(ServerLevel dim, RadZoneData data, MinecraftServer server) {
        data.mapDead = false;
        data.visited = true;
        data.setDirty(true);
        clearMonsters(dim);
        RadCrow.clear(dim);
        for (ItemEntity drop : dim.getEntitiesOfClass(ItemEntity.class, roundBox())) {
            drop.discard();
        }
        EvacPoints.rerollDim(JiuweiCommands.RAD_DIM.location().toString());
        RadiationZone.startFreshRound(dim);
        int crates = refillCrates(dim);
        announce(server, "§5☢ 辐射图已重新生成§7：怪物清空、撤离点换位置、物资箱补满（"
                + crates + " 个），本轮第 " + (data.round + 1) + " 轮");
    }

    /** 当前轮那张图的包围盒 */
    public static AABB roundBox() {
        int ox = RadiationChunkGenerator.originX();
        int oz = RadiationChunkGenerator.originZ();
        return new AABB(ox - HALF - 16.0D, -128.0D, oz - HALF - 16.0D,
                ox + HALF + 16.0D, 600.0D, oz + HALF + 16.0D);
    }

    private static void clearMonsters(ServerLevel dim) {
        for (Monster mob : dim.getEntitiesOfClass(Monster.class, roundBox())) {
            mob.discard();
        }
    }

    /** 已加载区块里的物资箱立刻补满，返回补到的数量 */
    private static int refillCrates(ServerLevel dim) {
        int done = 0;
        int ox = RadiationChunkGenerator.originX();
        int oz = RadiationChunkGenerator.originZ();
        int minCx = Math.floorDiv(ox - HALF, 16);
        int maxCx = Math.floorDiv(ox + HALF - 1, 16);
        int minCz = Math.floorDiv(oz - HALF, 16);
        int maxCz = Math.floorDiv(oz + HALF - 1, 16);
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                LevelChunk chunk = dim.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) {
                    continue;
                }
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    if (be instanceof SupplyCrateBlockEntity crate) {
                        crate.forceRefill(dim);
                        done++;
                    }
                }
            }
        }
        return done;
    }

    /**
     * 服务器启动时清理：把不属于当前轮的 region / entities / poi 文件删掉。
     *
     * <p>这时没人进过这个维度、RegionFile 没有句柄，删得掉。删不掉只记一条日志，不影响游玩。
     *
     * @return 删掉的文件数
     */
    public static int cleanupOnStartup(MinecraftServer server) {
        ServerLevel dim = server.getLevel(JiuweiCommands.RAD_DIM);
        if (dim == null) {
            return 0;
        }
        RadZoneData data = RadZoneData.get(dim);
        RadiationChunkGenerator.setRound(data.round);
        RadRoundStore.publish(server, data.round);
        int ox = RadiationChunkGenerator.originX();
        int oz = RadiationChunkGenerator.originZ();
        int files = 0;
        try {
            Path base = server.getWorldPath(LevelResource.ROOT)
                    .resolve("dimensions")
                    .resolve(dim.dimension().location().getNamespace())
                    .resolve(dim.dimension().location().getPath());
            for (String sub : new String[]{"region", "entities", "poi"}) {
                Path dir = base.resolve(sub);
                if (!Files.isDirectory(dir)) {
                    continue;
                }
                try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "r.*.*.mca")) {
                    for (Path p : ds) {
                        if (keepRegion(p.getFileName().toString(), ox, oz)) {
                            continue;
                        }
                        if (Files.deleteIfExists(p)) {
                            files++;
                        }
                    }
                }
            }
        } catch (Throwable t) {
            com.mojang.logging.LogUtils.getLogger()
                    .warn("[辐射图] 启动清理旧轮次地形失败（不影响游玩）", t);
        }
        return files;
    }

    /** r.<rx>.<rz>.mca 是否覆盖当前轮的平台（512 格一个 region） */
    private static boolean keepRegion(String name, int ox, int oz) {
        String[] parts = name.split("\\.");
        if (parts.length < 4) {
            return true;
        }
        int rx;
        int rz;
        try {
            rx = Integer.parseInt(parts[1]);
            rz = Integer.parseInt(parts[2]);
        } catch (NumberFormatException e) {
            return true;
        }
        int x0 = rx * 512;
        int x1 = x0 + 511;
        int z0 = rz * 512;
        int z1 = z0 + 511;
        boolean overlapX = x0 <= ox + HALF && x1 >= ox - HALF;
        boolean overlapZ = z0 <= oz + HALF && z1 >= oz - HALF;
        return overlapX && overlapZ;
    }

    private static void announce(MinecraftServer server, String text) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            player.displayClientMessage(Component.literal(text).withStyle(ChatFormatting.GRAY), false);
        }
    }
}
