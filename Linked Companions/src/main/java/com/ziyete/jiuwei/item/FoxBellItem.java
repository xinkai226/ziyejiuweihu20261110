package com.ziyete.jiuwei.item;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.dialogue.FoxDialogue;
import com.ziyete.jiuwei.dialogue.JiuweiLines;
import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * 狐铃：九尾的唯一入口道具。
 * - 右键九尾：首次驯服（建立链接），已驯服则切换外观
 * - 右键空处：在身边召唤一只九尾（未驯服时无敌，右键再驯服）
 */
public class FoxBellItem extends Item {

    public FoxBellItem(Properties properties) {
        super(properties.stacksTo(1));
    }

    @Override
    public InteractionResult interactLivingEntity(ItemStack stack, Player player, LivingEntity target, InteractionHand hand) {
        if (!(target instanceof JiuweiFoxEntity fox)) {
            return InteractionResult.PASS;
        }
        if (player.level().isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (!fox.isTame()) {
            // 一人一只：已经有九尾的人认不了第二只
            if (player instanceof net.minecraft.server.level.ServerPlayer sp
                    && com.ziyete.jiuwei.link.FoxBinding.findAnywhere(sp) != null) {
                player.displayClientMessage(
                        Component.literal("你已经有九尾了 · 这只不会认你").withStyle(ChatFormatting.GRAY), true);
                return InteractionResult.FAIL;
            }
            fox.tame(player);
            fox.setOrderedToSit(false);
            FoxDialogue.forceSay(fox, player, JiuweiLines.TAME);
            player.displayClientMessage(Component.literal("九尾已与你建立链接").withStyle(ChatFormatting.AQUA), true);
        } else {
            fox.setVariant(fox.getVariant() + 1);
            player.displayClientMessage(Component.literal("形态切换为：" + fox.getVariantName())
                    .withStyle(ChatFormatting.LIGHT_PURPLE), true);
        }
        fox.playSound(SoundEvents.BELL_BLOCK, 0.9F, 1.4F);
        player.swing(hand, true);
        return InteractionResult.CONSUME;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide) {
            return InteractionResultHolder.sidedSuccess(stack, true);
        }
        if (!(level instanceof ServerLevel serverLevel)) {
            return InteractionResultHolder.pass(stack);
        }
        // 一人一只：已经有九尾了，铃铛只唤出一只普通狐狸
        if (player instanceof net.minecraft.server.level.ServerPlayer sp
                && com.ziyete.jiuwei.link.FoxBinding.findAnywhere(sp) != null) {
            net.minecraft.world.entity.animal.Fox plain =
                    net.minecraft.world.entity.EntityType.FOX.create(serverLevel);
            if (plain == null) {
                return InteractionResultHolder.fail(stack);
            }
            plain.moveTo(player.getX() + 1.0D, player.getY(), player.getZ() + 1.0D, player.getYRot(), 0.0F);
            plain.setVariant(net.minecraft.world.entity.animal.Fox.Type.RED);
            serverLevel.addFreshEntity(plain);
            serverLevel.playSound(null, player.blockPosition(), SoundEvents.BELL_BLOCK,
                    player.getSoundSource(), 0.6F, 1.2F);
            player.displayClientMessage(
                    Component.literal("你已经有九尾了 · 只唤来一只普通狐狸").withStyle(ChatFormatting.GRAY), true);
            player.getCooldowns().addCooldown(this, 40);
            return InteractionResultHolder.sidedSuccess(stack, false);
        }
        JiuweiFoxEntity fox = JiuweiMod.JIUWEI_FOX.get().create(serverLevel);
        if (fox == null) {
            return InteractionResultHolder.fail(stack);
        }
        fox.moveTo(player.getX() + 1.0D, player.getY(), player.getZ() + 1.0D, player.getYRot(), 0.0F);
        fox.setVariant(player.getRandom().nextInt(2));
        serverLevel.addFreshEntity(fox);
        serverLevel.playSound(null, player.blockPosition(), SoundEvents.BELL_BLOCK, player.getSoundSource(), 1.0F, 1.2F);
        player.displayClientMessage(Component.literal("九尾被唤到身边了，右键可以驯服").withStyle(ChatFormatting.AQUA), true);
        player.getCooldowns().addCooldown(this, 40);
        return InteractionResultHolder.sidedSuccess(stack, false);
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("jiuwei.tip.foxbell.1").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("jiuwei.tip.foxbell.2").withStyle(ChatFormatting.GRAY));
    }
}
