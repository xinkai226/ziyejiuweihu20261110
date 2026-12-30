package com.ziyete.jiuwei.event;

import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.item.ItemTossEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 九尾蛋被丢出去的监听：从这里开始计时"一天不捡"。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class JiuweiEggEvents {

    private JiuweiEggEvents() {}

    @SubscribeEvent
    public static void onToss(ItemTossEvent event) {
        if (event.getPlayer() instanceof ServerPlayer player) {
            com.ziyete.jiuwei.link.EggEvent.onToss(player, event.getEntity());
        }
    }
}
