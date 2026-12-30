package com.ziyete.jiuwei.client.ui;

import com.ziyete.jiuwei.client.JiuweiClientState;
import com.ziyete.jiuwei.link.Ultimate;
import com.ziyete.jiuwei.network.JiuweiNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * 终极轮盘（K）：左半扇 = 究极巨化，右半扇 = 核弹。
 *
 * 中间轮心显示"已击杀 / 30"，攒满才能点；点下去先读秒 10 秒（顶部会有 COD 式核弹预警横幅），
 * 到点把所有敌对生物无条件抹除。整个界面都是现画的，不需要贴图。
 */
public class JiuweiUltimateWheelScreen extends Screen {

    private static final int PURPLE = 0xFF7B2CFF;
    private static final int PURPLE_DIM = 0x66201040;
    private static final int RED = 0xFFE01A22;
    private static final int RED_DIM = 0x662A0508;
    private static final int HUB_FILL = 0xF2140A1C;
    private static final int HUB_RING = 0xFFB36CFF;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int GREY = 0xFFB8B8B8;

    private int centerX;
    private int centerY;
    private int radius;
    /** 提示文字（点了但没充能满） */
    private String flash = "";
    private int flashTicks;

    public JiuweiUltimateWheelScreen() {
        super(Component.literal("终极轮盘"));
    }

    @Override
    protected void init() {
        this.centerX = this.width / 2;
        this.centerY = this.height / 2 + 6;
        this.radius = Math.max(88, Math.min(150, Math.min(this.width, this.height) / 3));
        // 打开就补一次充能状态（进世界 / 换维度后也靠这一下）
        JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.UltimateWheelRequestPacket());
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void tick() {
        if (flashTicks > 0) {
            flashTicks--;
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g);

        int kills = JiuweiClientState.ultimateKills();
        boolean ready = JiuweiClientState.ultimateReady();
        int active = JiuweiClientState.ultimateKind();
        int hovered = hitKind(mouseX, mouseY);

        // 两半扇
        halfDisc(g, centerX, centerY, radius, true,
                hovered == 0 && ready ? 0xEE9A55FF : (ready ? PURPLE : PURPLE_DIM));
        halfDisc(g, centerX, centerY, radius, false,
                hovered == 1 && ready ? 0xEEFF3B30 : (ready ? RED : RED_DIM));

        // 中缝
        g.fill(centerX - 1, centerY - radius, centerX + 1, centerY + radius, 0xFF05000A);

        // 轮心
        disc(g, centerX, centerY, 54, HUB_FILL);
        ring(g, centerX, centerY, 54, HUB_RING);

        int killsText = Math.min(Ultimate.NEED_KILLS, kills);
        drawCenteredScaled(g, killsText + "/" + Ultimate.NEED_KILLS, centerX, centerY - 16, 2.0F,
                ready ? 0xFFFF3B30 : WHITE);
        g.drawCenteredString(this.font, ready ? "可以释放" : "击杀充能", centerX, centerY + 14,
                ready ? 0xFFFFC53D : GREY);
        if (active >= 0) {
            g.drawCenteredString(this.font, "读秒中 " + com.ziyete.jiuwei.client.JiuweiUltimateHud.timerText(JiuweiClientState.ultimateTicks()),
                    centerX, centerY + 28, 0xFF8FD4FF);
        }

        // 左右两项的标题
        drawCenteredScaled(g, "究", centerX - radius / 2, centerY - 46, 2.4F, 0xFFD6B8FF);
        g.drawCenteredString(this.font, "究极巨化", centerX - radius / 2, centerY + 26, WHITE);
        g.drawCenteredString(this.font, "九尾放大 · 天罚秒杀", centerX - radius / 2, centerY + 40, GREY);

        boolean ksNuke = com.ziyete.jiuwei.compat.KillstreakCompat.installed();
        drawCenteredScaled(g, "核", centerX + radius / 2, centerY - 46, 2.4F, 0xFFFFB0AC);
        g.drawCenteredString(this.font, ksNuke ? "核弹（连杀）" : "核弹", centerX + radius / 2, centerY + 26, WHITE);
        g.drawCenteredString(this.font,
                ksNuke ? "装连杀后交给它的额外连杀核弹" : "读秒 10 秒 · 全屏抹除",
                centerX + radius / 2, centerY + 40, GREY);

        // 顶部标题与底部提示
        drawCenteredScaled(g, "终 极 轮 盘", centerX, 24, 2.0F, 0xFFFFC53D);
        g.drawCenteredString(this.font, "击杀 " + Ultimate.NEED_KILLS + " 只敌对生物解锁 · K / ESC 关闭",
                centerX, this.height - 30, GREY);
        if (!ready && kills < Ultimate.NEED_KILLS) {
            g.drawCenteredString(this.font, "还差 " + (Ultimate.NEED_KILLS - kills) + " 只",
                    centerX, this.height - 44, 0xFFFF8A80);
        }
        if (flashTicks > 0 && !flash.isEmpty()) {
            g.drawCenteredString(this.font, flash, centerX, this.height - 58, 0xFFFF6B6B);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        int kind = hitKind((int) mouseX, (int) mouseY);
        if (kind < 0) {
            return super.mouseClicked(mouseX, mouseY, button);
        }

        // 装了连杀模组 → 核弹这一项交给它的额外连杀 MGB（我们自己的核弹不再重复放一次）
        // 没装 → 行为与以前一模一样，走我们自己的 30 杀核弹
        if (kind == Ultimate.KIND_NUKE && com.ziyete.jiuwei.compat.KillstreakCompat.installed()) {
            boolean ready = com.ziyete.jiuwei.compat.KillstreakCompat.nukeReady();
            if (ready && com.ziyete.jiuwei.compat.KillstreakCompat.useNuke()) {
                Minecraft.getInstance().setScreen(null);
                return true;
            }
            flash = ready ? "核弹已经交出去了，等它落地" : "核弹还没到手：连杀模组要 30 连杀才给";
            flashTicks = 60;
            return true;
        }

        if (!JiuweiClientState.ultimateReady()) {
            int left = Ultimate.NEED_KILLS - JiuweiClientState.ultimateKills();
            flash = left > 0 ? "还没充能：还差 " + left + " 只" : "上一发还在读秒";
            flashTicks = 60;
            return true;
        }
        JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.UltimateCastPacket((byte) kind));
        Minecraft.getInstance().setScreen(null);
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_K
                || keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE
                || keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_E) {
            this.onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    /** 鼠标落在左半扇 / 右半扇 / 都不是 */
    private int hitKind(int mouseX, int mouseY) {
        double dx = mouseX - centerX;
        double dy = mouseY - centerY;
        if (dx * dx + dy * dy > (double) radius * radius) {
            return -1;
        }
        return dx < 0 ? Ultimate.KIND_GIANT : Ultimate.KIND_NUKE;
    }

    /** 半圆（left=true 画左半） */
    private static void halfDisc(GuiGraphics g, int cx, int cy, int r, boolean left, int color) {
        for (int dy = -r; dy < r; dy++) {
            int halfW = (int) Math.sqrt((double) r * r - (double) dy * dy);
            if (halfW <= 0) {
                continue;
            }
            if (left) {
                g.fill(cx - halfW, cy + dy, cx, cy + dy + 1, color);
            } else {
                g.fill(cx, cy + dy, cx + halfW, cy + dy + 1, color);
            }
        }
    }

    /** 实心圆 */
    private static void disc(GuiGraphics g, int cx, int cy, int r, int color) {
        for (int dy = -r; dy < r; dy++) {
            int halfW = (int) Math.sqrt((double) r * r - (double) dy * dy);
            if (halfW > 0) {
                g.fill(cx - halfW, cy + dy, cx + halfW, cy + dy + 1, color);
            }
        }
    }

    /** 圆环 */
    private static void ring(GuiGraphics g, int cx, int cy, int r, int color) {
        for (int dy = -r; dy < r; dy++) {
            int halfW = (int) Math.sqrt((double) r * r - (double) dy * dy);
            int inner = r - 2;
            int innerHalf = Math.abs(dy) < inner ? (int) Math.sqrt((double) inner * inner - (double) dy * dy) : 0;
            if (halfW > 0) {
                g.fill(cx - halfW, cy + dy, cx - innerHalf, cy + dy + 1, color);
                g.fill(cx + innerHalf, cy + dy, cx + halfW, cy + dy + 1, color);
            }
        }
    }

    private void drawCenteredScaled(GuiGraphics g, String text, int cx, int y, float scale, int color) {
        int w = (int) (this.font.width(text) * scale);
        g.pose().pushPose();
        g.pose().translate(cx - w / 2.0F, y, 0.0F);
        g.pose().scale(scale, scale, 1.0F);
        g.drawString(this.font, text, 0, 0, color, true);
        g.pose().popPose();
    }
}
