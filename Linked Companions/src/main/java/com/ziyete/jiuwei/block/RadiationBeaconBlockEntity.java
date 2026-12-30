package com.ziyete.jiuwei.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 辐射信标（入场口）的方块实体。
 *
 * 这个方块实体本身什么都存不了：造型直接复用原版信标的模型（只在贴图上换紫色），
 * 光柱由客户端渲染器画，所以这里只需要存在，让客户端渲染器能挂上去。
 */
public class RadiationBeaconBlockEntity extends BlockEntity {

    public RadiationBeaconBlockEntity(BlockPos pos, BlockState state) {
        super(com.ziyete.jiuwei.JiuweiMod.RADIATION_BEACON_BE.get(), pos, state);
    }
}
