package com.ziyete.jiuwei.item;

import com.ziyete.jiuwei.entity.TalismanEntity;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * 符纸：一次性远程法器，一格最多 9 张。
 *
 * 右键投出，命中炸开半径 4 格的符文火：
 * 中心 300、边缘 100（线性衰减），全部走 TrueDamage（免疫怪也掉血）；
 * 没被炸死的生物点燃 8 秒。
 */
public class TalismanItem extends Item {

    /** 投掷后冷却 tick（1.5 秒） */
    public static final int COOLDOWN_TICKS = 30;

    public TalismanItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!level.isClientSide) {
            TalismanEntity projectile = new TalismanEntity(level, player);
            projectile.setItem(stack.copyWithCount(1));
            projectile.shootFromRotation(player, player.getXRot(), player.getYRot(), 0.0F, 2.0F, 0.6F);
            level.addFreshEntity(projectile);
        }
        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }
        player.getCooldowns().addCooldown(this, COOLDOWN_TICKS);
        level.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 0.85F, 1.25F);
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, level, tooltip, flag);
        tooltip.add(Component.translatable("jiuwei.tip.talisman.1").withStyle(net.minecraft.ChatFormatting.GRAY));
        tooltip.add(Component.translatable("jiuwei.tip.talisman.2")
                .withStyle(net.minecraft.ChatFormatting.GRAY));
        tooltip.add(Component.translatable("jiuwei.tip.talisman.3")
                .withStyle(net.minecraft.ChatFormatting.DARK_AQUA));
    }
}
