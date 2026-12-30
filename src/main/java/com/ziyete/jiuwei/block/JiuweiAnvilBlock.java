package com.ziyete.jiuwei.block;

import com.ziyete.jiuwei.network.JiuweiNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/**
 * 九尾铁砧：外观就是原版铁砧，但
 * - 玩家挖不走、爆炸也炸不掉（strength(-1) + 破坏进度恒为 0）
 * - 右键直接打开九尾锻造台面板（0.4.135 起恢复这个入口；面板「武器 · 锻造」页里再点
 *   「打开铁砧界面」就是原版那套真容器：左槽 + 右槽 → 结果、名字输入框、完整背包）
 * - 客户端会画一圈发光描边，远远就看得出是特殊的那一个
 */
public class JiuweiAnvilBlock extends BaseEntityBlock {

    public JiuweiAnvilBlock(BlockBehaviour.Properties properties) {
        super(properties);
    }

    public JiuweiAnvilBlock() {
        this(BlockBehaviour.Properties.of()
                .mapColor(MapColor.METAL)
                .instrument(NoteBlockInstrument.IRON_XYLOPHONE)
                .strength(-1.0F, 3_600_000.0F)
                .sound(SoundType.ANVIL)
                .noOcclusion());
    }

    /** 挖不动：破坏进度永远是 0（创造模式也一样） */
    @Override
    public float getDestroyProgress(BlockState state, Player player, BlockGetter level, BlockPos pos) {
        return 0.0F;
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new JiuweiAnvilBlockEntity(pos, state);
    }

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player,
                                 InteractionHand hand, BlockHitResult hit) {
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (player instanceof ServerPlayer sp) {
            // 0.4.139：右键 = 九尾锻造台面板（服务端另建一个 AnvilMenu 引擎算铁砧规则，不挂容器）
            JiuweiNetwork.openForge(sp, pos);
            return InteractionResult.CONSUME;
        }
        return InteractionResult.PASS;
    }
}
