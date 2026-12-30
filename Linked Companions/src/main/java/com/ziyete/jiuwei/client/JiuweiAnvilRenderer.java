package com.ziyete.jiuwei.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.block.JiuweiAnvilBlockEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 九尾铁砧的发光描边：
 * 用两条线框叠出来——外层淡紫（细，稍微外扩），内层亮金（贴着方块边），
 * RenderType.lines 不吃光照，看起来就是自发光的一圈轮廓。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class JiuweiAnvilRenderer implements BlockEntityRenderer<JiuweiAnvilBlockEntity> {

    private static final int OUTER_COLOR = 0x66C9A0FF; // 淡紫、半透明
    private static final int INNER_COLOR = 0xFFFFD98A; // 暖金

    public JiuweiAnvilRenderer(BlockEntityRendererProvider.Context context) {
    }

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(JiuweiMod.JIUWEI_ANVIL_BE.get(), JiuweiAnvilRenderer::new);
    }

    @Override
    public void render(JiuweiAnvilBlockEntity be, float partialTick, PoseStack pose,
                       MultiBufferSource buffer, int packedLight, int packedOverlay) {
        VertexConsumer vc = buffer.getBuffer(RenderType.lines());
        // 外层：外扩一点点，淡紫
        box(pose, vc, -0.012F, 1.012F, OUTER_COLOR);
        // 内层：贴着方块边，亮金
        box(pose, vc, 0.002F, 0.998F, INNER_COLOR);
    }

    /** 画一个立方体线框（12 条边） */
    private static void box(PoseStack pose, VertexConsumer vc, float from, float to, int color) {
        int r = (color >> 16) & 0xFF;
        int g = (color >> 8) & 0xFF;
        int b = color & 0xFF;
        int a = (color >>> 24) & 0xFF;

        // 下面 4 条
        line(pose, vc, r, g, b, a, from, from, from, to, from, from);
        line(pose, vc, r, g, b, a, to, from, from, to, from, to);
        line(pose, vc, r, g, b, a, to, from, to, from, from, to);
        line(pose, vc, r, g, b, a, from, from, to, from, from, from);
        // 上面 4 条
        line(pose, vc, r, g, b, a, from, to, from, to, to, from);
        line(pose, vc, r, g, b, a, to, to, from, to, to, to);
        line(pose, vc, r, g, b, a, to, to, to, from, to, to);
        line(pose, vc, r, g, b, a, from, to, to, from, to, from);
        // 竖着 4 条
        line(pose, vc, r, g, b, a, from, from, from, from, to, from);
        line(pose, vc, r, g, b, a, to, from, from, to, to, from);
        line(pose, vc, r, g, b, a, to, from, to, to, to, to);
        line(pose, vc, r, g, b, a, from, from, to, from, to, to);
    }

    private static void line(PoseStack pose, VertexConsumer vc, int r, int g, int b, int a,
                             float x1, float y1, float z1, float x2, float y2, float z2) {
        float nx = x2 - x1;
        float ny = y2 - y1;
        float nz = z2 - z1;
        float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (len <= 0.0F) {
            len = 1.0F;
        }
        nx /= len;
        ny /= len;
        nz /= len;
        vc.vertex(pose.last().pose(), x1, y1, z1).color(r, g, b, a).normal(pose.last().normal(), nx, ny, nz).endVertex();
        vc.vertex(pose.last().pose(), x2, y2, z2).color(r, g, b, a).normal(pose.last().normal(), nx, ny, nz).endVertex();
    }
}
