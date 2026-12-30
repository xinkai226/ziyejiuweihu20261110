package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Random;

/**
 * 终极技能落地的客户端表现：
 * - 闪白/闪红（画在 JiuweiUltimateHud 里）
 * - 镜头抖动（这里，按剩余 tick 衰减）
 * 只在客户端生效，服务端发一个 UltimateBoomPacket 到这里置状态。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class JiuweiUltimateEffects {

    private static final Random RANDOM = new Random();
    /** 抖动总时长，和 ClientState.startBoom 里一致 */
    private static final int BOOM_TOTAL = 45;

    private JiuweiUltimateEffects() {}

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            JiuweiClientState.tickBoom();
        }
    }

    /** 镜头抖动：越接近 0 越弱 */
    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        int ticks = JiuweiClientState.boomTicks();
        if (ticks <= 0) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        float power = (ticks / (float) BOOM_TOTAL);
        int kind = JiuweiClientState.boomKind();
        // 核弹抖得更狠、更久
        double amp = (kind == 1 ? 3.4D : 2.2D) * power;
        event.setYaw((float) (event.getYaw() + (RANDOM.nextDouble() - 0.5D) * amp * 2.0D));
        event.setPitch((float) (event.getPitch() + (RANDOM.nextDouble() - 0.5D) * amp));
        event.setRoll((float) (event.getRoll() + (RANDOM.nextDouble() - 0.5D) * amp));
    }
}
