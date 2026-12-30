package com.ziyete.jiuwei.client.ui;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * 附魔书使用结果界面（每本书自己的 UI）：
 * 右键快速救援 / 快速挖掘 / 熔炼这类附魔书，直接用掉之后弹这张卡，
 * 上面写着"附给了谁、上了什么词条"，失败也在这张卡上说原因。
 */
public class QuickBookResultScreen extends Screen {

    private static final int W = 330;
    private static final int H = 110;

    private final String title;
    private final String target;
    private final String detail;
    private final boolean ok;

    private long shownAt;

    public QuickBookResultScreen(String title, String target, String detail, boolean ok) {
        super(Component.literal(title));
        this.title = title == null ? "" : title;
        this.target = target == null ? "" : target;
        this.detail = detail == null ? "" : detail;
        this.ok = ok;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (shownAt == 0L) {
            shownAt = System.currentTimeMillis();
        }
        g.fill(0, 0, this.width, this.height, 0xB3000000);
        int x = (this.width - W) / 2;
        int y = (this.height - H) / 2;
        UiTheme.panel(g, x, y, W, H);

        // 图标：附魔书
        UiTheme.slot(g, x + 10, y + 10, 26, false, false);
        g.renderItem(new ItemStack(Items.ENCHANTED_BOOK), x + 15, y + 15);

        g.drawString(this.font, this.title, x + 44, y + 11, UiTheme.GOLD, false);
        UiTheme.chip(g, this.font, x + 44, y + 22, this.ok ? "已生效" : "没用上",
                this.ok ? UiTheme.OK : UiTheme.DANGER);

        int ty = y + 46;
        if (!this.target.isEmpty()) {
            g.drawString(this.font, this.target, x + 12, ty, UiTheme.TEXT, false);
            ty += 12;
        }
        if (!this.detail.isEmpty()) {
            g.drawString(this.font, this.detail, x + 12, ty, this.ok ? UiTheme.ACCENT : UiTheme.DANGER, false);
            ty += 12;
        }
        g.drawString(this.font, "右键直接用 · 自动找手上 / 背包里能吃它的装备",
                x + 12, ty + 4, UiTheme.MUTED, false);

        int bw = 90;
        int bx = x + W - bw - 10;
        int by = y + H - 24;
        boolean hover = mouseX >= bx && mouseX < bx + bw && mouseY >= by && mouseY < by + 16;
        UiTheme.button(g, this.font, bx, by, bw, 16, "知道了", hover, true);

        // 4 秒后自动关，别挡视线
        if (System.currentTimeMillis() - shownAt > 4000L) {
            this.onClose();
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int x = (this.width - W) / 2;
        int y = (this.height - H) / 2;
        int bw = 90;
        int bx = x + W - bw - 10;
        int by = y + H - 24;
        if (mouseX >= bx && mouseX < bx + bw && mouseY >= by && mouseY < by + 16) {
            this.onClose();
            return true;
        }
        this.onClose();
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return true;
    }
}
