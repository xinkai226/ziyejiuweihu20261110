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

import java.util.Map;

/**
 * 连杀轮盘（U 键）。
 *
 * <p>布局：上 / 右 / 下 = 它配的三个连杀槽（它自己的 3/4/5 键，槽位号 0/1/2）；
 * 左侧单独一张金卡 = 它的「额外连杀」= 空投奖励（它自己的 6 号键，打开它那张奖励轮盘挑一件）。
 *
 * <p>核弹不在这里：核弹在它那边是独立的一条连杀（MGB，槽位号 4），
 * 我们已经把它合并进九尾自己的 K 终极轮盘了，这里不再重复放一张卡。
 */
@OnlyIn(Dist.CLIENT)
public final class StreakWheelScreen extends Screen {

    private static final int CARD_W = 56;
    private static final int CARD_H = 72;
    private static final int RADIUS = 112;
    private static final int ICON = 36;
    private static final int EXTRA_W = 64;
    private static final int EXTRA_H = 84;

    /** 三个槽（它内部的 0/1/2） */
    private final String[] slots = StreakLoadoutScreen.cachedSlots();
    private Map<String, Integer> counts = Map.of();
    private int hover = -1;
    private String status = "";

    public StreakWheelScreen() {
        super(Component.literal("连杀轮盘"));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void init() {
        counts = KillstreakCompat.railCounts();
        super.init();
    }

    private int cx() {
        return this.width / 2;
    }

    private int cy() {
        return this.height / 2;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, this.width, this.height, 0x99000000);
        int cx = cx();
        int cy = cy();

        g.drawCenteredString(this.font, "连杀轮盘", cx, cy - RADIUS - 52, UiTheme.ACCENT);

        if (!KillstreakCompat.installed()) {
            g.drawCenteredString(this.font, "未检测到 Killstreaks（killstreakcod）", cx, cy - 6, UiTheme.MUTED);
            g.drawCenteredString(this.font, "按 Esc 关闭", cx, cy + 12, UiTheme.MUTED);
            super.render(g, mouseX, mouseY, partialTick);
            return;
        }

        for (int i = 0; i < 3; i++) {
            int[] c = slotCenter(i, cx, cy);
            drawSlotCard(g, c[0], c[1], i, mouseX, mouseY);
        }
        drawBonusCard(g, cx, cy, mouseX, mouseY);

        g.drawCenteredString(this.font, "移上去左键点一下就能放出 · Esc 取消", cx, cy + RADIUS + 34, UiTheme.MUTED);
        g.drawCenteredString(this.font, "三个槽在「补给商人长按 2 秒 → 连杀」页里配",
                cx, cy + RADIUS + 48, UiTheme.MUTED);
        if (!status.isEmpty()) {
            g.drawCenteredString(this.font, status, cx, cy + RADIUS + 64, UiTheme.GOLD);
        }
        super.render(g, mouseX, mouseY, partialTick);
    }

    private int[] slotCenter(int index, int cx, int cy) {
        double angle = switch (index) {
            case 0 -> -Math.PI / 2;
            case 1 -> 0;
            default -> Math.PI / 2;
        };
        return new int[]{
                cx + (int) Math.round(Math.cos(angle) * RADIUS),
                cy + (int) Math.round(Math.sin(angle) * RADIUS)
        };
    }

    private int[] extraCenter(int cx, int cy) {
        return new int[]{cx - RADIUS - 12, cy};
    }

    private void frame(GuiGraphics g, int left, int top, int w, int h, boolean hovered, int edgeColor) {
        g.fill(left, top, left + w, top + h, hovered ? UiTheme.PANEL_HI : UiTheme.PANEL);
        g.fill(left, top, left + w, top + 1, edgeColor);
        g.fill(left, top + h - 1, left + w, top + h, edgeColor);
        g.fill(left, top, left + 1, top + h, edgeColor);
        g.fill(left + w - 1, top, left + w, top + h, edgeColor);
    }

    private void drawSlotCard(GuiGraphics g, int x, int y, int index, int mouseX, int mouseY) {
        int left = x - CARD_W / 2;
        int top = y - CARD_H / 2;
        boolean hovered = inside(mouseX, mouseY, left, top, CARD_W, CARD_H);
        if (hovered) {
            hover = index;
        }
        String id = slots[index] == null ? "" : slots[index];
        boolean empty = id.isEmpty();

        frame(g, left, top, CARD_W, CARD_H, hovered, hovered ? UiTheme.ACCENT : UiTheme.BORDER_SOFT);
        g.drawString(this.font, "槽" + (index + 1), left + 5, top + 4, UiTheme.MUTED);

        int iconX = left + (CARD_W - ICON) / 2;
        int iconY = top + 16;

        if (empty) {
            g.fill(iconX, iconY, iconX + ICON, iconY + ICON, 0x30FFFFFF);
            g.drawCenteredString(this.font, "空", x, iconY + 12, UiTheme.MUTED);
            g.drawCenteredString(this.font, "去连杀页配", x, top + CARD_H - 20, UiTheme.MUTED);
            return;
        }

        drawIcon(g, id, iconX, iconY, ICON);
        drawCount(g, counts.get(id), left + CARD_W - 5, iconY + ICON - 10);
        drawName(g, id, x, top + CARD_H - 26, CARD_W);
        g.drawCenteredString(this.font, hovered ? "点击放出" : "连杀", x, top + CARD_H - 14,
                hovered ? UiTheme.OK : UiTheme.MUTED);
    }

    /** 额外连杀 = 它的空投奖励（按住 M 那张轮盘），这里只做"还剩几件"的计数与提示 */
    private void drawBonusCard(GuiGraphics g, int cx, int cy, int mouseX, int mouseY) {
        int[] c = extraCenter(cx, cy);
        int left = c[0] - EXTRA_W / 2;
        int top = c[1] - EXTRA_H / 2;
        boolean hovered = inside(mouseX, mouseY, left, top, EXTRA_W, EXTRA_H);
        if (hovered) {
            hover = 3;
        }
        int n = KillstreakCompat.bonusCount();
        boolean have = n > 0;
        int edge = hovered
                ? (have ? UiTheme.GOLD : UiTheme.DANGER)
                : (have ? UiTheme.GOLD : UiTheme.BORDER_SOFT);

        frame(g, left, top, EXTRA_W, EXTRA_H, hovered, edge);
        g.drawCenteredString(this.font, "额外连杀 · M", c[0], top + 4, UiTheme.MUTED);

        int iconX = left + (EXTRA_W - ICON) / 2;
        int iconY = top + 16;
        drawIcon(g, "care_package", iconX, iconY, ICON);
        if (!have) {
            g.fill(iconX, iconY, iconX + ICON, iconY + ICON, 0x66000000);
        }
        if (n > 1) {
            drawCount(g, n, left + EXTRA_W - 5, iconY + ICON - 10);
        }
        g.drawCenteredString(this.font, have ? ("空投奖励 " + n + " 件") : "队列为空", c[0],
                top + EXTRA_H - 26, have ? UiTheme.GOLD : UiTheme.MUTED);
        g.drawCenteredString(this.font, have ? "点击打开" : "空投奖励到手才有", c[0],
                top + EXTRA_H - 14, hovered && have ? UiTheme.OK : UiTheme.MUTED);
    }

    private void drawIcon(GuiGraphics g, String id, int x, int y, int size) {
        ResourceLocation tex = iconOf(id);
        if (tex == null) {
            g.fill(x, y, x + size, y + size, 0x30FFFFFF);
            return;
        }
        // 整张 256×256 缩到 size×size：参数是 (x, y, 屏幕宽, 屏幕高, uOffset, vOffset, u宽, v高, 贴图宽, 贴图高)
        GuiScale.blit(g, tex, x, y, size, size, 0F, 0F, 256, 256, 256, 256);
    }

    private void drawCount(GuiGraphics g, Integer n, int right, int baselineY) {
        if (n == null || n <= 1) {
            return;
        }
        String s = "×" + n;
        g.drawString(this.font, s, right - this.font.width(s), baselineY, UiTheme.GOLD, true);
    }

    private void drawName(GuiGraphics g, String id, int centerX, int y, int maxW) {
        String name = KillstreakCompat.rewardName(id);
        if (this.font.width(name) > maxW - 4) {
            name = this.font.plainSubstrByWidth(name, maxW - 8) + "…";
        }
        g.drawCenteredString(this.font, name, centerX, y, UiTheme.TEXT);
    }

    private static boolean inside(double mx, double my, int left, int top, int w, int h) {
        return mx >= left && mx < left + w && my >= top && my < top + h;
    }

    private ResourceLocation iconOf(String id) {
        String stem = KillstreakCompat.iconStem(id);
        if (stem.isEmpty()) {
            return null;
        }
        return new ResourceLocation("killstreakcod", "textures/gui/mwii/hud_icon_killstreak_" + stem + ".png");
    }

    @Override
    public void mouseMoved(double mx, double my) {
        hover = -1;
        int cx = cx();
        int cy = cy();
        for (int i = 0; i < 3; i++) {
            int[] c = slotCenter(i, cx, cy);
            if (inside(mx, my, c[0] - CARD_W / 2, c[1] - CARD_H / 2, CARD_W, CARD_H)) {
                hover = i;
                return;
            }
        }
        int[] n = extraCenter(cx, cy);
        if (inside(mx, my, n[0] - EXTRA_W / 2, n[1] - EXTRA_H / 2, EXTRA_W, EXTRA_H)) {
            hover = 3;
        }
        super.mouseMoved(mx, my);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        mouseMoved(mx, my);
        if (button == 0 && hover >= 0) {
            fire(hover);
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    private void fire(int index) {
        if (index == 3) {
            if (KillstreakCompat.bonusCount() <= 0) {
                status = "额外连杀队列是空的：开空投箱拿到奖励才会进来";
                return;
            }
            // 它那张轮盘要求"当前没别的界面 + 正按住键"，从我们这屏进不去；
            // 这里直接开我们自己的额外连杀轮盘，选项和发包都走它自己的数据。
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
            mc.setScreen(new BonusWheelScreen());
            LogUtils.getLogger().info("[连杀轮盘] 打开额外连杀（我们自己的轮盘）");
            return;
        }
        String id = slots[index] == null ? "" : slots[index];
        if (id.isEmpty()) {
            status = "槽 " + (index + 1) + " 是空的，先去连杀页装一个";
            return;
        }
        if (KillstreakCompat.useSlot(index)) {
            LogUtils.getLogger().info("[连杀轮盘] 放出槽 {}（{}）", index, id);
            this.onClose();
            return;
        }
        status = "发送失败：连杀接口不可用";
    }
}
