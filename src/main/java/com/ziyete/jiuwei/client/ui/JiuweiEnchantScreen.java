package com.ziyete.jiuwei.client.ui;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * 附魔台的「九尾铭刻」升级界面。
 * 打开方式：潜行 + 手持狐铃右键附魔台（原版附魔照常可用）。
 * 这一版先把界面样式与交互做出来，实际扣材料/加词条等下一版接。
 */
public class JiuweiEnchantScreen extends Screen {

    private static final int W = 320;
    private static final int H = 210;

    private static final String[] NODE_NAMES = {"锋锐", "霜噬", "雷罚"};
    private static final String[] NODE_DESC = {
            "近战伤害 +1 / 级，最高 V 级",
            "命中附带减速与冰冻，最高 III 级",
            "命中触发连锁雷击，最高 III 级"
    };
    private static final int[] NODE_MAX = {5, 3, 3};
    private static final int[] NODE_LEVEL = {2, 1, 0};
    private static final int[] NODE_COLOR = {0xFFFFC46E, 0xFF8FD8FF, 0xFFC9A0FF};

    private int selected = 0;

    public JiuweiEnchantScreen() {
        super(Component.literal("九尾铭刻"));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private int x0() {
        return (this.width - W) / 2;
    }

    private int y0() {
        return (this.height - H) / 2;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, this.width, this.height, 0xB3000000);
        int x = x0();
        int y = y0();
        UiTheme.panel(g, x, y, W, H);

        g.drawString(this.font, "附魔台 · 九尾铭刻", x + 10, y + 7, UiTheme.GOLD, false);
        UiTheme.chip(g, this.font, x + 110, y + 6, "升级界面", UiTheme.ACCENT);
        UiTheme.right(g, this.font, "普通附魔：直接右键", x + W - 36, y + 7, UiTheme.MUTED);
        boolean closeHover = in(mouseX, mouseY, x + W - 20, y + 4, 14, 14);
        UiTheme.button(g, this.font, x + W - 20, y + 4, 14, 14, "x", closeHover, true);

        // 左：物品槽
        int sx = x + 10;
        int sy = y + 32;
        UiTheme.card(g, sx, sy, 74, 74, false);
        UiTheme.slot(g, sx + 24, sy + 8, 26, true, false);
        g.renderItem(new ItemStack(Items.NETHERITE_SWORD), sx + 29, sy + 13);
        g.drawString(this.font, "待铭刻", sx + 20, sy + 42, UiTheme.MUTED, false);
        g.drawString(this.font, "装备", sx + 24, sy + 54, UiTheme.MUTED, false);

        // 中：词条树
        int nx = x + 92;
        int ny = y + 32;
        UiTheme.card(g, nx, ny, 142, 114, false);
        for (int i = 0; i < 3; i++) {
            int ry = ny + 6 + i * 36;
            boolean hov = in(mouseX, mouseY, nx + 4, ry, 134, 32);
            if (hov || selected == i) {
                g.fill(nx + 4, ry, nx + 138, ry + 32, 0x332E1E52);
            }
            if (selected == i) {
                g.fill(nx + 4, ry, nx + 6, ry + 32, UiTheme.GOLD);
            }
            g.fill(nx + 10, ry + 6, nx + 20, ry + 16, NODE_COLOR[i]);
            g.drawString(this.font, NODE_NAMES[i] + "  " + roman(NODE_LEVEL[i]),
                    nx + 26, ry + 4, NODE_COLOR[i], false);
            g.drawString(this.font, "上限 " + roman(NODE_MAX[i]), nx + 26, ry + 15, UiTheme.MUTED, false);
            for (int lv = 0; lv < NODE_MAX[i]; lv++) {
                int px = nx + 84 + lv * 10;
                g.fill(px, ry + 8, px + 7, ry + 15,
                        lv < NODE_LEVEL[i] ? NODE_COLOR[i] : 0xFF34264E);
            }
            if (in(mouseX, mouseY, nx + 4, ry, 134, 32)) {
                g.drawString(this.font, NODE_DESC[i], x + 10, y + H - 34, UiTheme.MUTED, false);
            }
        }

        // 右：消耗
        int px = x + 240;
        int py = y + 32;
        UiTheme.card(g, px, py, 70, 114, false);
        g.drawString(this.font, "消耗", px + 6, py + 5, UiTheme.TEXT, false);
        g.renderItem(new ItemStack(Items.LAPIS_LAZULI), px + 6, py + 20);
        g.drawString(this.font, "x3", px + 26, py + 26, UiTheme.TEXT, false);
        g.renderItem(new ItemStack(Items.EXPERIENCE_BOTTLE), px + 6, py + 42);
        g.drawString(this.font, "30 级", px + 24, py + 47, UiTheme.TEXT, false);
        g.renderItem(new ItemStack(Items.BLUE_ICE), px + 6, py + 64);
        g.drawString(this.font, "x1", px + 26, py + 70, UiTheme.TEXT, false);
        g.fill(px + 6, py + 88, px + 64, py + 89, 0x553A2A5C);
        g.drawString(this.font, "成功率 85%", px + 8, py + 94, UiTheme.OK, false);

        // 底：按钮
        int bx = x + 92;
        int by = y + H - 62;
        boolean hov = in(mouseX, mouseY, bx, by, 142, 20);
        UiTheme.button(g, this.font, bx, by, 142, 20, "铭刻 · " + NODE_NAMES[selected] + " "
                + roman(NODE_LEVEL[selected] + 1), hov, NODE_LEVEL[selected] < NODE_MAX[selected]);
        g.drawString(this.font, "槽位：" + (selected + 1) + " / 3 · 铭刻后词条永久生效",
                x + 10, y + H - 18, UiTheme.MUTED, false);
    }

    private static String roman(int n) {
        return switch (n) {
            case 1 -> "I";
            case 2 -> "II";
            case 3 -> "III";
            case 4 -> "IV";
            case 5 -> "V";
            default -> "—";
        };
    }

    private static boolean in(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        int x = x0();
        int y = y0();
        if (in((int) mx, (int) my, x + W - 20, y + 4, 14, 14)) {
            this.onClose();
            return true;
        }
        int nx = x + 92;
        int ny = y + 32;
        for (int i = 0; i < 3; i++) {
            int ry = ny + 6 + i * 36;
            if (in((int) mx, (int) my, nx + 4, ry, 134, 32)) {
                this.selected = i;
                return true;
            }
        }
        int bx = x + 92;
        int by = y + H - 62;
        if (in((int) mx, (int) my, bx, by, 142, 20) && NODE_LEVEL[selected] < NODE_MAX[selected]) {
            NODE_LEVEL[selected]++;
            if (this.minecraft != null && this.minecraft.player != null) {
                this.minecraft.player.displayClientMessage(
                        Component.literal("铭刻成功：" + NODE_NAMES[selected] + " " + roman(NODE_LEVEL[selected])
                                + "（样式预览，未扣材料）"), true);
            }
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }
}
