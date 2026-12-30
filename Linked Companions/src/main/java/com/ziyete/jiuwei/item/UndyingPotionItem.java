package com.ziyete.jiuwei.item;

import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.core.particles.ParticleTypes;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * 不死图腾药水：喝下后获得「不死图腾」效果（挡下一次致命伤）。
 * 酿造配方：粗制的药水 + 不死图腾。
 */
public class UndyingPotionItem extends Item {

    /** 效果持续 10 分钟 */
    public static final int DURATION = 20 * 60 * 10;

    public UndyingPotionItem(Properties properties) {
        super(properties.stacksTo(1));
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide) {
            return InteractionResultHolder.consume(stack);
        }
        player.addEffect(new MobEffectInstance(JiuweiMod.UNDYING.get(), DURATION, 0, false, true, true));
        level.playSound(null, player.blockPosition(), SoundEvents.GENERIC_DRINK,
                SoundSource.PLAYERS, 1.0F, 1.0F);
        level.playSound(null, player.blockPosition(), SoundEvents.TOTEM_USE,
                SoundSource.PLAYERS, 0.45F, 1.6F);
        if (level instanceof net.minecraft.server.level.ServerLevel serverLevel) {
            serverLevel.sendParticles(ParticleTypes.TOTEM_OF_UNDYING,
                    player.getX(), player.getY() + 1.0D, player.getZ(), 24, 0.35D, 0.6D, 0.35D, 0.15D);
        }
        player.displayClientMessage(Component.literal("不死图腾之力：下一次致命伤将被抵消（10 分钟）")
                .withStyle(ChatFormatting.GOLD), true);
        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }
        player.getCooldowns().addCooldown(this, 40);
        player.swing(hand, true);
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("jiuwei.tip.undyingpotion.1").withStyle(ChatFormatting.GOLD));
        tooltip.add(Component.translatable("jiuwei.tip.undyingpotion.2").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("jiuwei.tip.undyingpotion.3").withStyle(ChatFormatting.DARK_PURPLE));
    }
}
