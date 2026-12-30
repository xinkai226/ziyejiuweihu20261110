package com.ziyete.jiuwei.client;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/**
 * 0.6.76 复活黑屏（1.5 秒）：渐黑 0.5s → 全黑 0.5s → 渐亮 0.5s。
 *
 * <p>计时用 {@link System#nanoTime()}，不挂 tick 事件，所以掉帧 / 暂停都不影响总时长。
 * 只盖一层纯黑，不挡任何 HUD 逻辑（画在最上层，玩家看不到这就是目的）。
 */
@net.minecraftforge.fml.common.Mod.EventBusSubscriber(modid = "jiuwei",
        value = net.minecraftforge.api.distmarker.Dist.CLIENT,
        bus = net.minecraftforge.fml.common.Mod.EventBusSubscriber.Bus.MOD)
public final class ReviveCurtain {

    /** 总长 1.5 秒 */
    private static final long TOTAL_MS = 1500L;
    private static final long FADE_IN_MS = 500L;
    private static final long HOLD_MS = 500L;

    private static long startNanos = -1L;

    private ReviveCurtain() {
    }

    /** 收到服务端"被空投了"的信号时调用 */
    public static void trigger() {
        startNanos = System.nanoTime();
    }

    public static boolean active() {
        if (startNanos < 0L) {
            return false;
        }
        return (System.nanoTime() - startNanos) / 1_000_000L < TOTAL_MS;
    }

    @SubscribeEvent
    public static void register(RegisterGuiOverlaysEvent event) {
        event.registerAboveAll("jiuwei_revive_curtain", ReviveCurtain::render);
    }

    /** 当前该盖多黑（0..1） */
    private static float alpha() {
        long ms = (System.nanoTime() - startNanos) / 1_000_000L;
        if (ms >= TOTAL_MS) {
            return 0.0F;
        }
        if (ms < FADE_IN_MS) {
            return Math.min(1.0F, ms / (float) FADE_IN_MS);
        }
        if (ms < FADE_IN_MS + HOLD_MS) {
            return 1.0F;
        }
        long left = TOTAL_MS - ms;
        return Math.max(0.0F, Math.min(1.0F, left / (float) (TOTAL_MS - FADE_IN_MS - HOLD_MS)));
    }

    private static void render(net.minecraftforge.client.gui.overlay.ForgeGui gui,
                               GuiGraphics g, float partialTick, int screenWidth, int screenHeight) {
        if (!active()) {
            return;
        }
        int w = screenWidth;
        int h = screenHeight;
        float a = alpha();
        int ai = (int) (a * 255.0F) & 0xFF;
        RenderSystem.enableBlend();
        g.fill(0, 0, w, h, (ai << 24));
        RenderSystem.disableBlend();
    }
}
