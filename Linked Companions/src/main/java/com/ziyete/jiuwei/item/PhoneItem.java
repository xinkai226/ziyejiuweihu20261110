package com.ziyete.jiuwei.item;

import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

import java.util.List;

/**
 * 话机物品：背包里带一段说明，右键放墙上/地上都能用。
 */
public class PhoneItem extends BlockItem {

    public PhoneItem(Block block, Properties props) {
        super(block, props);
    }

    @Override
    public void appendHoverText(ItemStack stack, Level level, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, level, tooltip, flag);
        tooltip.add(Component.translatable("jiuwei.tip.phone.wall").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("jiuwei.tip.phone.ground").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("jiuwei.tip.phone.quest").withStyle(ChatFormatting.GREEN));
        tooltip.add(Component.translatable("jiuwei.tip.phone.reward").withStyle(ChatFormatting.GREEN));
        tooltip.add(Component.translatable("jiuwei.tip.phone.ring").withStyle(ChatFormatting.DARK_GRAY));
    }
}
