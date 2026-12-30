package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.Config;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;

import java.util.List;

/**
 * 背包界面（按 E）右侧那条「详情」栏：贴着背包面板右缘，一行一个状态
 * —— 正方形图标 + 效果名字 + 剩余时间（自己模组的冷冻 / 辐射防护 / 侵蚀显示数值）。
 *
 * <p>原版那条「图标 + 名字 + 时长」的灰色长条由 {@link InventoryEffectsOverlay} 在渲染前临时屏蔽掉，
 * 所以这里画的是唯一的一套，不会出现两套叠在一起。
 *
 * <p>宽度固定 122（和原版效果栏同宽，正好落在背包面板右缘到 JEI 之间），高度放不下就滚轮滚动。
 */
public final class InventoryEffectsScope {

    private static final int WIDTH = 122;
    private static final int ROW_H = 20;
    private static final int ICON_COL = 22;   // 格子（20）+ 右侧 2 的空隙
    private static final int BAR_W = 3;
    private static int scroll = 0;

    private InventoryEffectsScope() {}

    /** 布局：[0]=left [1]=top [2]=宽 [3]=最多几行 [4]=最大滚动 */
    private static int[] layout(Minecraft mc, AbstractContainerScreen<?> acs, int rowCount) {
        int screenW = mc.getWindow().getGuiScaledWidth();
        int screenH = mc.getWindow().getGuiScaledHeight();
        int left = acs.getGuiLeft() + acs.getXSize() + 2;
        int w = Math.min(WIDTH, screenW - left - 2);
        if (w < 60) {
            left = Math.max(2, screenW - WIDTH - 2);
            w = WIDTH;
        }
        int top = acs.getGuiTop() + 3;
        int bottom = Math.min(acs.getGuiTop() + acs.getYSize(), screenH - 14);
        int maxRows = Math.max(1, (bottom - top) / ROW_H);
        int maxScroll = Math.max(0, rowCount - maxRows);
        return new int[]{left, top, w, maxRows, maxScroll};
    }

    /**
     * 战术装备入口按钮：0.6.77 按用户口径改位置与尺寸 —— 不再悬在效果列表左侧外，
     * 改成贴**效果栏正上方**的一条 122×14 横条（跟效果栏同宽），左边 14×14 图标 +「战术装备」。
     *
     * @return {left, top, width, height}
     */
    public static int[] entryButton(Minecraft mc, AbstractContainerScreen<?> acs) {
        int[] l = layout(mc, acs, 1);
        int w = l[2];
        int h = 14;
        int top = l[1] - h - 3;
        // 屏幕太矮、上方没位置时，退回原来的左下角贴边位置
        if (top < 2) {
            return new int[]{l[0] - 40, l[1] - 2, 36, 36};
        }
        return new int[]{l[0], top, w, h};
    }

    /** 画在背包面板右缘（由 {@link InventoryEffectsOverlay} 在 ScreenEvent.Render.Post 调用） */
    public static void drawInScreen(GuiGraphics g, Minecraft mc, AbstractContainerScreen<?> acs) {
        if (!Config.inventoryEffectsScroll || mc.player == null) {
            return;
        }
        List<BuffStripHud.Row> rows = detailRows(mc);
        if (rows.isEmpty()) {
            return;
        }
        int[] l = layout(mc, acs, rows.size());
        int left = l[0];
        int top = l[1];
        int w = l[2];
        int maxRows = l[3];
        int maxScroll = l[4];
        scroll = Math.max(0, Math.min(maxScroll, scroll));

        int shownRows = Math.min(rows.size() - scroll, maxRows);
        if (shownRows <= 0) {
            return;
        }
        int gh = shownRows * ROW_H;

        // 只盖这一块（贴面板右缘、和行数同高）
        g.fill(left - 1, top - 2, left + w + 2, top + gh + 2, 0xF00A0614);
        g.fill(left - 1, top - 2, left + w + 2, top - 1, 0xFF6D45A8);

        for (int i = 0; i < shownRows; i++) {
            BuffStripHud.Row row = rows.get(scroll + i);
            int y = top + i * ROW_H;
            if (i > 0) {
                g.fill(left, y - 1, left + w, y, 0x333A2560);
            }
            BuffStripHud.drawCell(g, mc, row, left, y);
            drawDetail(g, mc, row, left + ICON_COL, y, left + w);
        }

        // 滚动条：内容超过一屏才画
        if (maxScroll > 0) {
            int trackX = left + w + 3;
            int trackH = maxRows * ROW_H;
            g.fill(trackX, top, trackX + BAR_W, top + trackH, 0x552A1B4A);
            int thumbH = Math.max(14, trackH * maxRows / rows.size());
            int thumbY = top + (trackH - thumbH) * scroll / maxScroll;
            g.fill(trackX, thumbY, trackX + BAR_W, thumbY + thumbH, 0xFF6D45A8);
        }

        // 铭刻已经作为详情行列在下面了，这里不再单独画图标行
    }

    /** 详情栏要列的全部行：正在生效的药水 / 自定义状态 + 已拥有的铭刻（没有的、没触发的一律不列） */
    private static List<BuffStripHud.Row> detailRows(Minecraft mc) {
        List<BuffStripHud.Row> rows = BuffStripHud.collect(mc, true);
        for (int idx : MarksHud.ownedIndexes()) {
            rows.add(BuffStripHud.markRow(idx));
        }
        return rows;
    }
    private static void drawDetail(GuiGraphics g, Minecraft mc, BuffStripHud.Row row, int x, int y, int right) {
        boolean mark = row.mark >= 0;
        String name = BuffStripHud.label(row);
        String amount = BuffStripHud.amount(row);
        boolean idle = !mark && row.effect == null && row.value <= 0;
        if (idle) {
            amount = "—";
        }
        // 0.6.50：给右边的 amount（常驻 / +25% / ×N）留出宽度，不然名字会压到它身上、连成一坨
        int maxName = right - x - 2 - mc.font.width(amount) - 3;

        String shown = name;
        while (mc.font.width(shown) > maxName && shown.length() > 1) {
            shown = shown.substring(0, shown.length() - 1);
        }
        if (!shown.equals(name)) {
            shown = shown.substring(0, Math.max(1, shown.length() - 1)) + "…";
        }
        int nameColor = mark ? 0xFFFFD98A : (idle ? 0xFF7A6A95 : 0xFFEADCF8);
        g.drawString(mc.font, shown, x, y + 2, nameColor, false);

        int aw = mc.font.width(amount);
        int amtColor;
        if (mark || row.effect == null) {
            amtColor = idle ? 0xFF6B5C85 : 0xFFFFD98A;
        } else {
            amtColor = 0xFFA98CD8;
        }
        g.drawString(mc.font, amount, right - aw - 1, y + 11, amtColor, false);
    }

    /** 滚轮：在背包界面里滚这条栏；返回 true 表示这次滚轮被吃掉 */
    public static boolean scroll(double mx, double my, double delta) {        Minecraft mc = Minecraft.getInstance();
        if (!Config.inventoryEffectsScroll || mc.player == null) {
            return false;
        }
        if (!(mc.screen instanceof AbstractContainerScreen<?> acs)) {
            return false;
        }
        List<BuffStripHud.Row> rows = detailRows(mc);
        int[] l = layout(mc, acs, rows.size());
        int left = l[0];
        int w = l[2];
        int top = l[1];
        int bottom = top + l[3] * ROW_H;
        int maxScroll = l[4];
        if (maxScroll <= 0) {
            scroll = 0;
            return false;
        }
        if (mx < left - 4 || mx > left + w + 8 || my < top - 4 || my > bottom + 4) {
            return false;
        }
        scroll = Math.max(0, Math.min(maxScroll, scroll - (int) Math.round(delta)));
        return true;
    }
}
