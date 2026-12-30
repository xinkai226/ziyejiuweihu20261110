package com.ziyete.jiuwei.block;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.entity.item.PrimedTnt;

/**
 * C4：从原版 TNT 改出来的"特种炸药"。
 *
 * 和 TNT 的区别：
 * - 打火石 / 红石 / 爆炸冲击波都点不着它，只能由玩家贴着长按 F 两秒点燃（见 JiuweiKeyHandler + C4IgnitePacket）；
 * - 引信 5 秒（100 tick），比 TNT 的 4 秒长一点，点完来得及跑开；
 * - 没有掉落、没有战利品表，挖不出材料。
 *
 * 破坏目标任务会把三块 C4 摆在 A/B/C 三个点位上，一块炸了算一个点。
 */
public class C4Block extends Block {

    /** 引信长度（tick）：100 = 5 秒 */
    public static final int FUSE_TICKS = 100;

    public C4Block() {
        super(BlockBehaviour.Properties.copy(Blocks.TNT)
                .strength(1.8F, 6.0F)
                .noLootTable());
    }

    /** 这个方块状态是不是 C4 */
    public static boolean isC4(BlockState state) {
        return state != null && state.getBlock() instanceof C4Block;
    }

    /**
     * 点燃一块 C4：方块变成引信跳动的 TNT 实体，5 秒后自己炸。
     * 只在服务端调用；方块不存在就返回 false。
     */
    public static boolean ignite(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null) {
            return false;
        }
        BlockState state = level.getBlockState(pos);
        if (!isC4(state)) {
            return false;
        }
        level.removeBlock(pos, false);
        PrimedTnt tnt = new PrimedTnt(level, pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, null);
        tnt.setFuse(FUSE_TICKS);
        level.addFreshEntity(tnt);
        level.playSound(null, pos, SoundEvents.TNT_PRIMED, SoundSource.BLOCKS, 1.0F, 1.1F);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.SMOKE,
                pos.getX() + 0.5D, pos.getY() + 1.0D, pos.getZ() + 0.5D, 18,
                0.35D, 0.5D, 0.35D, 0.02D);
        return true;
    }
}
