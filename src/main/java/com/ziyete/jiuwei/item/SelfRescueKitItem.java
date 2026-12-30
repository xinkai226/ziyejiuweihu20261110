package com.ziyete.jiuwei.item;

import com.ziyete.jiuwei.link.Downed;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import java.util.List;

/** 自救包：只有倒地时能用；使用后立刻恢复到 50% 血量并消耗 1 个 */
public final class SelfRescueKitItem extends Item {

    public SelfRescueKitItem(Properties properties) {
        super(properties);
    }

    /** 背包里有没有自救包（倒地时给客户端判断中间圆钮亮不亮） */
    /** 消耗一个自救包，成功返回 true */
    public static boolean consumeKit(net.minecraft.world.entity.player.Player player) {
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            net.minecraft.world.item.ItemStack stack = player.getInventory().getItem(i);
            if (stack.getItem() instanceof SelfRescueKitItem) {
                if (!player.getAbilities().instabuild) {
                    stack.shrink(1);
                }
                return true;
            }
        }
        return false;
    }

    /** 背包里一共几个自救包 */
    public static int countKit(Player player) {
        int n = 0;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            if (player.getInventory().getItem(i).getItem() instanceof SelfRescueKitItem) {
                n += player.getInventory().getItem(i).getCount();
            }
        }
        return n;
    }

    public static boolean hasKit(Player player) {
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            if (player.getInventory().getItem(i).getItem() instanceof SelfRescueKitItem) {
                return true;
            }
        }
        return false;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return InteractionResultHolder.success(stack);
        }
        if (!Downed.isDowned(serverPlayer)) {
            serverPlayer.displayClientMessage(Component.literal("你现在不需要自救包（只有倒地时能用）")
                    .withStyle(ChatFormatting.GRAY), true);
            return InteractionResultHolder.fail(stack);
        }
        Downed.selfRescue(serverPlayer);
        return InteractionResultHolder.success(stack);
    }

    @Override
    public void appendHoverText(ItemStack stack, Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("jiuwei.tip.selfrescue.1").withStyle(ChatFormatting.GRAY));
    }
}
