package com.ziyete.jiuwei.block;

import com.ziyete.jiuwei.command.JiuweiCommands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * 辐射信标：辐射区维度的入场口。
 *
 * 造型不自己做 —— 直接拿原版信标（minecraft:block/beacon）当模型父级，
 * 只把玻璃与金属两层贴图换成紫色版，所以远看就是一座紫信标，
 * 不需要额外建模，也不会和原版信标混淆（名字、配方、行为都不一样）。
 *
 * 用法：合出来放主世界地上，右键 / 准星对准按 F 进来。
 * 只认主世界 —— 在下界、末地或辐射维度里放一个就能随时进出，准入闸门会直接失效。
 */
public class RadiationBeaconBlock extends BaseEntityBlock {

    public RadiationBeaconBlock() {
        super(BlockBehaviour.Properties.of()
                .strength(3.0F, 12.0F)
                .sound(SoundType.METAL)
                .lightLevel(state -> 12));
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new RadiationBeaconBlockEntity(pos, state);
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
        if (!level.dimension().equals(Level.OVERWORLD)) {
            serverPlayer.displayClientMessage(
                    Component.literal("§c信标只能放在主世界，其他维度放的不生效"), true);
            return InteractionResult.SUCCESS;
        }
        // 维度没注册上就先挡掉，免得"发起请求 → 10 秒后传送失败"这种糊账
        if (serverPlayer.getServer() == null
                || serverPlayer.getServer().getLevel(JiuweiCommands.RAD_DIM) == null) {
            serverPlayer.displayClientMessage(
                    Component.literal("§c辐射区维度没有注册上：检查 data/jiuwei/dimension/radiation_zone.json"), true);
            return InteractionResult.SUCCESS;
        }
        // 队伍要全员确认，确认齐了 10 秒倒计时再进；单人直接倒数
        com.ziyete.jiuwei.worldgen.RadEntry.request(serverPlayer);
        return InteractionResult.SUCCESS;
    }
}
