package com.ziyete.jiuwei.client;

import com.mojang.blaze3d.shaders.FogShape;
import com.ziyete.jiuwei.command.JiuweiCommands;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 辐射区里的空气：站在辐射圈里时把雾推成暗砖红、拉近视野。
 *
 * <p>调用点放在 {@link FogGuard} 的最末尾 —— 那边先把别的模组改的雾还原成原版，
 * 这里再盖上我们自己的，顺序才对，否则会被 FogGuard 抹掉。
 */
@Mod.EventBusSubscriber(modid = com.ziyete.jiuwei.JiuweiMod.MODID, value = Dist.CLIENT)
public final class RadFog {

    private RadFog() {}

    private static boolean active() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return false;
        }
        if (!mc.level.dimension().equals(JiuweiCommands.RAD_DIM)) {
            return false;
        }
        return RadiationHud.active() && RadiationHud.inZone();
    }

    public static void applyColor(ViewportEvent.ComputeFogColor event) {
        if (!active()) {
            return;
        }
        // 淡蓝偏冷，不要压得太浓：全图阶段只比扩散期多一点点
        float blend = RadiationHud.phase() == 2 ? 0.40F : 0.30F;
        event.setRed(event.getRed() * (1.0F - blend) + 0.18F * blend);
        event.setGreen(event.getGreen() * (1.0F - blend) + 0.32F * blend);
        event.setBlue(event.getBlue() * (1.0F - blend) + 0.62F * blend);
    }

    public static void applyFog(ViewportEvent.RenderFog event) {
        if (!active()) {
            return;
        }
        boolean full = RadiationHud.phase() == 2;
        // 远处仍要看得清，只把视野轻微压近一点
        event.setNearPlaneDistance(full ? 16.0F : 20.0F);
        event.setFarPlaneDistance(full ? 160.0F : 200.0F);
        event.setFogShape(FogShape.SPHERE);
        event.setCanceled(true);
    }
}
