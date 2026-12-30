package com.ziyete.jiuwei.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

/** 九尾铁砧的方块实体：只是给发光描边的渲染器一个挂载点，本身不存数据 */
public class JiuweiAnvilBlockEntity extends BlockEntity {

    public JiuweiAnvilBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    public JiuweiAnvilBlockEntity(BlockPos pos, BlockState state) {
        this(com.ziyete.jiuwei.JiuweiMod.JIUWEI_ANVIL_BE.get(), pos, state);
    }
}
