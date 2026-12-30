package com.ziyete.jiuwei.item;

import com.ziyete.jiuwei.link.ArmorPlates;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;

import java.util.List;

/**
 * 护甲板：像吃东西一样按住右键装一块（150 点），不超过当前护甲板格数上限。
 * 默认 3 格 = 450 点；重型护甲每级 +1 格，最多 6 格 = 900 点。
 */
public class ArmorPlateItem extends Item {

    public ArmorPlateItem(Properties properties) {
        super(properties);
    }

    @Override
    public int getUseDuration(ItemStack stack) {
        return 24;
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.EAT;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        player.startUsingItem(hand);
        return InteractionResultHolder.consume(player.getItemInHand(hand));
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        if (level.isClientSide || !(entity instanceof ServerPlayer sp)) {
            return stack;
        }
        int max = ArmorPlates.getMax(sp) * ArmorPlates.PER_PLATE;
        int cur = ArmorPlates.getCurrent(sp);
        if (cur >= max) {
            sp.displayClientMessage(Component.literal("护甲板已满（" + cur + "/" + max + "）")
                    .withStyle(ChatFormatting.GRAY), true);
            return stack;
        }
        int after = Math.min(max, cur + ArmorPlates.PER_PLATE);
        ArmorPlates.setCurrent(sp, after);
        level.playSound(null, sp.blockPosition(), SoundEvents.ARMOR_EQUIP_IRON,
                SoundSource.PLAYERS, 0.8F, 1.2F);
        sp.displayClientMessage(Component.literal("装上护甲板 · " + after + "/" + max)
                .withStyle(ChatFormatting.AQUA), true);
        if (!sp.getAbilities().instabuild) {
            stack.shrink(1);
        }
        return stack;
    }

    @Override
    public void appendHoverText(ItemStack stack, Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("jiuwei.tip.armorplate.1", ArmorPlates.PER_PLATE)
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("jiuwei.tip.armorplate.2")
                .withStyle(ChatFormatting.DARK_GRAY));
        tooltip.add(Component.translatable("jiuwei.tip.armorplate.3")
                .withStyle(ChatFormatting.DARK_GRAY));
    }
}
