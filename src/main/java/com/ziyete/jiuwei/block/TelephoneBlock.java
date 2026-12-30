package com.ziyete.jiuwei.block;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.network.JiuweiNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * 九尾电话亭（1 格宽 2 格高）：
 * 有机玻璃窗 + 里面一台老式转盘电话，顶上一个小灯。
 *
 * 右键 = 拿起听筒：灯亮、响一声，听筒那头是紫夜。
 * 后面接到任务线里，它就是"接任务的地方"（不用再回某个 NPC 面前）。
 *
 * 碰撞只算底下那一格（0..16），上部两格不挡人，走廊里也能放。
 */
public class TelephoneBlock extends Block {

    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    /** 灯：没接过是灭的，接通过一次以后亮着 */
    public static final BooleanProperty LIT = BlockStateProperties.LIT;

    private static final VoxelShape SHAPE = Block.box(0.0D, 0.0D, 0.0D, 16.0D, 16.0D, 16.0D);

    public TelephoneBlock() {
        super(Properties.of()
                .mapColor(MapColor.COLOR_BROWN)
                .strength(1.4F)
                .sound(SoundType.WOOD)
                .noOcclusion()
                .lightLevel(state -> state.getValue(LIT) ? 12 : 0));
        registerDefaultState(this.stateDefinition.any()
                .setValue(FACING, Direction.NORTH)
                .setValue(LIT, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, LIT);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState()
                .setValue(FACING, ctx.getHorizontalDirection().getOpposite())
                .setValue(LIT, false);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return SHAPE;
    }

    @Override
    public BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    public BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    /** 右键：拿起听筒。真正的任务逻辑后面挂在这里 */
    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, net.minecraft.world.entity.player.Player player,
                                 InteractionHand hand, BlockHitResult hit) {
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (!(player instanceof ServerPlayer sp)) {
            return InteractionResult.PASS;
        }
        boolean wasUsed = state.getValue(LIT);
        if (!wasUsed) {
            level.setBlock(pos, state.setValue(LIT, true), 3);
        }
        // 铃声：接通时是两声短促的"叮——"，已经点亮过就是一句话提示
        level.playSound(null, pos, SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.BLOCKS,
                wasUsed ? 0.5F : 0.9F, wasUsed ? 0.7F : 1.6F);
        if (wasUsed) {
            sp.displayClientMessage(Component.literal("电话里只有忙音——事情还没到这一步。"), true);
            return InteractionResult.CONSUME;
        }
        JiuweiNetwork.sendDialogueTimed(sp, "紫夜",
                "……喂？听得见吗。先别挂，我说完你再走。", 0, 4200L);
        sp.displayClientMessage(Component.literal("电话接通了 · 那头是紫夜"), true);
        return InteractionResult.CONSUME;
    }

    /** 挖掉的时候把灯一起带走，别留个亮着的空位 */
    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
        if (!state.is(newState.getBlock()) && !level.isClientSide) {
            level.playSound(null, pos, SoundEvents.WOOD_BREAK, SoundSource.BLOCKS, 0.8F, 0.9F);
        }
        super.onRemove(state, level, pos, newState, moving);
    }

    /** 给生成用：直接拿这个方块（避免外部再引 JiuweiMod 的泛型） */
    public static Block block() {
        return JiuweiMod.TELEPHONE.get();
    }
}
