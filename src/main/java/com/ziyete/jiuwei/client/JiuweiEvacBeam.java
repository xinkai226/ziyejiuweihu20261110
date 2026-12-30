package com.ziyete.jiuwei.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BeaconRenderer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

/**
 * 撤离点光柱：不放置任何方块，纯客户端渲染，直接复用原版信标光柱的绘制函数。
 * 坐标由 EvacHudPacket 每秒推一次；超过 3 秒没收到新包就自动熄灭（防止跑出 500 格后残留）。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class JiuweiEvacBeam {

    /** 绿色：信标柱那种渐亮色 */
    private static final float[] COLORS = {0.18F, 0.95F, 0.38F, 1.0F};
    /** 光柱高度：原版信标是通天的，这里给 1024，玩家抬头看不到头，跟真信标一样 */
    private static final int HEIGHT = 1024;

    private static double x;
    private static double y;
    private static double z;
    private static long lastUpdate;
    private static boolean active;

    private JiuweiEvacBeam() {}

    public static void apply(double px, double py, double pz, boolean on) {
        x = px;
        y = py;
        z = pz;
        active = on;
        lastUpdate = System.currentTimeMillis();
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (!active) {
            return;
        }
        if (System.currentTimeMillis() - lastUpdate > 3000L) {
            active = false;
            return;
        }
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return;
        }
        PoseStack pose = event.getPoseStack();
        Vec3 cam = event.getCamera().getPosition();

        // 不依赖猜测：看当前矩阵里是否已经含 -camera 平移，两种约定都能对上位置
        Matrix4f m = pose.last().pose();
        boolean cameraSpace = Math.abs(m.m30() + cam.x) < 0.5D
                && Math.abs(m.m31() + cam.y) < 0.5D
                && Math.abs(m.m32() + cam.z) < 0.5D;

        pose.pushPose();
        if (cameraSpace) {
            pose.translate(x, y, z);
        } else {
            pose.translate(x - cam.x, y - cam.y, z - cam.z);
        }
        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();
        BeaconRenderer.renderBeaconBeam(pose, buffer, BeaconRenderer.BEAM_LOCATION,
                event.getPartialTick(), 1.0F, mc.level.getGameTime(),
                0, HEIGHT, COLORS, 0.24F, 0.32F);
        buffer.endBatch(RenderType.beaconBeam(BeaconRenderer.BEAM_LOCATION, true));
        pose.popPose();
    }
}
