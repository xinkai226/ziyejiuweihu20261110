package com.ziyete.jiuwei.item;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * 紫色怪物蛋的物品形态。
 * 鼠标悬停时按三行：名字出处 / 那句忠告 / 放下去会发生什么。
 */
public class PurpleMonsterEggItem extends BlockItem {

    public PurpleMonsterEggItem(Block block, Properties properties) {
        super(block, properties);
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level,
                                List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, level, tooltip, flag);
        tooltip.add(Component.translatable("tooltip.jiuwei.purple_monster_egg.title")
                .withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.ITALIC));
        tooltip.add(Component.translatable("tooltip.jiuwei.purple_monster_egg.warn")
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.jiuwei.purple_monster_egg.hint")
                .withStyle(ChatFormatting.DARK_GRAY));
    }
}
