package com.ziyete.jiuwei.event;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.worldgen.RadCrow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** 死亡事件 → 辐射图的乌鸦（击杀攒够 / 队友倒下） */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class RadCrowEvents {

    private RadCrowEvents() {}

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        LivingEntity dead = event.getEntity();
        if (dead.level().isClientSide()) {
            return;
        }
        if (dead.level() instanceof ServerLevel level) {
            try {
                RadCrow.noteKill(level, dead);
            } catch (Throwable ignored) {
                // 乌鸦只是氛围，出错不能影响死亡结算
            }
        }
    }
}
