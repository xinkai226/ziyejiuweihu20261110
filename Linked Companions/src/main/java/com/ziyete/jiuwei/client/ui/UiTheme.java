package com.ziyete.jiuwei.client.ui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/**
 * 九尾系列界面的统一视觉：深紫底 + 淡紫描边 + 暖金点缀。
 * 全部用程序绘制，不依赖额外贴图，后续换美术只改这里的颜色和框线。
 */
public final class UiTheme {

    public static final int BG = 0xF20A0614;
    public static final int PANEL = 0xF0180F2A;
    public static final int PANEL_HI = 0xF0241740;
    public static final int BORDER = 0xFF6D45A8;
    public static final int BORDER_SOFT = 0x80A07BD8;
    public static final int ACCENT = 0xFFC9A0FF;
    public static final int GOLD = 0xFFFFD98A;
    public static final int TEXT = 0xFFEDE4FF;
    public static final int MUTED = 0xFF9C8FB8;
    public static final int OK = 0xFF8BE0A4;
    public static final int DANGER = 0xFFFF8A9B;

    private UiTheme() {}

    /** 主背景板 */
    public static void panel(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, BG);
        // 顶部淡紫内膜
        g.fillGradient(x + 1, y + 1, x + w - 1, y + 34, 0x332A1B4A, 0x00000000);
        // 边线
        g.fill(x, y, x + w, y + 1, BORDER);
        g.fill(x, y + h - 1, x + w, y + h, 0xFF3A2560);
        g.fill(x, y, x + 1, y + h, 0xFF3A2560);
        g.fill(x + w - 1, y, x + w, y + h, 0xFF3A2560);
        // 顶部高光
        g.fill(x + 2, y + 1, x + w - 2, y + 2, 0x66E8D8FF);
        // 四角金点
        g.fill(x, y, x + 2, y + 2, GOLD);
        g.fill(x + w - 2, y, x + w, y + 2, GOLD);
        g.fill(x, y + h - 2, x + 2, y + h, GOLD);
        g.fill(x + w - 2, y + h - 2, x + w, y + h, GOLD);
    }

    /** 内容分区 */
    public static void card(GuiGraphics g, int x, int y, int w, int h, boolean highlight) {
        g.fill(x, y, x + w, y + h, highlight ? PANEL_HI : PANEL);
        int line = highlight ? GOLD : BORDER_SOFT;
        g.fill(x, y, x + w, y + 1, line);
        g.fill(x, y + h - 1, x + w, y + h, line);
        g.fill(x, y, x + 1, y + h, line);
        g.fill(x + w - 1, y, x + w, y + h, line);
    }

    public static void button(GuiGraphics g, Font font, int x, int y, int w, int h,
                              String label, boolean hover, boolean enabled) {
        int fill = !enabled ? 0xFF1B1327 : (hover ? 0xFF3A2360 : 0xFF2A1A45);
        g.fill(x, y, x + w, y + h, fill);
        int line = !enabled ? 0xFF2E2640 : (hover ? GOLD : BORDER);
        g.fill(x, y, x + w, y + 1, line);
        g.fill(x, y + h - 1, x + w, y + h, line);
        g.fill(x, y, x + 1, y + h, line);
        g.fill(x + w - 1, y, x + w, y + h, line);
        int color = !enabled ? 0xFF6B6080 : (hover ? GOLD : TEXT);
        g.drawCenteredString(font, label, x + w / 2, y + (h - 8) / 2 + 1, color);
    }

    /** 页签按钮 */
    public static void tab(GuiGraphics g, Font font, int x, int y, int w, int h,
                           String label, boolean selected, boolean hover) {
        int fill = selected ? 0xFF35215C : (hover ? 0xFF241737 : 0x66181027);
        g.fill(x, y, x + w, y + h, fill);
        if (selected) {
            g.fill(x, y, x + 2, y + h, GOLD);
        }
        g.fill(x, y + h - 1, x + w, y + h, selected ? BORDER : 0x334B3A6E);
        g.drawString(font, label, x + 8, y + (h - 8) / 2, selected ? GOLD : MUTED);
    }

    /** 小圆点 / 胶囊标签 */
    public static void chip(GuiGraphics g, Font font, int x, int y, String label, int color) {
        int w = font.width(label) + 10;
        g.fill(x, y, x + w, y + 12, 0x66200F38);
        g.fill(x, y, x + w, y + 1, color);
        g.drawString(font, label, x + 5, y + 2, color);
    }

    public static void label(GuiGraphics g, Font font, String text, int x, int y, int color) {
        g.drawString(font, text, x, y, color, false);
    }

    public static void right(GuiGraphics g, Font font, String text, int right, int y, int color) {
        g.drawString(font, text, right - font.width(text), y, color, false);
    }

    /** 物品格 */
    public static void slot(GuiGraphics g, int x, int y, int size, boolean selected, boolean hover) {
        g.fill(x, y, x + size, y + size, 0xFF130C22);
        int line = selected ? GOLD : (hover ? ACCENT : 0xFF443064);
        g.fill(x, y, x + size, y + 1, line);
        g.fill(x, y + size - 1, x + size, y + size, line);
        g.fill(x, y, x + 1, y + size, line);
        g.fill(x + size - 1, y, x + size, y + size, line);
    }

    /** 进度条（等级 / 熟练度） */
    public static void bar(GuiGraphics g, int x, int y, int w, int h, float ratio, int color) {
        g.fill(x, y, x + w, y + h, 0xFF1A1230);
        int fillW = Math.max(0, Math.min(w, (int) (w * ratio)));
        if (fillW > 0) {
            g.fillGradient(x, y, x + fillW, y + h, color, (color & 0x00FFFFFF) | 0x66000000);
        }
        g.fill(x, y, x + w, y + 1, 0x553A2A5C);
    }
}
