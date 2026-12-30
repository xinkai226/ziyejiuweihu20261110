package com.ziyete.jiuwei.client.compat;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * 装完必弹的完成页。
 * 单独一个 Screen：自带整屏不透明底板，不跟兼容列表抢绘制层级，文字和按钮一定看得清。
 */
public class CompatDoneScreen extends Screen {

    private static final int C_DIM = 0xF0101010;
    private static final int C_PANEL = 0xFF181818;
    private static final int C_EDGE = 0xFF6AA84F;
    private static final int C_TITLE = 0xFF7CFF9B;
    private static final int C_TEXT = 0xFFF4F4F4;
    private static final int C_DIMTEXT = 0xFF9A9A9A;
    private static final int C_WARN = 0xFFD2A85C;

    private final int saved;
    private final int pending;

    private int px;
    private int py;
    private int pw;
    private int ph;

    public CompatDoneScreen(int saved, int pending) {
        super(Component.literal("模组已安装完成"));
        this.saved = saved;
        this.pending = pending;
    }

    @Override
    protected void init() {
        pw = Math.min(360, this.width - 40);
        ph = 148;
        px = (this.width - pw) / 2;
        py = (this.height - ph) / 2;

        int by = py + ph - 32;
        this.addRenderableWidget(Button.builder(Component.literal("稍后再说"), b -> backToList())
                .bounds(px + 14, by, 110, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal("立即重启游戏"), b -> CompatQuit.quitToLauncher())
                .bounds(px + pw - 14 - 124, by, 124, 20).build());
    }

    private void backToList() {
        CompatScreen.doneHandled = true;   // 回列表别再弹一次
        if (this.minecraft != null) {
            this.minecraft.setScreen(new CompatScreen());
        }
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partialTick) {
        g.fill(0, 0, this.width, this.height, C_DIM);
        g.fill(px - 2, py - 2, px + pw + 2, py + ph + 2, 0xFF000000);
        g.fill(px, py, px + pw, py + ph, C_PANEL);
        g.fill(px, py, px + pw, py + 2, C_EDGE);
        g.fill(px, py + ph - 2, px + pw, py + ph, 0xFF4A4A4A);

        g.drawString(this.font, "模组已安装完成", px + 14, py + 12, C_TITLE, true);
        String l1 = "共 " + saved + " 项已写入 mods/，重启游戏后才会加载。";
        g.drawString(this.font, trim(l1, pw - 28), px + 14, py + 32, C_TEXT, false);
        if (pending > 0) {
            String l2 = "另有 " + pending + " 项没有直链，需去官网手动下载后放进 mods/。";
            g.drawString(this.font, trim(l2, pw - 28), px + 14, py + 46, C_WARN, false);
        }
        String l3 = "点『立即重启游戏』= 正常存档并退出；启动器还在，再点启动就生效。";
        g.drawString(this.font, trim(l3, pw - 28), px + 14, py + (pending > 0 ? 62 : 50), C_DIMTEXT, false);

        super.render(g, mx, my, partialTick);   // 画按钮
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        backToList();
    }

    private String trim(String s, int maxWidth) {
        if (s == null || maxWidth <= 0) {
            return "";
        }
        if (this.font.width(s) <= maxWidth) {
            return s;
        }
        String cut = this.font.plainSubstrByWidth(s, Math.max(0, maxWidth - this.font.width("…")));
        return cut + "…";
    }
}