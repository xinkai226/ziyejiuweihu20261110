package com.ziyete.jiuwei.link;

import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;

/**
 * 九尾照明：在它所在的格子里放一个亮度 15 的"光方块"（原版 light 方块，无碰撞不可见），
 * 跟着它移动、离开时收掉——效果就像九尾举着火把照亮周围，而不是穿墙轮廓。
 */
public final class FoxLight {

    private static final String TAG_POS = "jiuwei:light_pos";
    /** 15 = 火把/萤石的亮度 */
    public static final int LIGHT_LEVEL = 15;
    /** 每 5 tick 跟一次，够用且不至于刷太多方块更新 */
    private static final int INTERVAL = 5;

    private FoxLight() {}

    public static void tick(JiuweiFoxEntity fox) {
        if (fox.level().isClientSide || !(fox.level() instanceof ServerLevel level)) {
            return;
        }
        if (fox.tickCount % INTERVAL != 0) {
            return;
        }
        BlockPos pos = fox.blockPosition();
        // 脚踩在实体方块里（贴地、卡进地形）就往上找一格，别把草方块换成光
        if (!level.getBlockState(pos).isAir() && level.getBlockState(pos.above()).isAir()) {
            pos = pos.above();
        }
        long old = fox.getPersistentData().getLong(TAG_POS);
        if (old == pos.asLong() && level.getBlockState(pos).is(Blocks.LIGHT)) {
            return;
        }
        // 先收掉上一个位置的光
        if (old != 0L) {
            BlockPos oldPos = BlockPos.of(old);
            if (!oldPos.equals(pos) && level.getBlockState(oldPos).is(Blocks.LIGHT)) {
                level.setBlockAndUpdate(oldPos, Blocks.AIR.defaultBlockState());
            }
        }
        // 只在空气格放，别把真实方块替换掉
        if (level.getBlockState(pos).isAir()) {
            level.setBlockAndUpdate(pos,
                    Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, LIGHT_LEVEL));
            fox.getPersistentData().putLong(TAG_POS, pos.asLong());
        }
    }

    /** 九尾死亡/消失时把光收掉 */
    public static void clear(JiuweiFoxEntity fox) {
        if (!(fox.level() instanceof ServerLevel level)) {
            return;
        }
        long old = fox.getPersistentData().getLong(TAG_POS);
        if (old == 0L) {
            return;
        }
        BlockPos oldPos = BlockPos.of(old);
        if (level.getBlockState(oldPos).is(Blocks.LIGHT)) {
            level.setBlockAndUpdate(oldPos, Blocks.AIR.defaultBlockState());
        }
        fox.getPersistentData().putLong(TAG_POS, 0L);
    }
}
