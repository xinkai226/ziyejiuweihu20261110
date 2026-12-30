package com.ziyete.jiuwei.event;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.command.JiuweiCommands;
import com.ziyete.jiuwei.worldgen.RadConsumables;
import com.ziyete.jiuwei.worldgen.RadiationProtection;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 吃东西给防护池加秒：金苹果 60、附魔金苹果 60、金胡萝卜 30、金西瓜 30。
 * 只在辐射维度里生效（主世界吃苹果不该给辐射防护）。
 * 抗辐射药不走这里 —— 它自己在 RadPillItem.finishUsingItem 里加，免得重复加两次。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class RadConsumeEvents {

    private RadConsumeEvents() {}

    @SubscribeEvent
    public static void onFinishUse(LivingEntityUseItemEvent.Finish event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (!player.level().dimension().equals(JiuweiCommands.RAD_DIM)) {
            return;
        }
        ItemStack stack = event.getItem();
        int seconds = RadConsumables.secondsFor(stack);
        if (seconds > 0) {
            RadiationProtection.addPool(player, seconds);
        }
    }
}
