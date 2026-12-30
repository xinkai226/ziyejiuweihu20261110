package com.ziyete.jiuwei.block;

import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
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
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * 物资箱（军绿 / 金色两档）。
 *
 * 这个箱子不是玩家拿材料做出来的：它由辐射区维度的生成器
 * （RadiationChunkGenerator）直接刷在街区里。
 * 破坏规则：生存模式挖不动（getDestroyProgress 返回 0，进度条压根不走），
 * 创造模式可以正常挖掉（方便调试与清场），爆炸抗性 3600000 与基岩同档，炸不烂。
 *
 * 不加朝向、不做方块实体渲染器：模型就是一个 14×14×14 的箱体加一圈外扩的盖，
 * 贴图分军绿与金两套，靠材质区分档次。
 *
 * 右键直接把箱里的东西领走（塞背包，塞不下的掉脚下），领完开始计冷却，
 * 到点自动重新补给一批。物品池在 SupplyCrateBlockEntity#roll 里写死。
 */
public class SupplyCrateBlock extends BaseEntityBlock {

    private final boolean golden;

    public SupplyCrateBlock(boolean golden) {
        super(BlockBehaviour.Properties.of()
                // 硬度给个正常值：-1 会让创造模式也挖不动（原版基岩就是这样）。
                // 生存挖不动由下面的 getDestroyProgress 拦，不靠硬度负数。
                .strength(3.0F, 3600000.0F)
                .sound(SoundType.WOOD));
        this.golden = golden;
    }

    /** 只有创造模式能挖：其他模式破坏进度恒为 0，进度条不会走。 */
    @Override
    public float getDestroyProgress(BlockState state, Player player, BlockGetter level, BlockPos pos) {
        if (player != null && player.isCreative()) {
            return super.getDestroyProgress(state, player, level, pos);
        }
        return 0.0F;
    }

    public boolean isGolden() {
        return golden;
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new SupplyCrateBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return createTickerHelper(type, JiuweiMod.SUPPLY_CRATE_BE.get(), SupplyCrateBlockEntity::tick);
    }

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player,
                                 InteractionHand hand, BlockHitResult hit) {
        if (level.isClientSide()) {
            return InteractionResult.SUCCESS;
        }
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return InteractionResult.PASS;
        }
        if (!(level.getBlockEntity(pos) instanceof SupplyCrateBlockEntity crate)) {
            return InteractionResult.PASS;
        }
        int taken = crate.lootAll(serverPlayer);
        if (taken > 0) {
            long secs = crate.isGolden() ? SupplyCrateBlockEntity.GOLD_INTERVAL / 20L
                                         : SupplyCrateBlockEntity.GREEN_INTERVAL / 20L;
            serverPlayer.displayClientMessage(Component.literal(
                    "§a从" + (crate.isGolden() ? "金色物资箱" : "军绿物资箱") + "拿走 " + taken
                            + " 件物资 §7· " + secs / 60 + " 分钟后重新补给"), true);
        } else {
            long left = crate.refillSecondsLeft(level);
            if (left > 0) {
                serverPlayer.displayClientMessage(Component.literal(
                        "§7箱子已经空了，还要等 " + left + " 秒重新补给"), true);
            } else {
                serverPlayer.displayClientMessage(Component.literal("§7箱子已经空了"), true);
            }
        }
        return InteractionResult.SUCCESS;
    }
}
