package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.link.ArmorPlates;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/**
 * 铭刻 HUD 的绘制件：一行最多 6 格，第 7 个起折成右下角 "+N"，明细去面板「铭刻」页看。
 *
 * <p>本类不自己挂事件，统一由 {@link BuffStripHud} 调度：它先算清右下角那一列（原版效果栏的位置），
 * 再把铭刻行摆在那一列的正上方，避免和效果列表、原版图标抢地方。
 * 格子 16×16（GUI 缩放 1 时放大到 24），贴图 textures/gui/marks.png（4×4 图集、每格 32×32）。
 */
public final class MarksHud {

    private static final ResourceLocation ICONS =
            new ResourceLocation(JiuweiMod.MODID, "textures/gui/marks.png");
    /** 0.6.76：从 4×4 扩到 5×4（17 项铭刻），每格仍是 32×32 */
    private static final int SHEET_W = 160;
    private static final int SHEET_H = 128;
    private static final int COLS = 5;
    private static final int SRC = 32;
    private static final int CELL = 16;
    private static final int GAP = 1;
    private static final int PER_ROW = 6;

    /** 17 项的顺序 = ArmorPlates 的位序（BIT 0..16）；值是语言键（中文原文见 zh_cn.json） */
    public static final String[] KEYS = {
            "jiuwei.book.breath.name", "jiuwei.book.quickrescue.name", "jiuwei.book.quickmining.name",
            "jiuwei.book.quickhand.name", "jiuwei.book.heavy.name", "jiuwei.book.oxygen.name",
            "jiuwei.book.swim.name", "jiuwei.book.breakfree.name", "jiuwei.book.hunger.name",
            "jiuwei.book.laststand.name", "jiuwei.book.quickexit.name", "jiuwei.book.fervor.name",
            "jiuwei.book.maxhealth.name", "jiuwei.book.tactical.name", "jiuwei.book.extra_throw.name",
            "jiuwei.book.recycle.name", "jiuwei.book.precise_aim.name"
    };

    private static final int[] BITS = {
            ArmorPlates.BIT_BREATH, ArmorPlates.BIT_QUICK_RESCUE, ArmorPlates.BIT_QUICK_MINING,
            ArmorPlates.BIT_QUICK_HAND, ArmorPlates.BIT_HEAVY, ArmorPlates.BIT_OXYGEN,
            ArmorPlates.BIT_SWIM, ArmorPlates.BIT_BREAKFREE, ArmorPlates.BIT_HUNGER,
            ArmorPlates.BIT_LASTSTAND, ArmorPlates.BIT_QUICKEXIT, ArmorPlates.BIT_FERVOR,
            ArmorPlates.BIT_MAX_HEALTH, ArmorPlates.BIT_TACTICAL_EXPAND,
            ArmorPlates.BIT_EXTRA_THROW, ArmorPlates.BIT_RECYCLE, ArmorPlates.BIT_PRECISE_AIM
    };

    private MarksHud() {}

    /** 铭刻行的总宽（给上层排版用），没有铭刻时返回 0 */
    public static int rowWidth(Minecraft mc) {
        int owned = JiuweiClientState.markCount();
        if (owned <= 0) {
            return 0;
        }
        int shown = Math.min(PER_ROW, owned);
        int cell = cellSize(mc);
        return shown * (cell + GAP) - GAP;
    }

    public static int rowHeight(Minecraft mc) {
        return JiuweiClientState.markCount() <= 0 ? 0 : cellSize(mc);
    }

    /**
     * 把铭刻行画在 right 右对齐、底边贴 bottomY 的位置。
     *
     * @return 实际占用的高度（没画返回 0）
     */
    public static int renderInto(GuiGraphics g, Minecraft mc, int right, int bottomY) {
        if (JiuweiClientState.markCount() <= 0) {
            return 0;
        }
        int cell = cellSize(mc);
        int gap = GAP;

        int[] shown = new int[PER_ROW];
        int shownCount = 0;
        int owned = 0;
        for (int i = 0; i < BITS.length; i++) {
            if (!JiuweiClientState.hasMark(BITS[i])) {
                continue;
            }
            owned++;
            if (shownCount < PER_ROW) {
                shown[shownCount++] = i;
            }
        }
        if (shownCount == 0) {
            return 0;
        }
        int hidden = Math.max(0, owned - PER_ROW);

        int w = shownCount * (cell + gap) - gap;
        int h = cell;
        int x = Math.max(2, right - w);
        int y = bottomY - h;

        // 底板 + 紫金描边（跟自家面板同一套视觉）
        g.fill(x - 2, y - 2, x + w + 2, y + h + 2, 0xF00B0814);
        g.fill(x - 2, y - 2, x + w + 2, y - 1, 0xFF6D45A8);
        g.fill(x - 2, y + h + 1, x + w + 2, y + h + 2, 0xFF3A2560);
        g.fill(x - 2, y - 2, x - 1, y + h + 2, 0xFF3A2560);
        g.fill(x + w + 1, y - 2, x + w + 2, y + h + 2, 0xFF3A2560);
        g.fill(x - 2, y - 2, x, y, 0xFFFFD98A);
        g.fill(x + w, y - 2, x + w + 2, y, 0xFFFFD98A);

        for (int s = 0; s < shownCount; s++) {
            int idx = shown[s];
            int cx = x + s * (cell + gap);
            g.fill(cx, y, cx + cell, y + cell, 0xE0140C22);
            g.fill(cx, y, cx + cell, y + 1, 0xFFA07BD8);
            g.fill(cx, y + cell - 1, cx + cell, y + cell, 0x66A07BD8);
            g.fill(cx, y, cx + 1, y + cell, 0xFF7A55B8);
            g.fill(cx + cell - 1, y, cx + cell, y + cell, 0x667A55B8);
            int u = (idx % COLS) * SRC;
            int v = (idx / COLS) * SRC;
            GuiScale.blit(g, ICONS, cx, y, cell, cell, u, v, SRC, SRC, SHEET_W, SHEET_H);
            int lv = JiuweiClientState.markLevel(BITS[idx]);
            if (lv > 1) {
                g.pose().pushPose();
                g.pose().translate(cx + cell - 6, y + cell - 5, 0);
                g.pose().scale(0.5F, 0.5F, 1.0F);
                g.drawString(mc.font, String.valueOf(lv), 0, 0, 0xFFFFD98A, false);
                g.pose().popPose();
            }
        }

        if (hidden > 0) {
            String tag = "+" + hidden;
            int tw = (int) Math.ceil(mc.font.width(tag) * 0.5F) + 3;
            int bx = x + w - tw;
            int by = y + h + 1;
            g.fill(bx, by, bx + tw, by + 8, 0xFF120A20);
            g.fill(bx, by, bx + tw, by + 1, 0xFFFFD98A);
            g.pose().pushPose();
            g.pose().translate(bx + 1, by + 1, 0);
            g.pose().scale(0.5F, 0.5F, 1.0F);
            g.drawString(mc.font, tag, 0, 0, 0xFFFFD98A, false);
            g.pose().popPose();
        }
        return h + (hidden > 0 ? 9 : 0);
    }

    /** GUI 缩放 1 时放大到 24px，否则 16px（配置可关） */
    private static int cellSize(Minecraft mc) {
        if (!com.ziyete.jiuwei.Config.marksHudScaleGuard) {
            return CELL;
        }
        int scale = (int) mc.getWindow().getGuiScale();
        return scale <= 1 ? 24 : CELL;
    }

    /** 已拥有的铭刻图集索引（按位序 0..12），背包详情栏用 */
    public static int[] ownedIndexes() {
        int n = 0;
        for (int i = 0; i < BITS.length; i++) {
            if (JiuweiClientState.hasMark(BITS[i])) {
                n++;
            }
        }
        if (n == 0) {
            return new int[0];
        }
        int[] out = new int[n];
        int k = 0;
        for (int i = 0; i < BITS.length; i++) {
            if (JiuweiClientState.hasMark(BITS[i])) {
                out[k++] = i;
            }
        }
        return out;
    }

    /** 铭刻等级（1 起） */
    public static int levelOf(int idx) {
        return JiuweiClientState.markLevel(BITS[idx]);
    }

    /** 把一个铭刻图标从图集里贴到 (x, y)，边长 size */
    public static void drawIcon(GuiGraphics g, int idx, int x, int y, int size) {
        int u = (idx % COLS) * SRC;
        int v = (idx / COLS) * SRC;
        GuiScale.blit(g, ICONS, x, y, size, size, u, v, SRC, SRC, SHEET_W, SHEET_H);
    }
}
