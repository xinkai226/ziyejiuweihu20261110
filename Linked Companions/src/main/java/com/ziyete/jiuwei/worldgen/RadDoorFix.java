package com.ziyete.jiuwei.worldgen;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.command.JiuweiCommands;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 补门守卫：区块加载后核对"这一栋楼的门"在不在，不在就补上。
 *
 * <p>为什么需要：楼体是纯脚本生成的，门这种"双格 + 需要合理位置"的方块在区块生成阶段
 * 偶尔会被后续步骤覆盖（楼板、窗、以及区块重生成时的残留数据），表现出来就是
 * 墙上开了个洞、洞里没有门扇。与其猜是哪一步覆盖的，不如在区块加载时按同一套算法
 * （{@link RadiationChunkGenerator#doorInfo}）核对一遍 —— 门一定在，而且能顺手记日志。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class RadDoorFix {

    private static final int CELL = 32;

    private RadDoorFix() {}

    @SubscribeEvent
    public static void onChunkLoad(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        if (!level.dimension().equals(JiuweiCommands.RAD_DIM)) {
            return;
        }
        ChunkAccess chunk = event.getChunk();
        if (chunk == null) {
            return;
        }
        int fixed = repair(level, chunk);
        if (fixed > 0) {
            com.mojang.logging.LogUtils.getLogger().info(
                    "[辐射区] 补门 {} 处 · 区块 {},{)", fixed, chunk.getPos().x, chunk.getPos().z);
        }
        // 顺手把这一块里该挂的武器展示框排进队列（真正的 spawn 留到下一个 tick）
        RadFrames.onChunkLoad(level, chunk.getPos().x, chunk.getPos().z);
    }

    /** 核对该区块里所有楼的门，缺就补。返回补了几扇 */
    public static int repair(ServerLevel level, ChunkAccess chunk) {
        int ox = RadiationChunkGenerator.originX();
        int oz = RadiationChunkGenerator.originZ();
        int minX = chunk.getPos().getMinBlockX();
        int minZ = chunk.getPos().getMinBlockZ();
        int cMinX = Math.floorDiv(minX - ox, CELL);
        int cMaxX = Math.floorDiv(minX + 15 - ox, CELL);
        int cMinZ = Math.floorDiv(minZ - oz, CELL);
        int cMaxZ = Math.floorDiv(minZ + 15 - oz, CELL);
        int fixed = 0;
        for (int cellX = cMinX; cellX <= cMaxX; cellX++) {
            for (int cellZ = cMinZ; cellZ <= cMaxZ; cellZ++) {
                int[] door = RadiationChunkGenerator.doorInfo(cellX, cellZ);
                if (door == null) {
                    continue;
                }
                int x = ox + cellX * CELL + door[0];
                int z = oz + cellZ * CELL + door[1];
                if (x < minX || x > minX + 15 || z < minZ || z > minZ + 15) {
                    continue;
                }
                BlockPos lower = new BlockPos(x, RadiationChunkGenerator.GROUND_Y + 1, z);
                BlockState state = chunk.getBlockState(lower);
                if (state.getBlock() instanceof DoorBlock) {
                    continue;
                }
                // 0.6.9 关键修复：以前这里调 level.setBlock，而 Level.setBlock 内部会 getBlockState
                // -> getChunk，等于在「区块正在加载」的回调里再同步加载一次区块，
                // 服务端线程 park 等自己（jstack 实测就卡在这一行，一卡几十秒）。
                // 区块事件里只能碰手上这块 chunk，绝不回头访问 level。
                chunk.setBlockState(lower, RadiationChunkGenerator
                        .doorBlockState(door[2], DoubleBlockHalf.LOWER), false);
                chunk.setBlockState(lower.above(), RadiationChunkGenerator
                        .doorBlockState(door[2], DoubleBlockHalf.UPPER), false);
                fixed++;
            }
        }
        return fixed;
    }
}
