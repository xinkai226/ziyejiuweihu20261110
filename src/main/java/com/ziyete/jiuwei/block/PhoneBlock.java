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
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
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
 * 简单的话机（1 格）：贴墙挂，或者放地上当座机。
 *
 * 村口、屋墙、柜台边上都能放。右键拿起听筒，那头是紫夜；
 * 后面它就是"接任务的地方"，不用再跑回某个 NPC 面前。
 *
 * attached=wall 时贴着被点击的那面墙，正面朝外；
 * attached=floor 时立在地上，正面朝放它的人。
 */
public class PhoneBlock extends Block {

    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    /** 挂墙上（true）还是放地上（false） */
    public static final BooleanProperty WALL = BooleanProperty.create("wall");

    private static final VoxelShape SHAPE_WALL = Block.box(2.0D, 5.0D, 0.0D, 14.0D, 24.0D, 7.0D);
    private static final VoxelShape SHAPE_FLOOR = Block.box(2.0D, 0.0D, 3.0D, 14.0D, 11.0D, 14.6D);

    public PhoneBlock() {
        super(Properties.of()
                .mapColor(MapColor.COLOR_BROWN)
                .strength(0.9F)
                .sound(SoundType.WOOD)
                .noOcclusion());
        registerDefaultState(this.stateDefinition.any()
                .setValue(FACING, Direction.NORTH)
                .setValue(WALL, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, WALL);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        Direction clicked = ctx.getClickedFace();
        if (clicked.getAxis().isHorizontal()) {
            // 点的是墙：贴在那面墙上，正面朝外
            return defaultBlockState()
                    .setValue(FACING, clicked)
                    .setValue(WALL, true);
        }
        Direction look = ctx.getHorizontalDirection().getOpposite();
        return defaultBlockState()
                .setValue(FACING, look)
                .setValue(WALL, false);
    }

    /** 挂墙的没有底下也没有背后，别让它悬着 */
    @Override
    public boolean canSurvive(BlockState state, net.minecraft.world.level.LevelReader level, BlockPos pos) {
        if (state.getValue(WALL)) {
            Direction back = state.getValue(FACING).getOpposite();
            BlockPos behind = pos.relative(back);
            return level.getBlockState(behind).isFaceSturdy(level, behind, state.getValue(FACING));
        }
        BlockPos below = pos.below();
        return level.getBlockState(below).isFaceSturdy(level, below, Direction.UP);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return state.getValue(WALL) ? SHAPE_WALL : SHAPE_FLOOR;
    }

    @Override
    public BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    public BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    /** 右键：铃声响起 → 紫夜交代 → 话机消失，任务开始 */
    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player,
                                 InteractionHand hand, BlockHitResult hit) {
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (!(player instanceof ServerPlayer sp) || !(level instanceof net.minecraft.server.level.ServerLevel sl)) {
            return InteractionResult.PASS;
        }
        // 老式电话铃先响
        level.playSound(null, pos, com.ziyete.jiuwei.JiuweiSounds.PHONE_RING.get(),
                SoundSource.BLOCKS, 1.2F, 1.0F);

        // 接电话：紫夜派单（占领据点 / 猎杀高价值目标 / 运输补给 / 破坏目标），红衣学姐那单不走电话
        // 抽签走 PhoneDispatch：权重 30/25/25/20 + 连续不重复 + 四类保底
        int pick = com.ziyete.jiuwei.dialogue.PhoneDispatch.next(sp);
        boolean accepted = pick == com.ziyete.jiuwei.dialogue.PhoneDispatch.CAPTURE
                ? com.ziyete.jiuwei.dialogue.CaptureQuest.start(sl, pos, sp)
                : (pick == com.ziyete.jiuwei.dialogue.PhoneDispatch.HUNT
                ? com.ziyete.jiuwei.dialogue.HuntQuest.start(sl, pos, sp)
                : (pick == com.ziyete.jiuwei.dialogue.PhoneDispatch.DELIVER
                ? com.ziyete.jiuwei.dialogue.DeliverQuest.start(sl, pos, sp)
                : com.ziyete.jiuwei.dialogue.SabotageQuest.start(sl, pos, sp)));
        if (!accepted) {
            // 手上有单（或取点失败）：话机留着，不消耗这次抽签
            return InteractionResult.CONSUME;
        }
        com.ziyete.jiuwei.dialogue.PhoneDispatch.commit(sp, pick);
        com.ziyete.jiuwei.block.PhoneSpawner.forget(sl, pos);
        com.mojang.logging.LogUtils.getLogger().info("[phone] 派单 抽中={} 玩家={}",
                com.ziyete.jiuwei.dialogue.PhoneDispatch.name(pick), sp.getScoreboardName());

        // 接了任务，这台话机就退场了
        sl.sendParticles(net.minecraft.core.particles.ParticleTypes.PORTAL,
                pos.getX() + 0.5D, pos.getY() + 1.0D, pos.getZ() + 0.5D, 28, 0.4D, 0.6D, 0.4D, 0.25D);
        level.playSound(null, pos, SoundEvents.ENDERMAN_TELEPORT, SoundSource.BLOCKS, 0.6F, 1.3F);
        level.removeBlock(pos, false);
        return InteractionResult.CONSUME;
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, net.minecraft.world.entity.LivingEntity placer,
                            net.minecraft.world.item.ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level instanceof net.minecraft.server.level.ServerLevel sl) {
            PhoneRing.track(sl, pos);
        }
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
        if (!state.is(newState.getBlock())) {
            if (level instanceof net.minecraft.server.level.ServerLevel sl) {
                PhoneRing.untrack(sl, pos);
            }
            level.playSound(null, pos, SoundEvents.WOOD_BREAK, SoundSource.BLOCKS, 0.7F, 0.85F);
        }
        super.onRemove(state, level, pos, newState, moving);
    }

    public static Block block() {
        return JiuweiMod.PHONE.get();
    }
}


