package com.ziyete.jiuwei.client.ui;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * 开局出生方式选择：全屏半透明遮罩 + 两个紫色按钮（和九尾面板同一套风格）。
 * 选完发回服务端，服务端把玩家放好并定下世界出生点。
 */
public class SpawnChoiceScreen extends Screen {

    private static final int WIDTH = 300;
    private static final int BTN_H = 26;
    private static final int GAP = 10;

    private int btn1Y;
    private int btn2Y;

    public SpawnChoiceScreen() {
        super(Component.literal("开局出生方式"));
    }

    @Override
    protected void init() {
        int cx = this.width / 2;
        int base = this.height / 2 - 4;
        this.btn1Y = base;
        this.btn2Y = base + BTN_H + GAP;
    }

    private void choose(int choice) {
        com.ziyete.jiuwei.client.JiuweiClientState.setSpawnChoicePending(false);
        com.ziyete.jiuwei.network.JiuweiNetwork.CHANNEL.sendToServer(
                new com.ziyete.jiuwei.network.JiuweiNetwork.SpawnChoiceReplyPacket(choice));
        this.onClose();
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            int x = this.width / 2 - WIDTH / 2;
            if (inside(mouseX, mouseY, x, this.btn1Y)) {
                choose(com.ziyete.jiuwei.link.SpawnChoice.VILLAGE);
                return true;
            }
            if (inside(mouseX, mouseY, x, this.btn2Y)) {
                choose(com.ziyete.jiuwei.link.SpawnChoice.DEFAULT);
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private boolean inside(double mouseX, double mouseY, int x, int y) {
        return mouseX >= x && mouseX <= x + WIDTH && mouseY >= y && mouseY <= y + BTN_H;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(g);
        int cx = this.width / 2;
        int x = cx - WIDTH / 2;
        int titleY = this.height / 2 - 84;
        g.fill(0, 0, this.width, this.height, 0xC8100A18);
        g.drawCenteredString(this.font, "开局出生方式", cx, titleY, 0xD9A7FF);
        g.drawCenteredString(this.font, "选一次，之后不会再问；选完这里就是世界出生点",
                cx, titleY + 22, 0xA9A2B8);
        g.drawCenteredString(this.font, "随机出生：在最近村庄旁边落地，省得走半天",
                cx, titleY + 40, 0x8FD4FF);
        g.drawCenteredString(this.font, "默认出生：保持原版出生点，站在哪算哪",
                cx, titleY + 52, 0xA9A2B8);

        boolean hov1 = inside(mouseX, mouseY, x, this.btn1Y);
        boolean hov2 = inside(mouseX, mouseY, x, this.btn2Y);
        UiTheme.button(g, this.font, x, this.btn1Y, WIDTH, BTN_H,
                "随机出生到村庄附近", hov1, true);
        UiTheme.button(g, this.font, x, this.btn2Y, WIDTH, BTN_H,
                "默认出生方式", hov2, true);
        super.render(g, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
