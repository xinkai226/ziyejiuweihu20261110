package com.ziyete.jiuwei.event;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.economy.Evac;
import com.ziyete.jiuwei.economy.EvacPoints;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** 撤离据点的每 tick 推进（粒子圈 / 光柱 / 倒计时 / 到点传送） */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class EvacEvents {

    private EvacEvents() {}

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        EvacPoints.tick(event.getServer());
        Evac.tick(event.getServer());
    }
}
