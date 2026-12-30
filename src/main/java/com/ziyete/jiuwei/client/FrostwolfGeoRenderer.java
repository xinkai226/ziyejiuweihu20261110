package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.entity.FrostwolfEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import com.mojang.blaze3d.vertex.PoseStack;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

/**
 * 霜风狼 GeckoLib 渲染器（0.6.30）。
 *
 * 模型是作者给的 bedrock 几何（1 单位 = 1/16 格），所以缩放保持 1.0，跟原来的自研渲染一致。
 * 隐形（合体态停放 / 分离前的藏身）一律不画，避免"两只狼"的老问题。
 *
 * 0.6.41：究极态天降的那只临时巨狼按实体同步的倍率（2.6）临时放大画，
 * 画完立刻还原，避免把倍率留在同一个渲染器实例上影响下一只正常狼。
 */
public class FrostwolfGeoRenderer extends GeoEntityRenderer<FrostwolfEntity> {

    public FrostwolfGeoRenderer(EntityRendererProvider.Context context) {
        super(context, new FrostwolfGeoModel());
        this.shadowRadius = 0.7F;
        this.scaleWidth = 1.0F;
        this.scaleHeight = 1.0F;
    }

    public void setRenderScale(float width, float height) {
        this.scaleWidth = width;
        this.scaleHeight = height;
    }

    @Override
    public void render(FrostwolfEntity entity, float entityYaw, float partialTick, PoseStack poseStack,
                       MultiBufferSource bufferSource, int packedLight) {
        float scale = entity.getRenderScale();
        if (scale != 1.0F) {
            float oldWidth = this.scaleWidth;
            float oldHeight = this.scaleHeight;
            this.scaleWidth = oldWidth * scale;
            this.scaleHeight = oldHeight * scale;
            try {
                super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);
            } finally {
                this.scaleWidth = oldWidth;
                this.scaleHeight = oldHeight;
            }
            return;
        }
        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);
    }

    @Override
    public boolean shouldRender(FrostwolfEntity entity,
                                net.minecraft.client.renderer.culling.Frustum frustum,
                                double x, double y, double z) {
        if (entity.isRemoved() || !entity.isAlive()) {
            return false;
        }
        // 合体态收在玩家身上时，本体不能再画第二只（玩家那边画的是同一套模型）
        if (entity.isParked() || entity.isInvisible()) {
            return false;
        }
        return super.shouldRender(entity, frustum, x, y, z);
    }
}
