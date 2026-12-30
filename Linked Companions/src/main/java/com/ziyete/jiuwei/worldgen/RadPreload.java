package com.ziyete.jiuwei.worldgen;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.ChunkStatus;

import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;

/**
 * 辐射区进场预载（不阻塞主线程版）。
 *
 * <p>上一版是"每 tick 同步 getChunk 生成 1 个"，实测把服务器 tick 直接顶爆：
 * 这个维度的区块生成极贵（576 高度 + 楼体 + 竖井矿洞），单块首次生成要秒级，
 * 16 块串行就是十几到几十秒的 tick 停顿 —— 玩家表现为"卡在上空不动"。
 *
 * <p>现在改成原生的非阻塞请求：
 * <ul>
 *   <li>传送前只同步生成落点<b>1 个</b>区块（保证脚下一定有地面）；</li>
 *   <li>其余 5×5 外圈用 {@code getChunk(..., require=false)} 只"发起"生成请求，
 *       真正的生成由原版 worker 线程池并行做，主线程立刻返回；</li>
 *   <li>每 5 tick 最多补发 4 个请求，全程不等待、不卡顿。</li>
 * </ul>
 */
public final class RadPreload {

    /** 等待发起生成的区块（[chunkX, chunkZ]） */
    private static final ArrayDeque<long[]> QUEUE = new ArrayDeque<>();
    private static final Set<Long> QUEUED = new HashSet<>();
    private static WeakReference<ServerLevel> OWNER = new WeakReference<>(null);
    /** 已发起过请求的数量（日志用） */
    private static int issued;

    private RadPreload() {}

    /** 预载以 (centerX, centerZ) 区块为中心的 5×5 街区 */
    public static void preload(ServerLevel level, int centerX, int centerZ) {
        clear();
        OWNER = new WeakReference<>(level);
        issued = 0;
        // 0.6.9：同步把 3×3 就绪再传送。上一版只同步 1 块，结果玩家一落地，
        // 客户端脚下只有 1 块、周围全黑，只能干等 —— 表现就是"卡在上空/脚下虚空"。
        int ok = 0;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                try {
                    level.getChunk(centerX + dx, centerZ + dz);
                    ok++;
                } catch (Throwable t) {
                    log("落点区块 ({},{}) 生成失败：{}", centerX + dx, centerZ + dz, t.toString());
                }
            }
        }
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                int cx = centerX + dx;
                int cz = centerZ + dz;
                if (QUEUED.add(chunkKey(cx, cz))) {
                    QUEUE.add(new long[]{cx, cz});
                }
            }
        }
        log("落点区块 ({},{}) · 同步就绪 {} 块 · 外圈 {} 块转入后台并行生成",
                centerX, centerZ, ok, QUEUE.size());
    }

    /** 每 5 tick 补发最多 4 个"非阻塞"生成请求：只发起，不等待 */
    public static void tick(MinecraftServer server) {
        ServerLevel level = OWNER.get();
        if (level == null || QUEUE.isEmpty()) {
            return;
        }
        if (server.getTickCount() % 5 != 0) {
            return;
        }
        int budget = 4;
        while (budget-- > 0 && !QUEUE.isEmpty()) {
            long[] c = QUEUE.poll();
            int cx = (int) c[0];
            int cz = (int) c[1];
            QUEUED.remove(chunkKey(cx, cz));
            try {
                // requireChunk=false：没生成就调度到 worker 线程，这里立刻返回 null
                level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false);
                issued++;
            } catch (Throwable t) {
                log("预载请求 ({},{}) 失败：{}", cx, cz, t.toString());
            }
        }
        if (QUEUE.isEmpty()) {
            log("已把外圈 {} 块全部交给后台生成（不再占用主线程）", issued);
        }
    }

    public static boolean busy() {
        return !QUEUE.isEmpty();
    }

    public static void clear() {
        QUEUE.clear();
        QUEUED.clear();
        issued = 0;
    }

    private static long chunkKey(int cx, int cz) {
        return ((long) cx << 32) | (cz & 0xFFFFFFFFL);
    }

    private static void log(String fmt, Object... args) {
        com.mojang.logging.LogUtils.getLogger().info("[辐射预载] " + fmt, args);
    }
}
