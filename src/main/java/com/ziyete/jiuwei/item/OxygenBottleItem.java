package com.ziyete.jiuwei.item;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;

/**
 * 0.6.76 便携氧气瓶。
 *
 * <ul>
 *   <li>右键按住约 1.2 秒（24 tick）回满氧气；中途松手取消、不扣耐久</li>
 *   <li>100 耐久、每次 -20，正好 5 次，用尽销毁（耐久条照常显示）</li>
 *   <li>水下陆地都能用；陆地用等于浪费一次（按用户口径，不做"只能水下"的限制）</li>
 *   <li>只能自己用：不做"递给别人"的接口，要给别人就丢出来让对方捡</li>
 * </ul>
 */
public class OxygenBottleItem extends Item {

    private static final int USE_TICKS = 24;
    private static final int DURABILITY_COST = 20;

    public OxygenBottleItem(Properties properties) {
        super(properties);
    }

    @Override
    public int getUseDuration(ItemStack stack) {
        return USE_TICKS;
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.DRINK;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        player.startUsingItem(hand);
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        if (entity instanceof ServerPlayer player) {
            player.setAirSupply(player.getMaxAirSupply());
            // 美西螈形态下"空气"就是湿润度（同一套 airSupply），这里已经一并补满；
            // 若日后 SSC 换成独立 resource，在这里补第二套
            stack.hurtAndBreak(DURABILITY_COST, player,
                    e -> e.broadcastBreakEvent(player.getUsedItemHand()));
            level.playSound(null, player.blockPosition(), SoundEvents.BOTTLE_EMPTY,
                    SoundSource.PLAYERS, 0.7F, 1.4F);
            player.displayClientMessage(
                    net.minecraft.network.chat.Component.literal("氧气已回满（剩 "
                            + Math.max(0, (stack.getMaxDamage() - stack.getDamageValue())) + " / "
                            + stack.getMaxDamage() + "）"), true);
        }
        return stack;
    }
}
