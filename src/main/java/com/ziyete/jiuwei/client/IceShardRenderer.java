package com.ziyete.jiuwei.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.ziyete.jiuwei.entity.IceShardEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * 冰弹渲染：贴一个旋转的冰块道具，配合实体的雪花粒子。
 */
public class IceShardRenderer extends EntityRenderer<IceShardEntity> {

    private static final ResourceLocation TEX =
            new ResourceLocation("minecraft", "textures/item/ice.png");

    private final net.minecraft.client.renderer.entity.ItemRenderer itemRenderer;
    private final ItemStack stack = new ItemStack(Items.ICE);

    public IceShardRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.itemRenderer = context.getItemRenderer();
        this.shadowRadius = 0.1F;
    }

    @Override
    public void render(IceShardEntity entity, float entityYaw, float partialTick, PoseStack pose,
                       MultiBufferSource buffer, int packedLight) {
        pose.pushPose();
        pose.translate(0.0D, 0.12D, 0.0D);
        float spin = (entity.tickCount + partialTick) * 24.0F;
        pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees(spin));
        float s = 0.55F * entity.getScale();
        pose.scale(s, s, s);
        this.itemRenderer.renderStatic(this.stack, ItemDisplayContext.GROUND, packedLight,
                OverlayTexture.NO_OVERLAY, pose, buffer, entity.level(), entity.getId());
        pose.popPose();
        super.render(entity, entityYaw, partialTick, pose, buffer, packedLight);
    }

    @Override
    public ResourceLocation getTextureLocation(IceShardEntity entity) {
        return TEX;
    }
}
