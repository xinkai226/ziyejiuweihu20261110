package com.ziyete.jiuwei.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.block.RadiationBeaconBlockEntity;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

/**
 * 辐射信标的紫色光柱。
 *
 * 模型直接用原版信标，光柱照 QuestBeamRenderer 那套画法（叠两圈竖直面 + 原版光柱贴图），
 * 颜色固定 0x9A66D8，高度 256，露天放就能看很远。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class RadiationBeaconRenderer implements BlockEntityRenderer<RadiationBeaconBlockEntity> {

    private static final ResourceLocation BEAM_TEXTURE =
            new ResourceLocation("textures/entity/beacon_beam.png");
    /** 紫，0x9A66D8 */
    private static final int BEAM_COLOR = 0x9A66D8;
    private static final int BEAM_HEIGHT = 256;

    public RadiationBeaconRenderer(BlockEntityRendererProvider.Context context) {
    }

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(JiuweiMod.RADIATION_BEACON_BE.get(), RadiationBeaconRenderer::new);
    }

    @Override
    public void render(RadiationBeaconBlockEntity be, float partialTick, PoseStack pose,
                       MultiBufferSource buffer, int packedLight, int packedOverlay) {
        float r = ((BEAM_COLOR >> 16) & 0xFF) / 255.0F;
        float g = ((BEAM_COLOR >> 8) & 0xFF) / 255.0F;
        float b = (BEAM_COLOR & 0xFF) / 255.0F;

        VertexConsumer vc = buffer.getBuffer(RenderType.entityTranslucent(BEAM_TEXTURE));
        Matrix4f m = pose.last().pose();
        beam(vc, m, 1.05F, 0.0F, (float) BEAM_HEIGHT, r, g, b, 0.62F);
        beam(vc, m, 0.30F, 0.0F, (float) BEAM_HEIGHT, 1.0F, 1.0F, 1.0F, 0.38F);
    }

    private static void beam(VertexConsumer vc, Matrix4f m, float half,
                             float y0, float y1, float r, float g, float b, float alpha) {
        float x0 = 0.5F - half, x1 = 0.5F + half;
        float z0 = 0.5F - half, z1 = 0.5F + half;
        quad(vc, m, x0, z1, x1, z1, y0, y1, r, g, b, alpha);
        quad(vc, m, x1, z0, x0, z0, y0, y1, r, g, b, alpha);
        quad(vc, m, x1, z1, x1, z0, y0, y1, r, g, b, alpha);
        quad(vc, m, x0, z0, x0, z1, y0, y1, r, g, b, alpha);
    }

    private static void quad(VertexConsumer vc, Matrix4f m,
                             float ax, float az, float bx, float bz,
                             float y0, float y1, float r, float g, float b, float a) {
        vc.vertex(m, ax, y0, az).color(r, g, b, a).uv(0.0F, 1.0F)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(LightTexture.FULL_BRIGHT)
                .normal(0.0F, 0.0F, 1.0F).endVertex();
        vc.vertex(m, bx, y0, bz).color(r, g, b, a).uv(1.0F, 1.0F)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(LightTexture.FULL_BRIGHT)
                .normal(0.0F, 0.0F, 1.0F).endVertex();
        vc.vertex(m, bx, y1, bz).color(r, g, b, a).uv(1.0F, 0.0F)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(LightTexture.FULL_BRIGHT)
                .normal(0.0F, 0.0F, 1.0F).endVertex();
        vc.vertex(m, ax, y1, az).color(r, g, b, a).uv(0.0F, 0.0F)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(LightTexture.FULL_BRIGHT)
                .normal(0.0F, 0.0F, 1.0F).endVertex();
    }

    @Override
    public int getViewDistance() {
        return 512;
    }
}
