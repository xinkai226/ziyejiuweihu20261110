package com.ziyete.jiuwei.client.ui;

import com.ziyete.jiuwei.compat.KillstreakCompat;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 连杀装载界面：三个槽位 + 奖励列表。
 *
 * <p>打开方式：对补给商人按住右键 2 秒（松开不再补给）。
 * 只做「写」：选完点保存，走 Killstreaks 自己的 SaveKillstreakLoadoutPayload。
 * 它当前的库存与进度读不到，所以界面里不显示次数，避免给错信息。
 */
@OnlyIn(Dist.CLIENT)
public final class StreakLoadoutScreen extends Screen {

    private static final int W = 360;
    private static final int H = 236;
    private static final int ROW_H = 20;
    private static final int SLOT_ROWS = 3;

    private final String[] slots = {"", "", ""};
    private final List<Map.Entry<String, String>> rewards = new ArrayList<>();
    private int selected = 0;
    private int scroll;
    private int left, top;
    private String status = "";
    private boolean confirmEmpty;

    public StreakLoadoutScreen(String slot1, String slot2, String slot3) {
        super(Component.literal("连杀装载"));
        this.slots[0] = slot1 == null ? "" : slot1;
        this.slots[1] = slot2 == null ? "" : slot2;
        this.slots[2] = slot3 == null ? "" : slot3;
        this.rewards.addAll(KillstreakCompat.REWARDS.entrySet());
    }

    @Override
    protected void init() {
        this.left = (this.width - W) / 2;
        this.top = (this.height - H) / 2;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, this.width, this.height, 0x66000000);

        g.fill(left, top, left + W, top + H, UiTheme.PANEL);
        frame(g, left, top, W, H);
        g.drawString(this.font, "连杀装载", left + 12, top + 10, UiTheme.ACCENT, false);
        g.drawString(this.font, "对补给商人按住右键 2 秒可以再进来", left + 84, top + 11, UiTheme.MUTED, false);

        if (!KillstreakCompat.installed()) {
            g.drawString(this.font, "未检测到 Killstreaks（killstreakcod），此界面不可用",
                    left + 12, top + 40, UiTheme.DANGER, false);
            super.render(g, mouseX, mouseY, partialTick);
            return;
        }

        int sx = left + 12;
        int sy = top + 30;
        g.drawString(this.font, "槽位（点击选中，右键清空）", sx, sy, UiTheme.MUTED, false);
        sy += 12;
        for (int i = 0; i < SLOT_ROWS; i++) {
            int y = sy + i * (ROW_H + 4);
            int bg = i == selected ? UiTheme.PANEL_HI : UiTheme.BG;
            g.fill(sx, y, sx + 300, y + ROW_H, bg);
            frameLine(g, sx, y, 300, ROW_H);
            String name = slots[i].isEmpty() ? "（空）" : KillstreakCompat.rewardName(slots[i]);
            g.drawString(this.font, (i + 1) + ". " + name, sx + 6, y + 6,
                    slots[i].isEmpty() ? UiTheme.MUTED : UiTheme.TEXT, false);
        }

        int rx = left + 12;
        int ry = sy + SLOT_ROWS * (ROW_H + 4) + 8;
        g.drawString(this.font, "可用奖励（点击装入选中槽位）", rx, ry - 12, UiTheme.MUTED, false);
        int rows = 6;
        int visible = rows * 3;
        int start = Math.min(scroll, Math.max(0, rewards.size() - visible));
        for (int k = 0; k < visible && start + k < rewards.size(); k++) {
            int i = start + k;
            int cx = rx + (k / rows) * 100;
            int cy = ry + (k % rows) * 15;
            boolean hover = mouseX >= cx && mouseX < cx + 96 && mouseY >= cy && mouseY < cy + 13;
            if (hover) {
                g.fill(cx, cy, cx + 96, cy + 13, UiTheme.PANEL_HI);
            }
            g.drawString(this.font, trim(KillstreakCompat.rewardName(rewards.get(i).getKey())),
                    cx + 2, cy + 3, UiTheme.TEXT, false);
        }

        int by = top + H - 28;
        if (!status.isEmpty()) {
            g.drawString(this.font, status, left + 12, by - 12,
                    status.startsWith("提示") ? UiTheme.GOLD : UiTheme.OK, false);
        }
        button(g, left + W - 150, by, 66, "保存", mouseX, mouseY);
        button(g, left + W - 78, by, 66, "关闭", mouseX, mouseY);

        super.render(g, mouseX, mouseY, partialTick);
    }

    private String trim(String s) {
        return this.font.width(s) <= 92 ? s : this.font.plainSubstrByWidth(s, 88) + "…";
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (!KillstreakCompat.installed()) {
            return super.mouseClicked(mx, my, button);
        }
        int sx = left + 12;
        int sy = top + 42;
        for (int i = 0; i < SLOT_ROWS; i++) {
            int y = sy + i * (ROW_H + 4);
            if (mx >= sx && mx < sx + 300 && my >= y && my < y + ROW_H) {
                if (button == 1) {
                    slots[i] = "";
                } else {
                    selected = i;
                }
                return true;
            }
        }
        int rx = left + 12;
        int ry = sy + SLOT_ROWS * (ROW_H + 4) + 8;
        int rows = 6;
        int visible = rows * 3;
        int start = Math.min(scroll, Math.max(0, rewards.size() - visible));
        for (int k = 0; k < visible && start + k < rewards.size(); k++) {
            int cx = rx + (k / rows) * 100;
            int cy = ry + (k % rows) * 15;
            if (mx >= cx && mx < cx + 96 && my >= cy && my < cy + 13) {
                slots[selected] = rewards.get(start + k).getKey();
                return true;
            }
        }
        int by = top + H - 28;
        if (mx >= left + W - 150 && mx < left + W - 84 && my >= by && my < by + 18) {
            // 连杀模组不对外暴露"当前装载"，读不到旧值，所以空槽会真的清空对应槽位。
            // 有空槽时先提示一次，第二次点击才真正写入。
            boolean hasEmpty = slots[0].isEmpty() || slots[1].isEmpty() || slots[2].isEmpty();
            if (hasEmpty && !confirmEmpty) {
                confirmEmpty = true;
                status = "提示：有空槽，保存会把对应槽位清空，再点一次「保存」确认";
                return true;
            }
            boolean ok = KillstreakCompat.sendLoadout(slots[0], slots[1], slots[2]);
            status = ok ? "已发送装载（由连杀模组服务端校验）" : "发送失败：连杀接口不可用";
            if (ok) {
                rememberSlots(slots[0], slots[1], slots[2]);
            }
            confirmEmpty = false;
            return true;
        }
        if (mx >= left + W - 78 && mx < left + W - 12 && my >= by && my < by + 18) {
            this.onClose();
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        scroll = Math.max(0, Math.min(rewards.size() - 1, scroll - (int) Math.signum(delta)));
        return true;
    }

    /** 已知的三个槽（写进 config/jiuwei-streak-slots.txt，重进游戏还在） */
    private static final java.nio.file.Path SLOT_FILE =
            java.nio.file.Path.of("config", "jiuwei-streak-slots.txt");
    private static String[] CACHE;

    public static void rememberSlots(String a, String b, String c) {
        CACHE = new String[]{a == null ? "" : a, b == null ? "" : b, c == null ? "" : c};
        save();
    }

    /** 第一次取的时候从文件读，读不到就是三个空槽 */
    public static String[] cachedSlots() {
        if (CACHE == null) {
            String[] arr = {"", "", ""};
            try {
                if (java.nio.file.Files.exists(SLOT_FILE)) {
                    java.util.List<String> lines = java.nio.file.Files.readAllLines(
                            SLOT_FILE, java.nio.charset.StandardCharsets.UTF_8);
                    for (int i = 0; i < 3 && i < lines.size(); i++) {
                        String t = lines.get(i).trim();
                        arr[i] = t.startsWith("#") ? "" : t;
                    }
                }
            } catch (Exception ignored) {
            }
            CACHE = arr;
        }
        return CACHE;
    }

    private static void save() {
        try {
            java.nio.file.Files.createDirectories(SLOT_FILE.getParent());
            java.nio.file.Files.writeString(SLOT_FILE,
                    "# 连杀轮盘三个槽（改这个文件也行，一行一个连杀 id）\n"
                            + CACHE[0] + "\n" + CACHE[1] + "\n" + CACHE[2],
                    java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception ignored) {
            // 写不进去就只在本次游戏里生效，不能让界面卡住
        }
    }

    private void frame(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + 1, UiTheme.BORDER);
        g.fill(x, y + h - 1, x + w, y + h, UiTheme.BORDER_SOFT);
        g.fill(x, y, x + 1, y + h, UiTheme.BORDER);
        g.fill(x + w - 1, y, x + w, y + h, UiTheme.BORDER_SOFT);
    }

    private void frameLine(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + 1, UiTheme.BORDER_SOFT);
        g.fill(x, y + h - 1, x + w, y + h, UiTheme.BORDER_SOFT);
    }

    private void button(GuiGraphics g, int x, int y, int w, String label, int mx, int my) {
        boolean hover = mx >= x && mx < x + w && my >= y && my < y + 18;
        g.fill(x, y, x + w, y + 18, hover ? UiTheme.PANEL_HI : UiTheme.BG);
        frameLine(g, x, y, w, 18);
        g.drawString(this.font, label, x + (w - this.font.width(label)) / 2, y + 5,
                hover ? UiTheme.ACCENT : UiTheme.TEXT, false);
    }
}
