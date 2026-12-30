package com.ziyete.jiuwei.item;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.List;

/** 禁毒贴纸：贴墙上就是 3×2 的大贴纸，鼠标悬停看说明 */
public class PosterItem extends Item {

    public PosterItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        Direction face = context.getClickedFace();
        if (face.getAxis().isVertical()) {
            return InteractionResult.FAIL;
        }
        Player player = context.getPlayer();
        BlockPos anchor = context.getClickedPos().relative(face);
        if (player != null && !player.mayUseItemAt(anchor, face, context.getItemInHand())) {
            return InteractionResult.FAIL;
        }
        com.ziyete.jiuwei.entity.PosterEntity poster =
                new com.ziyete.jiuwei.entity.PosterEntity(level, anchor, face);
        if (!poster.survives()) {
            poster.discard();
            return InteractionResult.FAIL;
        }
        if (!level.isClientSide) {
            poster.playPlacementSound();
            level.addFreshEntity(poster);
        }
        context.getItemInHand().shrink(1);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level,
                                List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, level, tooltip, flag);
        tooltip.add(Component.translatable("tooltip.jiuwei.poster.dim").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.jiuwei.poster.joke").withStyle(ChatFormatting.DARK_PURPLE));
        tooltip.add(Component.translatable("tooltip.jiuwei.poster.tip").withStyle(ChatFormatting.GOLD));
    }
}
