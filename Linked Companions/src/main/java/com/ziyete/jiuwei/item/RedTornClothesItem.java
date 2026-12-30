package com.ziyete.jiuwei.item;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

import java.util.List;

/**
 * 红色破损衣服的 BlockItem：悬浮显示四个名字（中英文两种叫法 + 网络传说名），
 * 再给一段"照着现实问题写"的忠告，最后一句告诉玩家右键能干什么。
 */
public class RedTornClothesItem extends BlockItem {

    public RedTornClothesItem(Block block, Properties properties) {
        super(block, properties);
    }

    @Override
    public void appendHoverText(ItemStack stack, Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.jiuwei.red_torn_clothes.title")
                .withStyle(ChatFormatting.RED, ChatFormatting.ITALIC));
        tooltip.add(Component.translatable("tooltip.jiuwei.red_torn_clothes.story")
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.jiuwei.red_torn_clothes.quest")
                .withStyle(ChatFormatting.DARK_GRAY));
    }
}
