package com.ziyete.jiuwei.item;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.dialogue.FoxDialogue;
import com.ziyete.jiuwei.dialogue.JiuweiLines;
import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

/**
 * 九尾刷怪蛋：放下即自动与放置者建立链接（不需要再驯服）。
 * 出生赠送与这个蛋配合，玩家第一次进世界就能直接拿到一只听话的九尾。
 */
public class JiuweiEggItem extends Item {

    public JiuweiEggItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos().relative(context.getClickedFace());
        if (!level.isEmptyBlock(pos)) {
            return InteractionResult.FAIL;
        }
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (!(level instanceof ServerLevel serverLevel)) {
            return InteractionResult.FAIL;
        }

        Player player = context.getPlayer();

        // 一人一只：已经有一只活着的九尾，这枚蛋只孵出一只普通狐狸（不再给第二只）
        if (player instanceof net.minecraft.server.level.ServerPlayer serverPlayer
                && com.ziyete.jiuwei.link.FoxBinding.findAnywhere(serverPlayer) != null) {
            net.minecraft.world.entity.animal.Fox plain =
                    net.minecraft.world.entity.EntityType.FOX.create(serverLevel);
            if (plain == null) {
                return InteractionResult.FAIL;
            }
            plain.moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D,
                    player.getYRot(), 0.0F);
            plain.setVariant(net.minecraft.world.entity.animal.Fox.Type.RED);
            serverLevel.addFreshEntity(plain);
            serverLevel.playSound(null, pos, SoundEvents.BELL_BLOCK, SoundSource.NEUTRAL, 0.6F, 1.2F);
            serverPlayer.displayClientMessage(
                    Component.literal("你已经有九尾了 · 这枚蛋只孵出一只普通狐狸")
                            .withStyle(ChatFormatting.GRAY), true);
            ItemStack stack = context.getItemInHand();
            if (!player.getAbilities().instabuild) {
                stack.shrink(1);
            }
            return InteractionResult.CONSUME;
        }

        JiuweiFoxEntity fox = JiuweiMod.JIUWEI_FOX.get().create(serverLevel);
        if (fox == null) {
            return InteractionResult.FAIL;
        }
        fox.moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D,
                player != null ? player.getYRot() : 0.0F, 0.0F);
        fox.setVariant(fox.getRandom().nextInt(2));
        if (player != null) {
            // 放置即绑定：直接建立链接，跳过驯服流程
            fox.tame(player);
            fox.setOrderedToSit(false);
            if (player instanceof net.minecraft.server.level.ServerPlayer serverPlayer) {
                com.ziyete.jiuwei.link.FoxBinding.bind(serverPlayer, fox);
            }
        }
        serverLevel.addFreshEntity(fox);

        serverLevel.sendParticles(ParticleTypes.HEART,
                pos.getX() + 0.5D, pos.getY() + 1.0D, pos.getZ() + 0.5D,
                8, 0.3D, 0.4D, 0.3D, 0.01D);
        serverLevel.playSound(null, pos, SoundEvents.BELL_BLOCK, SoundSource.NEUTRAL, 0.9F, 1.5F);

        if (player != null) {
            player.displayClientMessage(
                    Component.literal("九尾与你建立了链接").withStyle(ChatFormatting.AQUA), true);
            FoxDialogue.forceSay(fox, player, JiuweiLines.TAME);
            ItemStack stack = context.getItemInHand();
            if (!player.getAbilities().instabuild) {
                stack.shrink(1);
            }
        }
        return InteractionResult.CONSUME;
    }
}
