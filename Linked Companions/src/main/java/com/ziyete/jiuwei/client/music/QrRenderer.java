package com.ziyete.jiuwei.client.music;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import net.minecraft.client.gui.GuiGraphics;

import java.util.EnumMap;
import java.util.Map;

/** 用 zxing 生成二维码，然后用 GuiGraphics.fill 一格一格画出来（不依赖贴图）。 */
public final class QrRenderer {

    private QrRenderer() {}

    /**
     * @param size 期望的边长（像素，GUI 坐标）；实际按模块数向下取整，保证每格等宽。
     * @return 实际画出的边长；内容为空或失败返回 0
     */
    public static int draw(GuiGraphics g, int x, int y, int size, String text) {
        if (text == null || text.isEmpty()) return 0;
        try {
            Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
            hints.put(EncodeHintType.CHARACTER_SET, "UTF-8");
            hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
            hints.put(EncodeHintType.MARGIN, 1);
            BitMatrix m = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints);
            int dim = m.getWidth();
            if (dim <= 0 || dim > 200) return 0;
            int px = Math.max(1, size / dim);
            int real = px * dim;

            // 白底，保证深色界面里也能扫
            g.fill(x - 2, y - 2, x + real + 2, y + real + 2, 0xFFF2F2F2);
            for (int my = 0; my < dim; my++) {
                for (int mx = 0; mx < dim; mx++) {
                    if (m.get(mx, my)) {
                        g.fill(x + mx * px, y + my * px, x + (mx + 1) * px, y + (my + 1) * px, 0xFF101010);
                    }
                }
            }
            return real;
        } catch (Exception e) {
            return 0;
        }
    }
}
