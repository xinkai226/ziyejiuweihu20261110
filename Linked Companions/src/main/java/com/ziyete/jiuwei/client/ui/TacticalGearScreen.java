package com.ziyete.jiuwei.client.ui;

import com.ziyete.jiuwei.client.TacticalClientState;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * 0.6.76 独立「战术装备」界面：与↔原版容器没有任何关系，原版背包一个像素不动，关掉就回背包。
 *
 * <p>布局照 {@code 方案\战术装备_样式v2_独立界面.png}，并按定稿删掉中间说明区：
 * <pre>
 * ┌──────────── 350 ────────────┐          ┌──────── 300 ────────┐
 * │ 战术装备             ✕      │   10px   │ 幻形者技能区         │
 * │ [Q][E]                     │          │ 当前形态 · N 个主动  │
 * │ 背包物品区 · 只读            │          │ ─ 技能行 × N ─      │
 * │ █████████ 3×9              │          │ 底部三行说明         │
 * │ █████████ 快捷栏 1×9        │          │                     │
 * └────────────────────────────┘          └─────────────────────┘
 * </pre>
 *
 * <p>只认 ✕ 与 ESC 关闭，点面板外空白不关（沿用兼容模组页 / 任务面板的口径）。
 * 背包格是只读引用：点格子只"指向"，不发生物品移动。
 */
public class TacticalGearScreen extends Screen {

    private static final int TOTAL_W = 660;
    private static final int TOTAL_H = 340;
    private static final int LEFT_W = 350;
    private static final int SKILL_W = 300;
    private static final int GAP = 10;

    /** 背包格边长（原版 18） */
    private static final int SLOT = 18;
    private static final int CELL = 36;

    private static final int COL_BG = 0xF0E8E0D0;
    private static final int COL_PANEL = 0xFFD8D0C0;
    private static final int COL_SLOT = 0xFF8B8B8B;
    private static final int COL_SLOT_IN = 0xFF373737;
    private static final int COL_TEXT = 0xFF2B2B2B;
    private static final int COL_SELECT = 0xFF58C8D8;
    private static final int COL_DARK = 0xF00B0814;

    private int px;
    private int py;
    /** 当前选中的槽：-1 未选 / 0 Q / 1 E */
    private int selected = -1;
    private int hoverSlot = -1;
    private int hoverSkill = -1;
    private String toast = "";
    private long toastUntil;
    /** 双击判定：上一次点在哪个目标上（"slot0"/"slot1"），以及时间 */
    private String lastClickTarget = "";
    private long lastClickAt;

    /** 双击窗口 300ms（同一目标再点一次才算） */
    private static final long DOUBLE_MS = 300L;

    public TacticalGearScreen() {
        super(Component.literal("战术装备"));
    }

    @Override
    protected void init() {
        this.px = (this.width - TOTAL_W) / 2;
        this.py = (this.height - TOTAL_H) / 2;
    }

    // ------------------------------------------------------------------ 绘制

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // 全屏压暗，不画默认模糊背景
        g.fill(0, 0, this.width, this.height, 0xB0000000);

        hoverSlot = slotAt(mouseX, mouseY);
        hoverSkill = skillRowAt(mouseX, mouseY);

        drawLeft(g);
        drawSkills(g, mouseX, mouseY);
        drawToast(g);
    }

    private void drawLeft(GuiGraphics g) {
        // 面板底 + 边框（米灰，跟图一致）
        g.fill(px - 2, py - 2, px + LEFT_W + 2, py + TOTAL_H + 2, 0xFF3A3428);
        g.fill(px, py, px + LEFT_W, py + TOTAL_H, COL_BG);
        g.fill(px, py, px + LEFT_W, py + 20, COL_PANEL);
        g.drawString(this.font, "战术装备", px + 8, py + 6, COL_TEXT, false);

        // 关闭 ✕
        int cx = px + LEFT_W - 20;
        int cy = py + 4;
        g.fill(cx, cy, cx + 14, cy + 14, 0xFFB9B0A0);
        g.fill(cx, cy, cx + 14, cy + 1, 0xFF6B6355);
        g.fill(cx, cy + 13, cx + 14, cy + 14, 0xFF6B6355);
        g.drawString(this.font, "✕", cx + 4, cy + 3, 0xFF322C22, false);

        // Q / E 两格（左上横排，36×36）
        for (int i = 0; i < 2; i++) {
            int sx = px + 12 + i * (CELL + 8);
            int sy = py + 26;
            drawSlotFrame(g, sx, sy, CELL, selected == i);
            drawSlotContent(g, i, sx, sy, CELL);
            g.drawString(this.font, i == 0 ? "Q" : "E", sx + 14, sy + CELL + 3, COL_TEXT, false);
        }

        // 背包物品区标题
        g.drawString(this.font, "背包物品区 · 只读", px + 12, py + 82, 0xFF6B6355, false);

        // 主背包 3×9（索引 9..35）
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 9; c++) {
                int idx = 9 + r * 9 + c;
                int sx = px + 12 + c * SLOT;
                int sy = py + 94 + r * SLOT;
                drawBagSlot(g, idx, sx, sy);
            }
        }
        // 快捷栏 1×9（索引 0..8）
        for (int c = 0; c < 9; c++) {
            int sx = px + 12 + c * SLOT;
            int sy = py + 94 + 3 * SLOT + 6;
            drawBagSlot(g, c, sx, sy);
        }

        // 选中提示（只在选中时出现在 Q/E 格右侧一行，不占独立区块）
        if (selected >= 0) {
            String tip = "已选中 " + (selected == 0 ? "Q" : "E") + " 槽";
            g.drawString(this.font, tip, px + 12 + CELL * 2 + 16, py + 30, 0xFF3B6B60, false);
            g.drawString(this.font, "点背包格或右侧技能装入", px + 12 + CELL * 2 + 16, py + 42, 0xFF3B6B60, false);
        } else if (TacticalClientState.isSkill(0) || TacticalClientState.isSkill(1)) {
            // 槽里有技能时，右侧第一行直接标明两边槽装的是什么（图标在槽内）
            g.drawString(this.font, "Q：" + slotLabel(0) + "　E：" + slotLabel(1),
                    px + 12 + CELL * 2 + 16, py + 30, 0xFF3B6B60, false);
            g.drawString(this.font, "双击槽位 = 退回背包，点背包格 = 装进 Q",
                    px + 12 + CELL * 2 + 16, py + 42, 0xFF6B6355, false);
        } else {
            g.drawString(this.font, "点背包格 / 技能行 = 直接装进 Q 槽",
                    px + 12 + CELL * 2 + 16, py + 30, 0xFF6B6355, false);
            g.drawString(this.font, "先点 Q 或 E 再装，就装进那个槽",
                    px + 12 + CELL * 2 + 16, py + 42, 0xFF6B6355, false);
        }

        // 左下操作说明（0.6.78 新增双击卸下）
        int ty = py + 94 + 3 * SLOT + 6 + SLOT + 12;
        g.drawString(this.font, "双击 Q / E 槽位 = 把里面的东西退回背包", px + 12, ty, 0xFF6B6355, false);
        g.drawString(this.font, "退回顺序：主栏空格 → 快捷栏空格 → 同种合并 → 满了掉脚下", px + 12, ty + 12, 0xFF6B6355, false);
    }

    private void drawSlotFrame(GuiGraphics g, int x, int y, int size, boolean sel) {
        g.fill(x, y, x + size, y + size, sel ? COL_SELECT : COL_SLOT);
        g.fill(x + 1, y + 1, x + size - 1, y + size - 1, COL_SLOT_IN);
        if (sel) {
            g.fill(x, y, x + size, y + 2, 0xFFBFF4FA);
            g.fill(x, y + size - 2, x + size, y + size, 0xFF2E8E9C);
            g.fill(x, y, x + 2, y + size, 0xFFBFF4FA);
            g.fill(x + size - 2, y, x + size, y + size, 0xFF2E8E9C);
        }
    }

    private void drawSlotContent(GuiGraphics g, int which, int x, int y, int size) {
        if (TacticalClientState.isEmpty(which)) {
            return;
        }
        if (TacticalClientState.isSkill(which)) {
            // 技能装进槽里要显示图标（原来只写名字，看着像"没有 UI"）
            drawSkillIcon(g, TacticalClientState.skillId(which), x + 2, y + 2);
            return;
        }
        ItemStack stack = TacticalClientState.stackOf(which);
        if (stack.isEmpty()) {
            g.drawString(this.font, "!", x + 15, y + 13, 0xFFFF6060, false);
            return;
        }
        g.renderItem(stack, x + 10, y + 10);
        g.renderItemDecorations(this.font, stack, x + 10, y + 10);
    }

    private void drawBagSlot(GuiGraphics g, int idx, int x, int y) {
        boolean hot = hoverSlot == idx && selected >= 0;
        g.fill(x, y, x + SLOT, y + SLOT, hot ? 0xFF9AD8C8 : COL_SLOT);
        g.fill(x + 1, y + 1, x + SLOT - 1, y + SLOT - 1, COL_SLOT_IN);
        if (this.minecraft != null && this.minecraft.player != null) {
            ItemStack stack = this.minecraft.player.getInventory().getItem(idx);
            if (!stack.isEmpty()) {
                g.renderItem(stack, x + 1, y + 1);
                g.renderItemDecorations(this.font, stack, x + 1, y + 1);
            }
        }
    }

    private void drawSkills(GuiGraphics g, int mouseX, int mouseY) {
        int sx = px + LEFT_W + GAP;
        int sy = py;
        g.fill(sx - 2, sy - 2, sx + SKILL_W + 2, sy + TOTAL_H + 2, 0xFF2A1440);
        g.fill(sx, sy, sx + SKILL_W, sy + TOTAL_H, COL_DARK);
        g.fill(sx, sy, sx + SKILL_W, sy + 20, 0xFF1A0E2E);

        g.drawString(this.font, "幻形者技能区", sx + 8, sy + 6, 0xFFD8C0FF, false);

        List<String[]> skills = SscSkillView.list();
        String formLine = SscSkillView.formLine();
        g.drawString(this.font, formLine, sx + 8, sy + 28,
                SscSkillView.installed() ? 0xFF9AD8C8 : 0xFF8A7AA8, false);

        if (skills.isEmpty()) {
            g.drawString(this.font, SscSkillView.emptyHint(), sx + 10, sy + 52, 0xFF8A7AA8, false);
        } else {
            for (int i = 0; i < Math.min(skills.size(), 5); i++) {
                String[] row = skills.get(i);
                int ry = sy + 48 + i * 46;
                boolean hot = hoverSkill == i && selected >= 0;
                g.fill(sx + 6, ry, sx + SKILL_W - 6, ry + 42, hot ? 0xFF241A44 : 0xFF17092A);
                g.fill(sx + 6, ry, sx + SKILL_W - 6, ry + 1, 0xFF4A2E7A);
                // 图标块（0.6.77：画我们补的 16×16 技能图标，放大到 32×32，不再画名字首字）
                g.fill(sx + 12, ry + 6, sx + 46, ry + 40, 0xFF2E1B52);
                drawSkillIcon(g, row[3], sx + 13, ry + 7);
                // 名称 + 消耗冷却行
                g.drawString(this.font, row[0], sx + 52, ry + 8, 0xFFEADCF8, false);
                g.drawString(this.font, row[1], sx + 52, ry + 22, 0xFFA08CC8, false);
                // 右侧状态标签
                String tag = selected >= 0 ? "装入 " + (selected == 0 ? "Q" : "E") : row[2];
                int tw = this.font.width(tag);
                g.drawString(this.font, tag, sx + SKILL_W - 12 - tw, ry + 26,
                        selected >= 0 ? 0xFF58C8D8 : 0xFF8A7AA8, false);
            }
        }

        // 底部固定三行说明
        int by = sy + TOTAL_H - 46;
        g.drawString(this.font, "装技能 = 该键改为触发技能", sx + 8, by, 0xFF9A86C0, false);
        g.drawString(this.font, "合体态一律让位给伙伴技能", sx + 8, by + 12, 0xFFD8B860, false);
        g.drawString(this.font, SscSkillView.installed()
                        ? (skills.isEmpty() ? "本形态暂无主动能力" : "点技能行装入选中的 Q / E")
                        : "未安装幻形者诅咒",
                sx + 8, by + 24, 0xFF8A7AA8, false);
    }

    /** 技能行图标：我们补的 16×16 技能图，按 1:1 整张采样画 32×32（UV 归一化按 32 算，否则会平铺成 2×2） */
    private void drawSkillIcon(GuiGraphics g, String skillId, int x, int y) {
        String key = SscSkillView.iconKey(skillId);
        try {
            net.minecraft.resources.ResourceLocation rl = new net.minecraft.resources.ResourceLocation(
                    "jiuwei", "textures/gui/ssc_skill/" + key + ".png");
            g.blit(rl, x, y, 0, 0, 32, 32, 32, 32);
        } catch (Throwable ignored) {
            // 贴图缺失不该把界面搞崩，留空即可
        }
    }

    private void drawToast(GuiGraphics g) {
        if (toast.isEmpty() || System.currentTimeMillis() > toastUntil) {
            return;
        }
        int w = this.font.width(toast) + 12;
        int x = px + LEFT_W / 2 - w / 2;
        int y = py + TOTAL_H + 12;
        g.fill(x, y, x + w, y + 16, 0xE0140C22);
        g.fill(x, y, x + w, y + 1, 0xFF6D45A8);
        g.drawString(this.font, toast, x + 6, y + 4, 0xFFEADCF8, false);
    }

    // ------------------------------------------------------------------ 交互

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        // 关闭仅认 ✕
        int cx = px + LEFT_W - 20;
        int cy = py + 4;
        if (mouseX >= cx && mouseX < cx + 14 && mouseY >= cy && mouseY < cy + 14) {
            onClose();
            return true;
        }
        // 点 Q/E 格：单击 = 选中；**双击 = 把槽里的东西卸下退回背包**
        for (int i = 0; i < 2; i++) {
            int sx = px + 12 + i * (CELL + 8);
            int sy = py + 26;
            if (inRect(mouseX, mouseY, sx, sy, CELL, CELL)) {
                boolean dbl = isDouble("slot" + i);
                if (dbl) {
                    if (TacticalClientState.filled(i)) {
                        TacticalClientState.requestClear(i);
                        say("已把 " + (i == 0 ? "Q" : "E") + " 槽的东西退回背包");
                    } else {
                        say((i == 0 ? "Q" : "E") + " 槽是空的");
                    }
                    return true;
                }
                selected = selected == i ? -1 : i;
                return true;
            }
        }
        // 点背包格：直接装进槽（先选中了哪个槽就装哪个，没选默认 Q）
        int idx = slotAt((int) mouseX, (int) mouseY);
        if (idx >= 0) {
            int which = selected >= 0 ? selected : 0;
            ItemStack stack = this.minecraft == null || this.minecraft.player == null
                    ? ItemStack.EMPTY : this.minecraft.player.getInventory().getItem(idx);
            if (stack.isEmpty()) {
                say("那一格是空的");
                return true;
            }
            TacticalClientState.requestEquipItem(which, idx);
            say("已装进 " + (which == 0 ? "Q" : "E") + " 槽");
            selected = -1;
            return true;
        }
        // 点技能行：直接装进槽（连它绑的 SSC 能力键一起存，按 Q/E 时按那个键代发）
        int row = skillRowAt((int) mouseX, (int) mouseY);
        if (row >= 0) {
            int which = selected >= 0 ? selected : 0;
            List<String[]> skills = SscSkillView.list();
            if (row < skills.size()) {
                String[] s = skills.get(row);
                TacticalClientState.requestEquipSkill(which, s[3], s[0], s[4]);
                say("已装入 " + (which == 0 ? "Q" : "E") + " 槽：" + s[0]);
                selected = -1;
                return true;
            }
        }
        // 点面板外空白：什么都不做（不关闭）
        return true;
    }

    /** 同一目标 300ms 内第二次点击算双击（双击后清零，避免三击被当成第二次双击） */
    private boolean isDouble(String target) {
        long now = System.currentTimeMillis();
        boolean dbl = target.equals(lastClickTarget) && now - lastClickAt <= DOUBLE_MS;
        lastClickTarget = dbl ? "" : target;
        lastClickAt = now;
        return dbl;
    }

    /** 槽内容的一行文字（技能写技能名，物品取显示名，空槽写"空"） */
    private String slotLabel(int which) {
        if (TacticalClientState.isEmpty(which)) {
            return "空";
        }
        if (TacticalClientState.isSkill(which)) {
            String n = TacticalClientState.skillName(which);
            return n.isEmpty() ? "技能" : n;
        }
        ItemStack s = TacticalClientState.stackOf(which);
        return s.isEmpty() ? "物品" : s.getHoverName().getString();
    }

    private void say(String text) {
        toast = text;
        toastUntil = System.currentTimeMillis() + 2000;
    }

    private boolean inRect(double mouseX, double mouseY, int x, int y, int w, int h) {
        return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
    }

    /** 鼠标在哪个背包格上（返回 items 索引，-1 = 不在） */
    private int slotAt(int mouseX, int mouseY) {
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 9; c++) {
                int sx = px + 12 + c * SLOT;
                int sy = py + 94 + r * SLOT;
                if (mouseX >= sx && mouseX < sx + SLOT && mouseY >= sy && mouseY < sy + SLOT) {
                    return 9 + r * 9 + c;
                }
            }
        }
        for (int c = 0; c < 9; c++) {
            int sx = px + 12 + c * SLOT;
            int sy = py + 94 + 3 * SLOT + 6;
            if (mouseX >= sx && mouseX < sx + SLOT && mouseY >= sy && mouseY < sy + SLOT) {
                return c;
            }
        }
        return -1;
    }

    private int skillRowAt(int mouseX, int mouseY) {
        int sx = px + LEFT_W + GAP;
        int count = Math.min(SscSkillView.list().size(), 5);
        for (int i = 0; i < count; i++) {
            int ry = py + 48 + i * 46;
            if (mouseX >= sx + 6 && mouseX < sx + SKILL_W - 6 && mouseY >= ry && mouseY < ry + 42) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public boolean isPauseScreen() {
        return true;
    }

    /** 只认 ESC（✕ 已单独处理） */
    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == 256) {
            onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    /** 点面板外空白不关：Screen 默认的 mouseClicked 已重写，这里再挡一层背景点击 */
    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }

    /** 刻意不画原版模糊背景：压暗底已经在 render 里自己画了（1.20.1 只有这一个签名） */
    @Override
    public void renderBackground(GuiGraphics g) {
    }
}
