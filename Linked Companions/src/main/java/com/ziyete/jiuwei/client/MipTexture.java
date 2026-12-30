package com.ziyete.jiuwei.client;

import com.mojang.blaze3d.platform.GlStateManager;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.system.MemoryUtil;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.IntBuffer;
import java.util.Optional;

/**
 * 自建 mipmap 贴图（0.6.21）。
 *
 * 为什么需要它：霜风狼全身是几千条 1~2 texel 宽的毛片，原版 entityCutout 默认不带 mipmap，
 * 远景缩小采样等于随机抓 texel —— 抓到透明就整片被裁掉、抓到贴图边缘的奶油色就变成白点，
 * 于是远近都呈"白色碎点"。这里把 PNG 读进来，自己用 alpha 加权做 mip 链并一次性上传，
 * 再把 MIN_FILTER 设成 LINEAR_MIPMAP_LINEAR，让远处的毛片融成柔和一团。
 *
 * 上传格式说明：GL_RGBA + GL_UNSIGNED_BYTE 按内存字节序读 R,G,B,A，
 * 所以这里逐像素按 r,g,b,a 顺序写 ByteBuffer（不是 ImageIO 的 ARGB 整数序）。
 */
public class MipTexture extends AbstractTexture {
    /** 调试开关：-Djiuwei.frostwolf.nomip=true 时不建 mip 链（排查远景杂色块是否是 mip 层数据问题） */
    private static final boolean NO_MIP =
            Boolean.parseBoolean(System.getProperty("jiuwei.frostwolf.nomip", "false"));

    private final ResourceLocation source;
    /** 实际生成并上传的 mip 层数（含第 0 层） */
    public int levels = 1;
    /** 是否真的带 mipmap 上传成功 */
    public boolean mipped;

    public MipTexture(ResourceLocation source) {
        this.source = source;
    }

    @Override
    public void load(ResourceManager manager) throws IOException {
        Optional<Resource> res = manager.getResource(this.source);
        if (res.isEmpty()) {
            throw new IOException("找不到贴图 " + this.source);
        }
        BufferedImage img;
        try (InputStream in = res.get().open()) {
            img = ImageIO.read(in);
        }
        if (img == null) {
            throw new IOException("读不出图片 " + this.source);
        }
        int w = img.getWidth();
        int h = img.getHeight();
        int[] argb = img.getRGB(0, 0, w, h, null, 0, w);
        // 颜色外扩：这组贴图的透明像素是 RGB=0,0,0 的硬透明，
        // 双线性/三线性采样会把它们的黑色混进毛片 → 整只狼发暗褐。
        // 先让不透明像素的颜色往透明区扩散，透明区再带零 alpha，边缘就只剩柔和过渡而不发黑。
        bleed(argb, w, h, 8);

        int id = this.getId();
        GlStateManager._bindTexture(id);

        int level = 0;
        while (true) {
            texImage(level, w, h, argb);
            if (NO_MIP || (w <= 1 && h <= 1)) {
                break;
            }
            int nw = Math.max(1, w >> 1);
            int nh = Math.max(1, h >> 1);
            argb = down(argb, w, h, nw, nh);
            w = nw;
            h = nh;
            level++;
        }
        this.levels = level + 1;
        this.mipped = this.levels > 1;

        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_BASE_LEVEL, 0);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MAX_LEVEL, this.levels - 1);
        // 缩小用三线性（带 mipmap），放大用双线性 —— 与 Blockbench 视口一致
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER,
                this.mipped ? GL11.GL_LINEAR_MIPMAP_LINEAR : GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
    }

    /**
     * 原版 TextureStateShard 在每次 setupState 时都会调 setFilter(blur, mipmap)，
     * 而 entity_translucent 传的是 (false, false) —— 那会把我们刚设好的三线性采样又改回最近邻。
     * 这里直接把它拦下来：永远按"双线性放大 + 三线性缩小"设置。
     */
    @Override
    public void setFilter(boolean blur, boolean mipmap) {
        super.setFilter(true, this.mipped);
    }

    /** 单层上传：argb[] 是 ImageIO 的 0xAARRGGBB，packed 成 0xAABBGGRR 后内存字节序正好是 R,G,B,A */
    private static void texImage(int level, int w, int h, int[] argb) {
        IntBuffer buf = MemoryUtil.memAllocInt(w * h);
        try {
            for (int i = 0; i < w * h; i++) {
                int c = argb[i];
                buf.put((c & 0xFF00FF00) | ((c & 0xFF) << 16) | ((c >>> 16) & 0xFF));
            }
            buf.flip();
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, level, GL11.GL_RGBA, w, h, 0,
                    GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, buf);
        } finally {
            MemoryUtil.memFree(buf);
        }
    }

    /**
     * 颜色外扩（alpha flood）：把不透明像素的 RGB 一层层推进到透明像素里，
     * alpha 保持不变。这样双线性采样在毛片边缘只会把 alpha 渐变下来，
     * 不会把 (0,0,0) 混进颜色，狼身就不会发暗褐。
     */
    private static void bleed(int[] argb, int w, int h, int passes) {
        boolean[] known = new boolean[w * h];
        for (int i = 0; i < argb.length; i++) {
            known[i] = ((argb[i] >>> 24) & 255) > 0;
        }
        boolean any = true;
        for (int p = 0; p < passes && any; p++) {
            any = false;
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int i = y * w + x;
                    if (known[i]) {
                        continue;
                    }
                    int r = 0, g = 0, b = 0, n = 0;
                    for (int dy = -1; dy <= 1; dy++) {
                        int yy = y + dy;
                        if (yy < 0 || yy >= h) {
                            continue;
                        }
                        for (int dx = -1; dx <= 1; dx++) {
                            int xx = x + dx;
                            if (xx < 0 || xx >= w) {
                                continue;
                            }
                            int j = yy * w + xx;
                            if (!known[j]) {
                                continue;
                            }
                            int c = argb[j];
                            r += (c >>> 16) & 255;
                            g += (c >>> 8) & 255;
                            b += c & 255;
                            n++;
                        }
                    }
                    if (n > 0) {
                        int a = argb[i] & 0xFF000000;
                        argb[i] = a | ((r / n) << 16) | ((g / n) << 8) | (b / n);
                        known[i] = true;
                        any = true;
                    }
                }
            }
        }
    }

    /**
     * 2x2 平均降采样，颜色按 alpha 加权（避免透明区把毛色拉黑/拉白），alpha 取均值。
     */
    private static int[] down(int[] src, int sw, int sh, int dw, int dh) {
        int[] out = new int[dw * dh];
        for (int y = 0; y < dh; y++) {
            int y0 = Math.min(sh - 1, y * 2);
            int y1 = Math.min(sh - 1, y * 2 + 1);
            for (int x = 0; x < dw; x++) {
                int x0 = Math.min(sw - 1, x * 2);
                int x1 = Math.min(sw - 1, x * 2 + 1);
                int a = 0;
                int r = 0;
                int g = 0;
                int b = 0;
                int n = 0;
                for (int ty = 0; ty < 2; ty++) {
                    int yy = ty == 0 ? y0 : y1;
                    for (int tx = 0; tx < 2; tx++) {
                        int xx = tx == 0 ? x0 : x1;
                        int c = src[yy * sw + xx];
                        int ca = (c >>> 24) & 255;
                        a += ca;
                        r += ((c >>> 16) & 255) * ca;
                        g += ((c >>> 8) & 255) * ca;
                        b += (c & 255) * ca;
                        n++;
                    }
                }
                int oa = a / n;
                int or;
                int og;
                int ob;
                if (a > 0) {
                    or = Math.min(255, r / a);
                    og = Math.min(255, g / a);
                    ob = Math.min(255, b / a);
                } else {
                    or = 0;
                    og = 0;
                    ob = 0;
                }
                out[y * dw + x] = (oa << 24) | (or << 16) | (og << 8) | ob;
            }
        }
        return out;
    }
}
