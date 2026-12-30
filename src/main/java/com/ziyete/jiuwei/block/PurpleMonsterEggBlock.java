package com.ziyete.jiuwei.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * 紫色怪物蛋（装饰）。
 *
 * - 玩家拿出来放到地上，就是一尊不会挡路的紫色蛋摆件（无碰撞，可以走过去）
 * - 放下的那一刻，紫夜会从蛋旁边出现，跟你讲一段旧事，讲完带着紫色粒子消失
 * - 蛋本身微亮（亮度 7），夜里能看出紫色轮廓
 */
public class PurpleMonsterEggBlock extends Block {

    /** 外观是瘦高的蛋：宽 8、高 12，居中对齐 */
    private static final VoxelShape SHAPE = Block.box(3.0D, 0.0D, 3.0D, 13.0D, 14.0D, 13.0D);

    public PurpleMonsterEggBlock() {
        this(BlockBehaviour.Properties.of()
                .mapColor(MapColor.COLOR_PURPLE)
                .strength(0.4F)
                .sound(SoundType.GLASS)
                .noOcclusion()
                .lightLevel(state -> 7));
    }

    public PurpleMonsterEggBlock(BlockBehaviour.Properties properties) {
        super(properties);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    /** 不挡路：这是摆件，玩家和九尾都能直接穿过去 */
    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos,
                                        CollisionContext context) {
        return Shapes.empty();
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level.isClientSide() || placer == null) {
            return;
        }
        if (level instanceof net.minecraft.server.level.ServerLevel serverLevel) {
            com.ziyete.jiuwei.dialogue.PurpleEggTalk.start(serverLevel, pos, placer);
        }
    }
}
