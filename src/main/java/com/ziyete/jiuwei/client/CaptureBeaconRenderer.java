package com.ziyete.jiuwei.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import org.joml.Matrix4f;
import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.entity.CaptureBeacon;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 据点光柱：直接用原版信标的 beam 贴图 + beaconBeam 渲染层，
 * 画两片交叉的绿色竖直面，从 0 一直顶到 320 格高，隔山也能看见。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public class CaptureBeaconRenderer extends EntityRenderer<CaptureBeacon> {

    private static final ResourceLocation BEAM_TEXTURE =
            new ResourceLocation("textures/entity/beacon_beam.png");
    private static final float HEIGHT = 320.0F;
    private static final float WIDTH = 0.5F;

    public CaptureBeaconRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.shadowRadius = 0.0F;
    }

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(JiuweiMod.CAPTURE_BEACON.get(), CaptureBeaconRenderer::new);
    }

    @Override
    protected int getBlockLightLevel(CaptureBeacon entity, BlockPos pos) {
        return 15;
    }

    @Override
    public ResourceLocation getTextureLocation(CaptureBeacon entity) {
        return BEAM_TEXTURE;
    }

    @Override
    public boolean shouldRender(CaptureBeacon entity, net.minecraft.client.renderer.culling.Frustum frustum,
                                double camX, double camY, double camZ) {
        return true;
    }

    @Override
    public void render(CaptureBeacon entity, float yaw, float partialTick, PoseStack pose,
                       MultiBufferSource buffer, int packedLight) {
        VertexConsumer vc = buffer.getBuffer(RenderType.beaconBeam(BEAM_TEXTURE, false));
        Matrix4f m = pose.last().pose();
        // 两片交叉，保证从任何方向看都是一道光柱
        quad(m, vc, WIDTH, 0.0F);
        quad(m, vc, 0.0F, WIDTH);
    }

    private static void quad(Matrix4f m, VertexConsumer vc, float dx, float dz) {
        v(m, vc, -dx, 0.0F, -dz, 0.0F, 1.0F);
        v(m, vc, dx, 0.0F, dz, 1.0F, 1.0F);
        v(m, vc, dx, HEIGHT, dz, 1.0F, 0.0F);
        v(m, vc, -dx, HEIGHT, -dz, 0.0F, 0.0F);
    }

    private static void v(Matrix4f m, VertexConsumer vc, float x, float y, float z, float u, float v) {
        vc.vertex(m, x, y, z)
                .color(150, 255, 170, 255)
                .uv(u, v)
                .overlayCoords(OverlayTexture.NO_OVERLAY)
                .uv2(0xF000F0)
                .normal(0.0F, 1.0F, 0.0F)
                .endVertex();
    }
}



