package com.ziyete.jiuwei.client.ui;

import com.mojang.logging.LogUtils;
import com.ziyete.jiuwei.client.GuiScale;
import com.ziyete.jiuwei.compat.KillstreakCompat;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.List;

/**
 * 额外连杀（空投奖励）轮盘，我们自己的界面。
 *
 * <p>为什么不用它那张：它的 {@code BonusWheelScreen.open()} 有两个硬前置 ——
 * 当前不能有别的界面、并且必须正按住键；它的 tick 里一旦松手就 release() 提交并关闭。
 * 所以从我们的轮盘点进去它永远开不起来。这里我们自己画一张：
 * <ul>
 *   <li>选项直接用它自己的 {@code BonusSelection.choices(queue)} 解析，槽位号 / 件数 / 名字都从它来；</li>
 *   <li>点中一项时发它自己的 {@code UseKillstreakPayload(slot)}，和它那颗按钮走同一条包；</li>
 *   <li>不判断有没有按住键，打开后可以慢慢挑，Esc 走人。</li>
 * </ul>
 */
@OnlyIn(Dist.CLIENT)
public final class BonusWheelScreen extends Screen {

    private static final int CARD_W = 84;
    private static final int CARD_H = 66;
    private static final int ICON = 28;
    private static final int RING = 104;
    private static final int MAX_SHOWN = 12;

    private List<KillstreakCompat.BonusPick> picks;
    private int hover = -1;
    private String status = "";

    public BonusWheelScreen() {
        super(Component.literal("额外连杀"));
        this.picks = KillstreakCompat.bonusPicks();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void init() {
        this.picks = KillstreakCompat.bonusPicks();
        super.init();
    }

    private int cx() {
        return this.width / 2;
    }

    private int cy() {
        return this.height / 2;
    }

    private int shown() {
        return Math.min(this.picks.size(), MAX_SHOWN);
    }

    private int[] center(int index) {
        int n = shown();
        if (n <= 1) {
            return new int[]{cx(), cy() - RING};
        }
        double angle = -Math.PI / 2 + index * (2 * Math.PI / n);
        return new int[]{
                cx() + (int) Math.round(Math.cos(angle) * RING),
                cy() + (int) Math.round(Math.sin(angle) * RING)
        };
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, this.width, this.height, 0x99000000);
        int cx = cx();
        int cy = cy();

        g.drawCenteredString(this.font, "额外连杀 · 空投奖励", cx, cy - RING - 62, UiTheme.ACCENT);

        if (this.picks.isEmpty()) {
            g.drawCenteredString(this.font, "队列是空的", cx, cy - 10, UiTheme.TEXT);
            g.drawCenteredString(this.font, "空投奖励到手后才会出现在这里", cx, cy + 8, UiTheme.MUTED);
            g.drawCenteredString(this.font, "Esc 关闭", cx, cy + 30, UiTheme.MUTED);
            super.render(g, mouseX, mouseY, partialTick);
            return;
        }

        for (int i = 0; i < shown(); i++) {
            int[] c = center(i);
            drawCard(g, c[0], c[1], this.picks.get(i), mouseX, mouseY);
        }

        if (hover >= 0 && hover < shown()) {
            KillstreakCompat.BonusPick p = this.picks.get(hover);
            g.drawCenteredString(this.font, p.name, cx, cy - 16, UiTheme.GOLD);
            g.drawCenteredString(this.font, "×" + p.count + " · 左键使用", cx, cy + 2, UiTheme.TEXT);
        } else {
            g.drawCenteredString(this.font, "移上去左键点一下就能用", cx, cy - 8, UiTheme.MUTED);
        }
        g.drawCenteredString(this.font, "Esc 取消", cx, cy - RING - 46, UiTheme.MUTED);
        if (!status.isEmpty()) {
            g.drawCenteredString(this.font, status, cx, cy + RING + 52, UiTheme.GOLD);
        }
        super.render(g, mouseX, mouseY, partialTick);
    }

    private void drawCard(GuiGraphics g, int x, int y, KillstreakCompat.BonusPick p, int mouseX, int mouseY) {
        int left = x - CARD_W / 2;
        int top = y - CARD_H / 2;
        boolean hovered = inside(mouseX, mouseY, left, top, CARD_W, CARD_H);
        if (hovered) {
            hover = this.picks.indexOf(p);
        }
        int edge = hovered ? UiTheme.GOLD : UiTheme.BORDER_SOFT;
        g.fill(left, top, left + CARD_W, top + CARD_H, hovered ? UiTheme.PANEL_HI : UiTheme.PANEL);
        g.fill(left, top, left + CARD_W, top + 1, edge);
        g.fill(left, top + CARD_H - 1, left + CARD_W, top + CARD_H, edge);
        g.fill(left, top, left + 1, top + CARD_H, edge);
        g.fill(left + CARD_W - 1, top, left + CARD_W, top + CARD_H, edge);

        int iconX = left + (CARD_W - ICON) / 2;
        int iconY = top + 6;
        drawIcon(g, p.id, iconX, iconY, ICON);

        if (p.count > 1) {
            String cnt = "×" + p.count;
            g.drawString(this.font, cnt, left + CARD_W - 4 - this.font.width(cnt), iconY + ICON - 8,
                    UiTheme.GOLD, true);
        }

        String name = p.name;
        if (this.font.width(name) > CARD_W - 6) {
            name = this.font.plainSubstrByWidth(name, CARD_W - 10) + "…";
        }
        g.drawCenteredString(this.font, name, x, top + CARD_H - 16, UiTheme.TEXT);
    }

    private void drawIcon(GuiGraphics g, String id, int x, int y, int size) {
        String stem = KillstreakCompat.iconStem(id);
        if (stem.isEmpty()) {
            g.fill(x, y, x + size, y + size, 0x40FFFFFF);
            return;
        }
        ResourceLocation tex = new ResourceLocation("killstreakcod",
                "textures/gui/mwii/hud_icon_killstreak_" + stem + ".png");
        GuiScale.blit(g, tex, x, y, size, size, 0F, 0F, 256, 256, 256, 256);
    }

    private static boolean inside(double mx, double my, int left, int top, int w, int h) {
        return mx >= left && mx < left + w && my >= top && my < top + h;
    }

    @Override
    public void mouseMoved(double mx, double my) {
        hover = -1;
        for (int i = 0; i < shown(); i++) {
            int[] c = center(i);
            if (inside(mx, my, c[0] - CARD_W / 2, c[1] - CARD_H / 2, CARD_W, CARD_H)) {
                hover = i;
                break;
            }
        }
        super.mouseMoved(mx, my);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        mouseMoved(mx, my);
        if (button == 0 && hover >= 0 && hover < shown()) {
            KillstreakCompat.BonusPick p = this.picks.get(hover);
            if (KillstreakCompat.useBonus(p.slot)) {
                LogUtils.getLogger().info("[额外连杀] 使用 {}（槽位 {}，×{}）", p.id, p.slot, p.count);
                this.onClose();
            } else {
                status = "发送失败：连杀接口不可用";
            }
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }
}
