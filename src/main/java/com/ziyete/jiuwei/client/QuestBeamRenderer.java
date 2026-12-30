package com.ziyete.jiuwei.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.block.QuestBeamBlockEntity;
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
 * 任务点光柱：方块实体渲染器里画一根竖柱，跟原版信标光柱同一个思路
 * （原版 BeaconRenderer 也是叠两圈竖直面 + 信标贴图 + 朝上渐变）。
 *
 * 方块本体隐形、挖不动、没有掉落，玩家看到的只有这根光。
 * 用 entityTranslucent（不受光照影响、双面可见）+ 信标贴图，任何角度看都是一根发光的柱子。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class QuestBeamRenderer implements BlockEntityRenderer<QuestBeamBlockEntity> {

    private static final ResourceLocation BEAM_TEXTURE =
            new ResourceLocation("textures/entity/beacon_beam.png");

    public QuestBeamRenderer(BlockEntityRendererProvider.Context context) {
    }

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(JiuweiMod.QUEST_BEAM_BE.get(), QuestBeamRenderer::new);
    }

    @Override
    public void render(QuestBeamBlockEntity be, float partialTick, PoseStack pose,
                       MultiBufferSource buffer, int packedLight, int packedOverlay) {
        int color = be.getColor();
        float r = ((color >> 16) & 0xFF) / 255.0F;
        float g = ((color >> 8) & 0xFF) / 255.0F;
        float b = (color & 0xFF) / 255.0F;

        int height = Math.max(32, be.getHeight());
        VertexConsumer vc = buffer.getBuffer(RenderType.entityTranslucent(BEAM_TEXTURE));
        Matrix4f m = pose.last().pose();

        // 外圈宽柱（明显可见）+ 内圈亮芯（像原版那层白心）
        beam(vc, m, 1.05F, 0.0F, (float) height, r, g, b, 0.75F);
        beam(vc, m, 0.30F, 0.0F, (float) height, 1.0F, 1.0F, 1.0F, 0.45F);
    }

    /** 四面围成一圈的竖柱，v 从 0 到 1 铺满整根柱子，越往上越淡 */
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
        // NEW_ENTITY 格式要求的字段全给齐：位置 / 颜色 / uv / overlay / 光照 / normal
        vc.vertex(m, ax, y0, az).color(r, g, b, a).uv(0.0F, 0.0F)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(LightTexture.FULL_BRIGHT).normal(0.0F, 0.0F, 1.0F).endVertex();
        vc.vertex(m, bx, y0, bz).color(r, g, b, a).uv(1.0F, 0.0F)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(LightTexture.FULL_BRIGHT).normal(0.0F, 0.0F, 1.0F).endVertex();
        vc.vertex(m, bx, y1, bz).color(r, g, b, a).uv(1.0F, 0.0F)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(LightTexture.FULL_BRIGHT).normal(0.0F, 0.0F, 1.0F).endVertex();
        vc.vertex(m, ax, y1, az).color(r, g, b, a).uv(0.0F, 0.0F)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(LightTexture.FULL_BRIGHT).normal(0.0F, 0.0F, 1.0F).endVertex();
    }

    @Override
    public int getViewDistance() {
        return 512;
    }
}


