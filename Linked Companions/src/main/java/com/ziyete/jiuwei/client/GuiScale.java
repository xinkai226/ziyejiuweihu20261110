package com.ziyete.jiuwei.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/**
 * 图标等比缩放绘制的统一入口。
 *
 * <p>原版 {@code GuiGraphics.blit} 在"目标尺寸 ≠ 裁剪源尺寸"时会触发
 * {@code GL_INVALID_OPERATION: Source and destination dimensions must be identical
 * with the current filtering modes}（GUI 图层用的是 NEAREST + 无 mipmap 的过滤组合）。
 * 之前 HUD 里 128→22 的头像、32→20 的技能图标、256→size 的轮盘图都是这个写法，
 * 每帧刷出十几条 GL 错误，开着 GL debug 输出时每条都要走驱动同步 + 写日志，是肉眼可见的掉帧源。
 *
 * <p>本类改成"先 scale 到目标大小，再按 1:1 尺寸 blit"，源与目标尺寸始终相等，不再报错。
 */
public final class GuiScale {

    private GuiScale() {}

    /**
     * @param dstW/dstH 屏幕上要画多大
     * @param u/v       图集里裁剪起点（像素）
     * @param srcW/srcH 图集里裁剪尺寸（像素）
     * @param texW/texH 整张贴图尺寸（像素）
     */
    public static void blit(GuiGraphics g, ResourceLocation tex, int x, int y,
                            int dstW, int dstH, int u, int v,
                            int srcW, int srcH, int texW, int texH) {
        if (dstW == srcW && dstH == srcH) {
            g.blit(tex, x, y, u, v, srcW, srcH, texW, texH);
            return;
        }
        g.pose().pushPose();
        g.pose().translate((float) x, (float) y, 0.0F);
        g.pose().scale(dstW / (float) srcW, dstH / (float) srcH, 1.0F);
        g.blit(tex, 0, 0, u, v, srcW, srcH, texW, texH);
        g.pose().popPose();
    }

    /** 浮点 uv 版本（轮盘那类整图绘制用） */
    public static void blit(GuiGraphics g, ResourceLocation tex, int x, int y,
                            int dstW, int dstH, float u, float v,
                            int srcW, int srcH, int texW, int texH) {
        if (dstW == srcW && dstH == srcH) {
            g.blit(tex, x, y, u, v, srcW, srcH, texW, texH);
            return;
        }
        g.pose().pushPose();
        g.pose().translate((float) x, (float) y, 0.0F);
        g.pose().scale(dstW / (float) srcW, dstH / (float) srcH, 1.0F);
        g.blit(tex, 0, 0, u, v, srcW, srcH, texW, texH);
        g.pose().popPose();
    }
}
