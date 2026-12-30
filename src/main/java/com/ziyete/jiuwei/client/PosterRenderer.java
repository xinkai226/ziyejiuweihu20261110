package com.ziyete.jiuwei.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.ziyete.jiuwei.entity.PosterEntity;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

/**
 * 3×2 贴纸的渲染：一整张画挂上去，朝向跟着实体 yaw。
 * yaw 由 HangingEntity.setDirection 写成「方向 * 90」，所以这里直接用 (180 - yaw) 转。
 */
public class PosterRenderer extends EntityRenderer<PosterEntity> {

    private static final ResourceLocation TEXTURE =
            new ResourceLocation("jiuwei", "textures/entity/poster.png");

    public PosterRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.shadowRadius = 0.0F;
    }

    @Override
    public void render(PosterEntity entity, float entityYaw, float partialTick,
                       PoseStack poseStack, MultiBufferSource buffer, int packedLight) {
        poseStack.pushPose();
        poseStack.mulPose(Axis.YP.rotationDegrees(180.0F - entityYaw));
        poseStack.scale(0.0625F, 0.0625F, 0.0625F);
        VertexConsumer vc = buffer.getBuffer(RenderType.entityCutoutNoCull(TEXTURE));
        int light = LevelRenderer.getLightColor(entity.level(), entity.blockPosition());
        PoseStack.Pose pose = poseStack.last();
        Matrix4f m = pose.pose();
        Matrix3f n = pose.normal();
        float half = PosterEntity.POSTER_W / 2.0F;
        float halfH = PosterEntity.POSTER_H / 2.0F;
        // 正面朝 -Z：从正面看，屏幕左边是 +x
        quad(vc, m, n, light,
                half, -halfH, 0.0F, 1.0F,
                -half, -halfH, 1.0F, 1.0F,
                -half, halfH, 1.0F, 0.0F,
                half, halfH, 0.0F, 0.0F);
        poseStack.popPose();
        super.render(entity, entityYaw, partialTick, poseStack, buffer, packedLight);
    }

    private static void quad(VertexConsumer vc, Matrix4f m, Matrix3f n, int light,
                             float x1, float y1, float u1, float v1,
                             float x2, float y2, float u2, float v2,
                             float x3, float y3, float u3, float v3,
                             float x4, float y4, float u4, float v4) {
        vertex(vc, m, n, light, x1, y1, u1, v1);
        vertex(vc, m, n, light, x2, y2, u2, v2);
        vertex(vc, m, n, light, x3, y3, u3, v3);
        vertex(vc, m, n, light, x4, y4, u4, v4);
    }

    private static void vertex(VertexConsumer vc, Matrix4f m, Matrix3f n, int light,
                               float x, float y, float u, float v) {
        vc.vertex(m, x, y, -0.5F)
                .color(255, 255, 255, 255)
                .uv(u, v)
                .overlayCoords(OverlayTexture.NO_OVERLAY)
                .uv2(light)
                .normal(n, 0.0F, 0.0F, -1.0F)
                .endVertex();
    }

    @Override
    public ResourceLocation getTextureLocation(PosterEntity entity) {
        return TEXTURE;
    }
}
