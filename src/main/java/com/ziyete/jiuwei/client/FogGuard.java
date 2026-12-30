package com.ziyete.jiuwei.client;

import com.mojang.blaze3d.shaders.FogShape;
import com.ziyete.jiuwei.JiuweiMod;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 雾复原：把别的模组「临时把画面压黑」那一套雾效抹掉。
 *
 * 恐怖类模组（雾中人、哭泣天使等）不像监守者那样给 darkness 效果，
 * 而是直接改雾色 / 把雾拉近，屏幕就整块变成黑灰，跑起来很难受。
 * 这里在事件的最前（HIGHEST）记下原版算出来的雾色和雾距离，
 * 再在最后（LOWEST）把它们写回去 —— 等于所有模组对雾的改动都被还原，
 * 水下、岩浆、下雨、夜晚的原版雾照旧。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class FogGuard {

    private static float red;
    private static float green;
    private static float blue;
    private static boolean hasColor;

    private static float near;
    private static float far;
    private static FogShape shape = FogShape.SPHERE;
    private static boolean wasCanceled;
    private static boolean hasFog;

    private FogGuard() {}

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onComputeColorFirst(ViewportEvent.ComputeFogColor event) {
        red = event.getRed();
        green = event.getGreen();
        blue = event.getBlue();
        hasColor = true;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onComputeColorLast(ViewportEvent.ComputeFogColor event) {
        if (hasColor) {
            event.setRed(red);
            event.setGreen(green);
            event.setBlue(blue);
        }
        // 原版雾还原完之后，再盖上辐射区自己的暗砖红（顺序错了会被抹掉）
        RadFog.applyColor(event);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderFogFirst(ViewportEvent.RenderFog event) {
        near = event.getNearPlaneDistance();
        far = event.getFarPlaneDistance();
        shape = event.getFogShape();
        wasCanceled = event.isCanceled();
        hasFog = true;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRenderFogLast(ViewportEvent.RenderFog event) {
        if (hasFog) {
            if (!wasCanceled) {
                // 原版本来没接管雾：谁接管了都退回去，用原版距离
                if (event.isCanceled()) {
                    event.setCanceled(false);
                }
            } else {
                // 原版自己接管了（水下、岩浆等）：把距离和形状恢复成原版
                event.setNearPlaneDistance(near);
                event.setFarPlaneDistance(far);
                event.setFogShape(shape);
                event.setCanceled(true);
            }
        }
        // 辐射区：最后再压一层自己的雾（在圈里才生效）
        RadFog.applyFog(event);
    }
}
