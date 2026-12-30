package com.ziyete.jiuwei.block;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.dialogue.RedDressQuest;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * 红色破损衣服：摊在地面上的一件旧红衣，一像素厚，压不扁、踩得住。
 *
 * 右键 = 把紫夜请出来（她会把"红衣学姐"那件事一段段讲完，然后给你一条任务线）。
 * 任务没做完之前这件衣服挖不掉（RedDressQuest 会在 BreakEvent 里拦）。
 */
public class RedTornClothesBlock extends Block {

    /** 平铺在地表的那一层：16x1x16 */
    private static final VoxelShape SHAPE = Block.box(0.0D, 0.0D, 0.0D, 16.0D, 1.0D, 16.0D);

    public RedTornClothesBlock() {
        super(Properties.of()
                .mapColor(MapColor.COLOR_RED)
                .strength(0.2F)
                .sound(SoundType.WOOL)
                .noOcclusion()
                .noCollission());
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return Shapes.empty();
    }

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player,
                                 InteractionHand hand, BlockHitResult hit) {
        // 手里没空着、或者已经在用别的物品：交回原版逻辑，别抢右键
        if (!player.getItemInHand(hand).isEmpty()) {
            return InteractionResult.PASS;
        }
        if (level instanceof ServerLevel serverLevel && player instanceof ServerPlayer serverPlayer) {
            RedDressQuest.start(serverLevel, pos, serverPlayer);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /** 只有任务点上的那件衣服在被任务锁住时才拦，普通衣服照常能挖走 */
    public static boolean isQuestLocked(Level level, BlockPos pos) {
        return level.getBlockState(pos).is(JiuweiMod.RED_TORN_CLOTHES.get())
                && RedDressQuest.isLocked(level, pos);
    }
}
