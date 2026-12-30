package com.ziyete.jiuwei.client;

import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 只在开发者自测（环境变量 JIUWEI_SELFTEST）时启用的帧率探针：
 * 每 5 秒往 latest.log 打一行 [perf] fps / 渲染距离 / 实体数，
 * 正式游玩不会有任何输出，也不做任何额外计算。
 */
@Mod.EventBusSubscriber(modid = com.ziyete.jiuwei.JiuweiMod.MODID, value = Dist.CLIENT)
public final class ClientFpsProbe {

    private static long lastLog;

    private ClientFpsProbe() {}

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (System.getenv("JIUWEI_SELFTEST") == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastLog < 5000L) {
            return;
        }
        lastLog = now;
        LogUtils.getLogger().info("[perf] fps={} renderDist={} entities={}",
                mc.getFps(), mc.options.renderDistance().get(), mc.level.getEntityCount());
        if (System.getenv("JIUWEI_PHONEPROBE") != null) {
            JourneyMapPhonePlugin.probe();
        }
    }
}
