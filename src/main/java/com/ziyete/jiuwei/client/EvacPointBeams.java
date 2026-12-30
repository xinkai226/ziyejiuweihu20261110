package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.JiuweiMod;
import com.mojang.blaze3d.vertex.PoseStack;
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

import java.util.List;

/**
 * 撤离点的世界内光柱（0.4.191）。
 *
 * 原来的 EvacPointBeaconClient 只有客户端粒子，凑近了才稀稀拉拉几粒末影光点，
 * 玩家反馈"站在点上什么标识都没有"。这里补一条真正的信标光柱：
 *   · 纯客户端渲染，不摆方块、不写存档，别人看不到你手里的黄色点（只有你自己收到那份点位数据）；
 *   · 64 格内才画，避免远处一堆柱子挡视野；
 *   · 颜色分两种：绿色普通撤离 / 黄色紧急撤离；
 *   · 和 JiuweiEvacBeam（倒计时中的光柱）并存：倒计时那根更亮更高，点位这根常驻。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class EvacPointBeams {

    /** 画柱子的距离上限 */
    public static final double SHOW_RANGE = 64.0D;
    /** 柱子高度：够高，抬头看不见头，跟真信标一样 */
    private static final int HEIGHT = 384;
    private static final float[] GREEN_BEAM = {0.16F, 0.95F, 0.36F, 1.0F};
    private static final float[] YELLOW_BEAM = {1.0F, 0.78F, 0.12F, 1.0F};

    private EvacPointBeams() {}

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return;
        }
        if (!mc.level.dimension().location().toString().equals(EvacPointClient.dimension())) {
            return;
        }
        List<int[]> points = EvacPointClient.points();
        if (points.isEmpty()) {
            return;
        }
        Vec3 cam = event.getCamera().getPosition();
        double px = mc.player.getX();
        double pz = mc.player.getZ();
        PoseStack pose = event.getPoseStack();
        Matrix4f m = pose.last().pose();
        // 事件矩阵有的版本已经含 -camera 平移，有的没有：两种都兼容
        boolean cameraSpace = Math.abs(m.m30() + cam.x) < 0.5D
                && Math.abs(m.m31() + cam.y) < 0.5D
                && Math.abs(m.m32() + cam.z) < 0.5D;
        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();
        float partial = event.getPartialTick();
        for (int[] p : points) {
            double dx = (p[1] + 0.5D) - px;
            double dz = (p[3] + 0.5D) - pz;
            if (dx * dx + dz * dz > SHOW_RANGE * SHOW_RANGE) {
                continue;
            }
            float[] colors = p[0] == 1 ? YELLOW_BEAM : GREEN_BEAM;
            pose.pushPose();
            if (cameraSpace) {
                pose.translate(p[1] + 0.5D, p[2], p[3] + 0.5D);
            } else {
                pose.translate(p[1] + 0.5D - cam.x, p[2] - cam.y, p[3] + 0.5D - cam.z);
            }
            BeaconRenderer.renderBeaconBeam(pose, buffer, BeaconRenderer.BEAM_LOCATION,
                    partial, 1.0F, mc.level.getGameTime(), 0, HEIGHT, colors, 0.20F, 0.30F);
            buffer.endBatch(RenderType.beaconBeam(BeaconRenderer.BEAM_LOCATION, true));
            pose.popPose();
        }
    }
}
