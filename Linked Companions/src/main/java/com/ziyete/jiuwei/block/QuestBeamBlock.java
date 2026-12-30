package com.ziyete.jiuwei.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.PushReaction;

/**
 * 任务光柱的"标记方块"：本身完全隐形（RenderShape.INVISIBLE），
 * 玩家看到的绿色光柱是方块实体渲染器（QuestBeamRenderer）画出来的，
 * 不是信标方块，也挖不到东西。
 *
 * 硬度 -1 + 爆炸抗性拉满：生存挖不动、创造也挖不动、炸不掉；
 * 任务结束时由 QuestBeacon 换回原来的方块。
 */
public class QuestBeamBlock extends BaseEntityBlock {

    public QuestBeamBlock() {
        super(BlockBehaviour.Properties.of()
                .strength(-1.0F, 3600000.0F)
                .noCollission()
                .noOcclusion()
                .lightLevel(state -> 15)
                .pushReaction(PushReaction.BLOCK)
                .noLootTable());
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    /** 射线/准星必须穿过去：不然准星会停在光柱那一格，点不到下面的 C4 */
    @Override
    public net.minecraft.world.phys.shapes.VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos,
            net.minecraft.world.phys.shapes.CollisionContext context) {
        return net.minecraft.world.phys.shapes.Shapes.empty();
    }

    @Override
    public net.minecraft.world.phys.shapes.VoxelShape getCollisionShape(BlockState state, BlockGetter level,
            BlockPos pos, net.minecraft.world.phys.shapes.CollisionContext context) {
        return net.minecraft.world.phys.shapes.Shapes.empty();
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new QuestBeamBlockEntity(pos, state);
    }

    @Override
    public boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) {
        return true;
    }
}
