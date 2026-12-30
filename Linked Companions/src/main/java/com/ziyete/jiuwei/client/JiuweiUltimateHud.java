package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 终极技能的 10 秒读秒横幅（仿 COD 核弹预警）：
 * 顶部一条深红/黑斜纹警示带 + 两侧三角警示符 + 大红字标题 + 下方白色倒计时 "0:09.5"。
 *
 * 全部用 GuiGraphics 现画，不依赖任何外部贴图。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class JiuweiUltimateHud {

    /** 横幅基准尺寸（再按屏幕宽度收一下） */
    private static final int BAR_W = 460;
    private static final int BAR_H = 62;

    private static final int BLACK = 0xF00A0A0A;
    private static final int RED = 0xE6C0121A;
    private static final int RED_BRIGHT = 0xFFFF3B30;
    private static final int RED_DEEP = 0xFF8C0E14;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int PURPLE = 0xFFB36CFF;
    private static final int YELLOW = 0xFFFFC53D;

    private JiuweiUltimateHud() {}

    @SubscribeEvent
    public static void register(RegisterGuiOverlaysEvent event) {
        event.registerAboveAll("jiuwei_ultimate", JiuweiUltimateHud::render);
    }

    private static void render(ForgeGui gui, GuiGraphics g, float partialTick, int width, int height) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.level == null) {
            return;
        }
        // 落地瞬间的全屏闪光：核弹偏白红、巨化偏紫白，按剩余 tick 淡出
        int boom = JiuweiClientState.boomTicks();
        if (boom > 0) {
            float k = boom / 45.0F;
            int boomKind = JiuweiClientState.boomKind();
            int alpha = (int) (Math.min(1.0F, k) * 190.0F);
            int color = boomKind == 1 ? 0xFFFFE0D2 : 0xFFE9D9FF;
            g.fill(0, 0, width, height, (alpha << 24) | (color & 0xFFFFFF));
        }
        int kind = JiuweiClientState.ultimateKind();
        int ticks = JiuweiClientState.ultimateTicks();
        if (kind < 0 || ticks <= 0) {
            return;
        }

        Font font = mc.font;
        int w = Math.min(BAR_W, width - 80);
        int h = BAR_H;
        int x = (width - w) / 2;
        int y = 14;

        // 闪烁：每 0.5 秒亮/暗一次
        boolean bright = (mc.level.getGameTime() / 10) % 2 == 0;

        // 底：黑 + 红色斜纹
        g.fill(x, y, x + w, y + h, BLACK);
        stripes(g, x, y, w, h, bright ? RED : RED_DEEP);

        // 上下细边
        g.fill(x, y, x + w, y + 1, RED_BRIGHT);
        g.fill(x, y + h - 1, x + w, y + h, RED_BRIGHT);

        // 左右两块内凹面板（让标题读得清）
        int padX = 46;
        g.fill(x + padX, y + 4, x + w - padX, y + h - 16, 0xC4000000);

        // 两侧三角警示符
        triangle(g, x + 18, y + h / 2, 20, bright ? YELLOW : RED_BRIGHT);
        triangle(g, x + w - 18, y + h / 2, 20, bright ? YELLOW : RED_BRIGHT);

        // 标题
        String title = kind == 1 ? "核战预警  核弹来袭" : "究极巨化  天罚降临";
        int titleColor = kind == 1 ? RED_BRIGHT : PURPLE;
        float titleScale = 2.0F;
        int titleW = (int) (font.width(title) * titleScale);
        drawScaled(g, font, title, (width - titleW) / 2, y + 9, titleScale, titleColor, true);

        // 倒计时 "0:09.5"
        String timer = timerText(ticks);
        float timerScale = 1.6F;
        int timerW = (int) (font.width(timer) * timerScale);
        drawScaled(g, font, timer, (width - timerW) / 2, y + 33, timerScale, WHITE, true);

        // 底部进度条（10 秒走完）
        int barY = y + h - 9;
        int barX1 = x + padX;
        int barX2 = x + w - padX;
        g.fill(barX1, barY, barX2, barY + 3, 0xB3000000);
        int filled = (int) ((barX2 - barX1) * (ticks / (float) com.ziyete.jiuwei.link.Ultimate.COUNTDOWN_TICKS));
        g.fill(barX1, barY, barX1 + Math.max(0, Math.min(barX2 - barX1, filled)), barY + 3,
                kind == 1 ? RED_BRIGHT : PURPLE);
    }

    /** 剩余 tick -> "0:09.5" */
    public static String timerText(int ticks) {
        double total = Math.max(0, ticks) / 20.0D;
        int minutes = (int) (total / 60.0D);
        double seconds = total - minutes * 60.0D;
        return String.format("%d:%04.1f", minutes, seconds);
    }

    /** 斜条纹：每行画若干小段，堆出 45° 的斜纹 */
    private static void stripes(GuiGraphics g, int x, int y, int w, int h, int color) {
        int step = 18;          // 条纹间距
        int widthSeg = 9;       // 条纹宽度
        int slope = 12;         // 每行横向偏移（斜度）
        int rowStep = 2;        // 每 2 像素画一行，省绘制次数
        for (int row = 0; row < h; row += rowStep) {
            int shift = (row * slope) / h;      // 行内偏移
            for (int sx = -step; sx < w + step; sx += step) {
                int x1 = x + sx + shift;
                int x2 = x1 + widthSeg;
                int cx1 = Math.max(x, x1);
                int cx2 = Math.min(x + w, x2);
                if (cx2 > cx1) {
                    g.fill(cx1, y + row, cx2, y + row + rowStep, color);
                }
            }
        }
    }

    /** 三角警示符（实心，居中在 (cx, cy)，边长 size） */
    private static void triangle(GuiGraphics g, int cx, int cy, int size, int color) {
        int half = size / 2;
        int top = cy - half;
        int rows = size;
        for (int i = 0; i < rows; i++) {
            int halfW = (i * half) / rows;
            g.fill(cx - halfW, top + i, cx + halfW + 1, top + i + 1, color);
        }
        // 中间挖个感叹号（深色小竖条）
        g.fill(cx - 1, top + half / 2, cx + 1, top + size - 6, 0xFF2A0508);
        g.fill(cx - 1, top + size - 4, cx + 1, top + size - 2, 0xFF2A0508);
    }

    private static void drawScaled(GuiGraphics g, Font font, String text, int x, int y,
                                   float scale, int color, boolean shadow) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0.0F);
        g.pose().scale(scale, scale, 1.0F);
        g.drawString(font, text, 0, 0, color, shadow);
        g.pose().popPose();
    }
}
