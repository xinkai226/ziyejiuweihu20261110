package com.ziyete.jiuwei.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.ziyete.jiuwei.entity.FrostBladeEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** 冰刃实体渲染：模型自转（原版 spin 动画每 45° 一帧、整圈 0.25 秒） */
public class FrostBladeRenderer extends EntityRenderer<FrostBladeEntity> {

    /** 0.7 → 1.1 倍缩放（0.6.31 用户要求技能模型调大），双头刃横跨约 2.2 格 */
    private static final float U = 1.0F / 16.0F * 1.1F;

    public FrostBladeRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
    }

    @Override
    public ResourceLocation getTextureLocation(FrostBladeEntity entity) {
        return BladeModelData.TEX;
    }

    @Override
    public void render(FrostBladeEntity entity, float yaw, float partial, PoseStack pose,
                       MultiBufferSource buffers, int light) {
        BladeModelData.Model model = BladeModelData.get();
        if (model == null || model.tris.length < 15) {
            return;
        }
        pose.pushPose();
        pose.translate(0D, 0.35D, 0D);
        pose.scale(U, U, U);
        // 自转：360° / 0.25 秒 = 每 tick 72°
        pose.mulPose(Axis.YP.rotationDegrees((entity.tickCount + partial) * 72.0F));
        emit(model, pose, buffers, light);
        pose.popPose();
        super.render(entity, yaw, partial, pose, buffers, light);
    }

    private static void emit(BladeModelData.Model model, PoseStack pose, MultiBufferSource buffers, int light) {
        Matrix4f mat = pose.last().pose();
        VertexConsumer vc = buffers.getBuffer(RenderType.entityCutoutNoCull(BladeModelData.TEX));
        float[] tris = model.tris;
        float tw = model.texW <= 0 ? 1024F : model.texW;
        float th = model.texH <= 0 ? 1024F : model.texH;
        for (int i = 0; i + 14 < tris.length; i += 15) {
            float ax = tris[i + 9] - tris[i], ay = tris[i + 10] - tris[i + 1], az = tris[i + 11] - tris[i + 2];
            float bx = tris[i + 12] - tris[i], by = tris[i + 13] - tris[i + 1], bz = tris[i + 14] - tris[i + 2];
            float nx = ay * bz - az * by;
            float ny = az * bx - ax * bz;
            float nz = ax * by - ay * bx;
            float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (len < 1.0E-6F) {
                nx = 0F;
                ny = 1F;
                nz = 0F;
            } else {
                nx /= len;
                ny /= len;
                nz /= len;
            }
            Matrix3f nm = pose.last().normal();
            Vector3f n = new Vector3f(nx, ny, nz).mul(nm);
            n.normalize();
            for (int v = 0; v < 3; v++) {
                int o = i + v * 5;
                vc.vertex(mat, tris[o], tris[o + 1], tris[o + 2])
                        .color(255, 255, 255, 255)
                        .uv(tris[o + 3] / tw, tris[o + 4] / th)
                        .overlayCoords(OverlayTexture.NO_OVERLAY)
                        .uv2(light)
                        .normal(n.x, n.y, n.z)
                        .endVertex();
            }
        }
    }
}
