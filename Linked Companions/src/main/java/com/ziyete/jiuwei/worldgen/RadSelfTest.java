package com.ziyete.jiuwei.worldgen;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 辐射区进场自测（0.6.9）。
 *
 * <p>为什么要有它：开发机上没法给 Minecraft 窗口注入键盘（字母键打不进去，只有鼠标有效），
 * 所以"进图 → 空投 → 落地"这一串没法靠打字复现。这里给一个纯文件触发的开关：
 * 在存档目录放一个 <code>jiuwei-radtest.flag</code>，服务器起来后自动把玩家送进辐射区，
 * 每 20 tick 把 y / 伞 / 区块就绪情况打进日志，落地后再送回主世界并删掉 flag。
 *
 * <p>文件不存在就什么都不做，线上玩家完全感知不到。
 */
public final class RadSelfTest {

    private static boolean armed = false;
    private static boolean finished = false;
    private static int phase = 0;
    /** 落地后原地停留多少 tick 再收工（给人工截图/观察留窗口） */
    private static final int HOLD_TICKS = 6400;
    private static int hold = 0;
    /** 收尾时回到的主世界坐标（flag 内容写成 x y z，不写就回原 x/z 高空） */
    private static double[] returnPos = null;
    /** flag 里带 "tower" 这个词时，落地后挪到高楼楼层里看室内照明，而不是进村舍 */
    private static boolean towerMode = false;

    private RadSelfTest() {}

    private static Path flagPath(MinecraftServer server) {
        return server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT)
                .resolve("jiuwei-radtest.flag");
    }

    public static void tick(MinecraftServer server) {
        if (finished) {
            return;
        }
        if (!armed) {
            if (!Files.exists(flagPath(server))) {
                finished = true;
                return;
            }
            armed = true;
            try {
                String[] p = Files.readString(flagPath(server)).trim().split("[\\s,]+");
                if (p.length >= 3) {
                    returnPos = new double[]{Double.parseDouble(p[0]),
                            Double.parseDouble(p[1]), Double.parseDouble(p[2])};
                }
                for (String tok : p) {
                    if (tok.equalsIgnoreCase("tower")) {
                        towerMode = true;
                    }
                }
            } catch (Throwable ignored) {
            }
            log("自测开关已检测到，等玩家进游戏后自动送进辐射区");
        }
        if (server.getTickCount() % 10 != 0) {
            return;
        }
        ServerPlayer p = server.getPlayerList().getPlayers().stream().findFirst().orElse(null);
        if (p == null) {
            return;
        }
        ServerLevel rad = server.getLevel(com.ziyete.jiuwei.command.JiuweiCommands.RAD_DIM);
        if (rad == null) {
            log("辐射维度没注册，自测结束");
            finished = true;
            return;
        }
        if (phase == 0) {
            if (p.level() == rad) {
                phase = 1;
                log("玩家已经在辐射区，跳过进图");
            } else {
                log("开始自测进图");
                com.ziyete.jiuwei.command.JiuweiCommands.enterRad(p);
                phase = 1;
                return;
            }
        }
        int y = (int) Math.floor(p.getY());
        boolean drop = RadDrop.active(p);
        boolean chunk = rad.getChunkSource().getChunk(
                ((int) Math.floor(p.getX())) >> 4, ((int) Math.floor(p.getZ())) >> 4,
                net.minecraft.world.level.chunk.ChunkStatus.FULL, false) != null;
        // 只在下落阶段逐 tick 打状态；落地后的停留阶段不再刷屏
        if (phase <= 1) {
            log("自测 y={} drop={} 伞={} 落地={} 区块就绪={} 位置=({}, {})",
                    y, drop, com.ziyete.jiuwei.link.Parachute.isOpen(p), p.onGround(), chunk,
                    (int) p.getX(), (int) p.getZ());
        }
        if (!drop && y <= 66) {
            if (phase == 1) {
                // 落地后先原地停一会儿：给人工截图留窗口，顺便把玩家挪到最近的村舍门口看室内
                phase = 2;
                hold = HOLD_TICKS;
                // 自测专用：把辐射维度拨到白天、停雨，方便截图看清地形/室内（只影响辐射维度本身）
                try {
                    p.serverLevel().setDayTime(6000L);
                    p.serverLevel().setWeatherParameters(6000, 0, false, false);
                } catch (Throwable ignored) {
                }
                if (towerMode) {
                    moveToTower(p);
                } else {
                    moveToVillage(p);
                }
                log("落地，停留 {} tick 供观察", HOLD_TICKS);
                // 落地立刻扫一遍室内陈设与光源，不用等到停留结束才看结果
                logLights(p.serverLevel(), (int) p.getX(), (int) p.getY(), (int) p.getZ());
                logInterior(p.serverLevel(), (int) p.getX(), (int) p.getY(), (int) p.getZ());
                logCrates(p.serverLevel(), (int) p.getX(), (int) p.getZ());
                return;
            }
            if (hold > 0) {
                hold -= 10;
                if (hold % 100 == 0) {
                    log("停留中，还剩 {} tick，位置=({}, {}, {})",
                            hold, (int) p.getX(), (int) p.getY(), (int) p.getZ());
                }
                // 每 1500 tick（75 秒）打一次附近补给箱里的东西，用来验证定时刷新真的换了货
                if (hold % 1500 == 0) {
                    logCrates(p.serverLevel(), (int) p.getX(), (int) p.getZ());
                }
                return;
            }
            scanLots(p);
            double rx = returnPos != null ? returnPos[0] : p.getX();
            double ry = returnPos != null ? returnPos[1] : 120.0D;
            double rz = returnPos != null ? returnPos[2] : p.getZ();
            log("自测落地完成，送回主世界 ({}, {}, {})", (int) rx, (int) ry, (int) rz);
            p.teleportTo(server.overworld(), rx, ry, rz, p.getYRot(), p.getXRot());
            try {
                Files.deleteIfExists(flagPath(server));
            } catch (Throwable ignored) {
            }
            finished = true;
        }
    }

    /** 落地后如果附近有村舍地块，就把玩家挪到小屋门口内侧，方便看室内家具/箱子/展示框 */
    private static void moveToVillage(ServerPlayer p) {        int villageLots = 0;
        String fail = null;
        try {
            int ox = RadiationChunkGenerator.originX();
            int oz = RadiationChunkGenerator.originZ();
            int cx0 = Math.floorDiv((int) Math.floor(p.getX()) - ox, 32);
            int cz0 = Math.floorDiv((int) Math.floor(p.getZ()) - oz, 32);
            ServerLevel rad = p.serverLevel();
            for (int r = 0; r <= 4; r++) {
                for (int dz = -r; dz <= r; dz++) {
                    for (int dx = -r; dx <= r; dx++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
                            continue;
                        }
                        int cx = cx0 + dx;
                        int cz = cz0 + dz;
                        if (RadiationChunkGenerator.lotType(cx, cz) != RadiationChunkGenerator.LOT_VILLAGE) {
                            continue;
                        }
                        villageLots++;
                        // 小屋占 lx2/lz2 16..24，门口在 (20,16)，门内侧就是 (20,17)
                        int bx = ox + cx * 32;
                        int bz = oz + cz * 32;
                        int[][] spots = {{20, 17}, {20, 18}, {21, 18}, {19, 18}};
                        for (int[] s : spots) {
                            int tx = bx + s[0];
                            int tz = bz + s[1];
                            try {
                                // 强制同步加载目标区块（自测专用，平时不走这条路）
                                rad.getChunk(tx >> 4, tz >> 4);
                                int ty = 65;
                                net.minecraft.core.BlockPos bp = new net.minecraft.core.BlockPos(tx, ty, tz);
                                if (!rad.getBlockState(bp).isAir() || !rad.getBlockState(bp.below()).isSolid()) {
                                    fail = "位置被占 " + tx + "," + ty + "," + tz
                                            + " 上=" + rad.getBlockState(bp)
                                            + " 下=" + rad.getBlockState(bp.below());
                                    continue;
                                }
                                log("挪到村舍 ({}, {}, {}) 观察室内", tx, ty, tz);
                                p.teleportTo(rad, tx + 0.5D, ty, tz + 0.5D, 0.0F, 0.0F);
                                logInterior(rad, tx, 65, tz);
                                return;
                            } catch (Throwable t) {
                                fail = "异常 " + t;
                            }
                        }
                    }
                }
            }
            log("村舍搜索：候选={} 未跳转 原因={}", villageLots, fail);
        } catch (Throwable t) {
            log("村舍搜索整体异常 {}", t.toString());
        }
    }

    /** flag 里写了 tower 时：挪进最近的高楼里，站到楼层中间看吊灯有没有铺满 */
    private static void moveToTower(ServerPlayer p) {
        int towers = 0;
        String fail = null;
        try {
            int ox = RadiationChunkGenerator.originX();
            int oz = RadiationChunkGenerator.originZ();
            int cx0 = Math.floorDiv((int) Math.floor(p.getX()) - ox, 32);
            int cz0 = Math.floorDiv((int) Math.floor(p.getZ()) - oz, 32);
            ServerLevel rad = p.serverLevel();
            for (int r = 0; r <= 4; r++) {
                for (int dz = -r; dz <= r; dz++) {
                    for (int dx = -r; dx <= r; dx++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
                            continue;
                        }
                        int cx = cx0 + dx;
                        int cz = cz0 + dz;
                        if (RadiationChunkGenerator.lotType(cx, cz) != RadiationChunkGenerator.LOT_TOWER) {
                            continue;
                        }
                        towers++;
                        int bx = ox + cx * 32;
                        int bz = oz + cz * 32;
                        int[][] spots = {{15, 15}, {16, 16}, {24, 24}, {20, 20}, {26, 14}};
                        for (int floor = 0; floor < 3; floor++) {
                            int ty = 65 + floor * 4;
                            for (int[] s : spots) {
                                int tx = bx + s[0];
                                int tz = bz + s[1];
                                try {
                                    rad.getChunk(tx >> 4, tz >> 4);
                                    net.minecraft.core.BlockPos bp = new net.minecraft.core.BlockPos(tx, ty, tz);
                                    if (!rad.getBlockState(bp).isAir()
                                            || !rad.getBlockState(bp.above()).isAir()
                                            || !rad.getBlockState(bp.below()).isSolid()) {
                                        continue;
                                    }
                                    log("挪到高楼 ({}, {}, {}) 观察楼层照明", tx, ty, tz);
                                    p.teleportTo(rad, tx + 0.5D, ty, tz + 0.5D, 0.0F, 0.0F);
                                    logLights(rad, tx, ty, tz);
                                    logInterior(rad, tx, ty, tz);
                                    return;
                                } catch (Throwable t) {
                                    fail = "异常 " + t;
                                }
                            }
                        }
                    }
                }
            }
            log("高楼搜索：候选={} 未跳转 原因={}", towers, fail);
        } catch (Throwable t) {
            log("高楼搜索整体异常 {}", t.toString());
        }
    }

    /** 数一遍玩家周围（25×7×25）会发光的方块，确认室内照明真的铺开了 */
    private static void logLights(ServerLevel rad, int px, int py, int pz) {
        try {
            StringBuilder sb = new StringBuilder();
            int n = 0;
            for (int dy = 0; dy <= 6; dy++) {
                for (int dx = -12; dx <= 12; dx++) {
                    for (int dz = -12; dz <= 12; dz++) {
                        net.minecraft.core.BlockPos b = new net.minecraft.core.BlockPos(px + dx, py + dy, pz + dz);
                        var st = rad.getBlockState(b);
                        int em = st.getLightEmission();
                        if (em <= 0) {
                            continue;
                        }
                        n++;
                        if (n <= 20) {
                            sb.append(dx).append(',').append(dy).append(',').append(dz).append('=')
                                    .append(net.minecraft.core.registries.BuiltInRegistries.BLOCK
                                            .getKey(st.getBlock()).getPath()).append('(').append(em).append(") ");
                        }
                    }
                }
            }
            log("室内光源 共{}个 {}", n, sb);
        } catch (Throwable t) {
            log("光源统计异常 {}", t.toString());
        }
    }

    /** 站在小屋门口读一遍室内陈设：把玩家周围 13×5×13 里"不是墙/地板/玻璃"的方块全列出来 */
    private static void logInterior(ServerLevel rad, int px, int py, int pz) {
        try {
            StringBuilder sb = new StringBuilder();
            for (int dy = 0; dy <= 3; dy++) {
                for (int dx = -8; dx <= 8; dx++) {
                    for (int dz = -8; dz <= 8; dz++) {
                        net.minecraft.core.BlockPos b = new net.minecraft.core.BlockPos(px + dx, py + dy, pz + dz);
                        var st = rad.getBlockState(b);
                        if (st.isAir()) {
                            continue;
                        }
                        var id = net.minecraft.core.registries.BuiltInRegistries.BLOCK
                                .getKey(st.getBlock());
                        String path = id.getPath();
                        if (path.equals("oak_planks") || path.equals("spruce_planks")
                                || path.equals("glass") || path.equals("cobblestone")
                                || path.equals("oak_door") || path.equals("grass_block")
                                || path.startsWith("wheat") || path.equals("dirt")
                                || path.equals("farmland") || path.equals("water")) {
                            continue;
                        }
                        sb.append(dx).append(',').append(dy).append(',').append(dz)
                                .append("=").append(path).append(' ');
                    }
                }
            }
            log("室内方块（相对位置=方块）{}", sb.length() > 900 ? sb.substring(0, 900) + "…" : sb);
        } catch (Throwable t) {
            log("室内取样异常 {}", t.toString());
        }
    }

    /** 每隔一会儿打一次附近补给箱里的东西，验证"到点整批换货" */
    private static void logCrates(ServerLevel rad, int px, int pz) {
        try {
            StringBuilder sb = new StringBuilder();
            for (int dx = -10; dx <= 10; dx++) {
                for (int dz = -10; dz <= 10; dz++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        net.minecraft.core.BlockPos b = new net.minecraft.core.BlockPos(px + dx, 65 + dy, pz + dz);
                        if (!(rad.getBlockEntity(b) instanceof com.ziyete.jiuwei.block.SupplyCrateBlockEntity crate)) {
                            continue;
                        }
                        sb.append('@').append(b.getX()).append(',').append(b.getZ()).append('[');
                        int shown = 0;
                        for (int i = 0; i < crate.getContainerSize() && shown < 6; i++) {
                            var stack = crate.getItem(i);
                            if (stack.isEmpty()) {
                                continue;
                              }
                            sb.append(net.minecraft.core.registries.BuiltInRegistries.ITEM
                                    .getKey(stack.getItem()).getPath()).append('x').append(stack.getCount()).append(' ');
                            shown++;
                        }
                        sb.append("] ");
                    }
                }
            }
            log("补给箱快照 {}", sb);
        } catch (Throwable t) {
            log("补给箱快照异常 {}", t.toString());
        }
    }

    /** 落地后扫一遍周边 5×5 街区的地块类型，日志里能看到 高楼/村舍/野地 是不是真的混着出 */
    private static void scanLots(ServerPlayer p) {
        int ox = RadiationChunkGenerator.originX();
        int oz = RadiationChunkGenerator.originZ();
        int cx0 = Math.floorDiv((int) Math.floor(p.getX()) - ox, 32);
        int cz0 = Math.floorDiv((int) Math.floor(p.getZ()) - oz, 32);
        StringBuilder sb = new StringBuilder();
        for (int dz = -2; dz <= 2; dz++) {
            for (int dx = -2; dx <= 2; dx++) {
                int t = RadiationChunkGenerator.lotType(cx0 + dx, cz0 + dz);
                sb.append(t == RadiationChunkGenerator.LOT_TOWER ? 'T'
                        : t == RadiationChunkGenerator.LOT_VILLAGE ? 'V' : 'W');
            }
            sb.append('/');
        }
        log("周边地块(T=高楼 V=村舍 W=野地) {}", sb);
        // 顺带数一下 64 格内挂了多少个展示框（验证 RadFrames 真的跑起来了）
        try {
            int frames = p.serverLevel().getEntitiesOfClass(
                    net.minecraft.world.entity.decoration.ItemFrame.class,
                    new net.minecraft.world.phys.AABB(p.blockPosition()).inflate(64.0D)).size();
            log("64 格内展示框数量={}", frames);
        } catch (Throwable ignored) {
        }
    }

    private static void log(String fmt, Object... args) {
        com.mojang.logging.LogUtils.getLogger().info("[辐射自测] " + fmt, args);
    }
}
