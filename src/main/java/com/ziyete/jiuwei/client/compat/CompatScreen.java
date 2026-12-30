package com.ziyete.jiuwei.client.compat;

import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 兼容模组补齐界面：启动加载完（Mojang logo 那条进度条走完）后先出这个，关掉才进主菜单。
 *
 * <p>口径（已和玩家逐条定过）：
 * <ul>
 *   <li>三区固定：必要模组 / 主要玩法模组 / 推荐玩法</li>
 *   <li>所有项默认不勾，不勾就不下载、不写盘、不提示重启</li>
 *   <li>每行：图标 + 中文名 + 英文灰字 + "不装会少什么" + 当前版本 → 最新版本 + 勾选框；不显示体积</li>
 *   <li>只有风险项（会改到已装模组的 GeckoLib 版本替换）勾选时弹确认窗，其余项不弹</li>
 *   <li>点"开始安装"直接开始下载，不再二次确认</li>
 * </ul>
 */
public class CompatScreen extends Screen {

    // ---- 配色（MC 风格深色）----
    private static final int C_BACKDROP = 0xC8000000;
    private static final int C_PANEL = 0xF00E0E0E;
    private static final int C_PANEL_EDGE = 0xFF3A3A3A;
    private static final int C_PANEL_EDGE2 = 0xFF000000;
    private static final int C_TITLE = 0xFFFFD75E;
    private static final int C_TEXT = 0xFFF4F4F4;
    private static final int C_TEXT_DIM = 0xFF9A9A9A;
    private static final int C_TEXT_FAINT = 0xFF6E6E6E;
    private static final int C_DESC_WARN = 0xFFD2A85C;
    private static final int C_GREEN = 0xFF8FE07A;
    private static final int C_GREEN_DIM = 0xFF7CFF9B;
    private static final int C_ROW = 0x14FFFFFF;
    private static final int C_ROW_HOVER = 0x22FFFFFF;
    private static final int C_ROW_ON = 0x2A78BE5A;
    private static final int C_ROW_ON_EDGE = 0xFF4D7A3A;
    private static final int C_EDGE = 0xFF2F2F2F;
    private static final int C_NOTICE_BG = 0x38466E3C;
    private static final int C_NOTICE_EDGE = 0xFF6AA84F;
    private static final int C_BTN = 0xFF5A8F3E;
    private static final int C_BTN_HI = 0xFF6FA84E;
    private static final int C_BTN_LOW = 0xFF3F6B2B;
    private static final int C_BTN_OFF = 0xFF333333;

    private static final int ROW_H = 28;
    private static final int HEAD_H = 16;
    private static final int ICON = 18;

    /** 打开过就不在自动弹（由 {@link CompatAutoOpen} 控制）；命令打开时也会置位 */
    static boolean autoHandled = false;

    private final List<CompatEntry> entries = new ArrayList<>();
    private final Map<String, ResourceLocation> iconCache = new HashMap<>();

    private int panelX;
    private int panelY;
    private int panelW;
    private int panelH;

    private int listTop;
    private int listBottom;
    private int listW;

    private double scroll;

    // 风险确认窗
    private boolean riskOpen;
    private CompatEntry riskEntry;

    /** 装完是否已经切过完成页（静态：从完成页回到列表时别再弹一次） */
    static boolean doneHandled = false;
    /** 本次点"开始安装"排进队列的项数（用来算还有几项得去官网手动下） */
    private int queuedTotal;

    private int lastPhase = -1;
    private String toast;
    private long toastUntil;

    public CompatScreen() {
        super(Component.literal("兼容模组 · 按需补齐"));
    }

    /** 从命令/其它地方打开时留的入口 */
    public static void open() {
        var mc = net.minecraft.client.Minecraft.getInstance();
        mc.setScreen(new CompatScreen());
    }

    @Override
    protected void init() {
        CompatCatalog.refresh();
        entries.clear();
        entries.addAll(CompatCatalog.entries());

        panelW = Math.min(470, this.width - 24);
        panelH = Math.min(400, this.height - 20);
        panelX = (this.width - panelW) / 2;
        panelY = (this.height - panelH) / 2;

        int headH = 46;
        int footH = 56;
        listTop = panelY + headH;
        listBottom = panelY + panelH - footH;
        listW = panelW - 12;
        clampScroll();
    }

    // ---------------------------------------------------------------- 绘制

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // 不调 super.render：这个界面完全自绘（避免主菜单 panorama 背景盖掉深色面板）
        g.fill(0, 0, this.width, this.height, C_BACKDROP);

        drawPanel(g, mouseX, mouseY);
        drawHead(g);
        drawList(g, mouseX, mouseY);
        drawFoot(g, mouseX, mouseY);

        if (riskOpen) {
            drawRisk(g, mouseX, mouseY);
        }
        // 不靠 tick 判定：只要下载器报"全部完成"就切到独立完成页（自带不透明底板，不会被列表压住）
        if (!doneHandled
                && CompatDownloader.INSTANCE.phase() == CompatDownloader.Phase.FINISHED) {
            doneHandled = true;
            int saved = CompatDownloader.INSTANCE.doneCount();
            int pending = Math.max(0, queuedTotal - saved);
            if (this.minecraft != null) {
                this.minecraft.setScreen(new CompatDoneScreen(saved, pending));
            }
        }
        drawToast(g);
    }

    /** 一次性提示（复制成功、已开浏览器之类），2.5 秒后自己消失 */
    private void drawToast(GuiGraphics g) {
        if (toast == null || System.currentTimeMillis() > toastUntil) {
            return;
        }
        int w = this.font.width(toast) + 12;
        int x = (this.width - w) / 2;
        int y = panelY + panelH + 4;
        if (y + 14 > this.height - 2) {
            y = panelY + panelH - 18;
        }
        g.fill(x - 1, y - 1, x + w + 1, y + 13, 0xFF000000);
        g.fill(x, y, x + w, y + 12, 0xFF2A2A2A);
        g.fill(x, y, x + w, y + 1, 0xFF6A6A6A);
        g.drawString(this.font, toast, x + 6, y + 3, 0xFFE8E8E8, false);
    }

    private void drawPanel(GuiGraphics g, int mx, int my) {
        g.fill(panelX - 3, panelY - 3, panelX + panelW + 3, panelY + panelH + 3, C_PANEL_EDGE2);
        g.fill(panelX, panelY, panelX + panelW, panelY + panelH, C_PANEL_EDGE);
        g.fill(panelX + 2, panelY + 2, panelX + panelW - 2, panelY + panelH - 2, C_PANEL);
    }

    private void drawHead(GuiGraphics g) {
        int x = panelX + 10;
        g.drawString(this.font, "兼容模组 · 按需补齐", x, panelY + 9, C_TITLE, true);
        String sub = "九尾 Jiuwei Fox · 1.20.1 Forge";
        g.drawString(this.font, sub, panelX + panelW - 10 - this.font.width(sub), panelY + 11, C_TEXT_FAINT, false);

        // 提示条
        int nY = panelY + 25;
        int nH = 15;
        g.fill(panelX + 6, nY, panelX + panelW - 6, nY + nH, C_NOTICE_BG);
        g.fill(panelX + 6, nY, panelX + 8, nY + nH, C_NOTICE_EDGE);
        String note = "以下全部是可选项，一个都不勾也能正常进游戏，只是对应玩法会少一部分。";
        g.drawString(this.font, trim(note, panelW - 34), panelX + 12, nY + 4, 0xFFCFD8C4, false);
    }

    private void drawList(GuiGraphics g, int mx, int my) {
        int x = panelX + 6;
        int y = listTop;
        int bottom = listBottom;

        g.enableScissor(x, listTop, x + listW, bottom);
        y -= (int) scroll;

        CompatEntry.Section last = null;
        for (CompatEntry e : entries) {
            if (last != e.section()) {
                last = e.section();
                if (y + HEAD_H > listTop - 2) {
                    drawSectionHead(g, x, y, e.section());
                }
                y += HEAD_H;
            }
            if (y + ROW_H > listTop - 4 && y < bottom + 2) {
                drawRow(g, x, y, e, mx, my);
            }
            y += ROW_H + 2;
        }
        g.disableScissor();

        // 滚动条
        int contentH = contentHeight();
        int viewH = bottom - listTop;
        if (contentH > viewH) {
            int trackX = panelX + panelW - 5;
            g.fill(trackX, listTop, trackX + 2, bottom, 0xFF1A1A1A);
            int thumbH = Math.max(12, (int) ((float) viewH / contentH * viewH));
            int maxScroll = Math.max(1, contentH - viewH);
            int thumbY = listTop + (int) ((float) scroll / maxScroll * (viewH - thumbH));
            g.fill(trackX, thumbY, trackX + 2, thumbY + thumbH, 0xFF6A6A6A);
        }
    }

    private void drawSectionHead(GuiGraphics g, int x, int y, CompatEntry.Section s) {
        g.drawString(this.font, s.label, x + 2, y + 4, C_TITLE, true);
        String note = s.note;
        g.drawString(this.font, note, x + listW - 6 - this.font.width(note), y + 5, C_TEXT_FAINT, false);
        g.fill(x + 1, y + HEAD_H - 2, x + listW - 2, y + HEAD_H - 1, 0xFF3A3A3A);
    }

    private void drawRow(GuiGraphics g, int x, int y, CompatEntry e, int mx, int my) {
        boolean hover = mx >= x && mx < x + listW && my >= y && my < y + ROW_H;
        int bg = e.checked ? C_ROW_ON : (hover && e.selectable() ? C_ROW_HOVER : C_ROW);
        g.fill(x, y, x + listW, y + ROW_H, bg);
        g.fill(x, y, x + listW, y + 1, e.checked ? C_ROW_ON_EDGE : C_EDGE);
        g.fill(x, y + ROW_H - 1, x + listW, y + ROW_H, e.checked ? C_ROW_ON_EDGE : C_EDGE);

        // 图标
        int ix = x + 4;
        int iy = y + (ROW_H - ICON) / 2;
        drawIcon(g, e, ix, iy);

        // 文本区
        int tx = ix + ICON + 5;
        int rightLimit = x + listW - 108;
        int nameColor = e.checked ? 0xFFFFFFFF : C_TEXT;
        g.drawString(this.font, trim(e.displayName(), rightLimit - tx - 4), tx, y + 5, nameColor, true);

        // 描述：支持"不装 → xxx"这种前面带警示色的写法
        String desc = e.desc == null ? "" : e.desc;
        int descColor = desc.startsWith("不装") ? C_DESC_WARN : C_TEXT_DIM;
        g.drawString(this.font, trim(desc, rightLimit - tx - 2), tx, y + 16, descColor, false);

        // 英文名（中文名右边留白够就画）
        String en = e.en == null ? "" : e.en;
        int nameW = this.font.width(e.displayName());
        if (!en.isBlank() && tx + nameW + 6 < rightLimit) {
            g.drawString(this.font, trim(en, rightLimit - (tx + nameW + 6)), tx + nameW + 6, y + 6, C_TEXT_FAINT, false);
        }

        // 右侧：版本两行
        int verRight = x + listW - 40;
        drawVersions(g, e, verRight, y);

        // 浏览器下载小按钮：点了用系统浏览器直接下这一项的官方直链（不经本模组）
        int linkX = x + listW - 34;
        int linkY = y + (ROW_H - 10) / 2;
        drawLinkButton(g, e, linkX, linkY, mx, my);

        // 勾选框
        int boxX = x + listW - 15;
        int boxY = y + (ROW_H - 10) / 2;
        drawCheckBox(g, e, boxX, boxY);

        // 下载中：在行底部画细进度
        if (e.progress >= 0f && e.progress < 1f && CompatDownloader.INSTANCE.current() == e) {
            g.fill(x, y + ROW_H - 2, x + (int) (listW * e.progress), y + ROW_H - 1, C_GREEN);
        }

        // 单行错误
        if (e.error != null) {
            String err = "失败：" + e.error;
            g.drawString(this.font, trim(err, rightLimit - tx), tx, y + 22, 0xFFE06060, false);
        }
    }

    private void drawIcon(GuiGraphics g, CompatEntry e, int x, int y) {
        g.fill(x - 1, y - 1, x + ICON + 1, y + ICON + 1, 0xFF000000);
        ResourceLocation rl = iconOf(e);
        if (rl != null) {
            g.blit(rl, x, y, ICON, ICON, 0f, 0f, 128, 128, 128, 128);
        } else {
            // 没图标的项：深色块 + 首字
            g.fill(x, y, x + ICON, y + ICON, 0xFF2A3A2A);
            String ch = e.displayName().isEmpty() ? "?" : e.displayName().substring(0, 1);
            g.drawString(this.font, ch, x + (ICON - this.font.width(ch)) / 2, y + 6, 0xFFBBBBBB, false);
        }
    }

    private void drawVersions(GuiGraphics g, CompatEntry e, int right, int y) {
        String line1;
        String line2;
        int c2;
        switch (e.status) {
            case UP_TO_DATE -> {
                line1 = e.bundled != null ? ("已内置 v" + e.bundled) : ("当前 " + e.installedVersion);
                line2 = "已是最新";
                c2 = C_GREEN_DIM;
            }
            case OUTDATED -> {
                line1 = "当前 " + e.installedVersion;
                line2 = "可更新到 " + e.latestVersion;
                c2 = C_GREEN;
            }
            case NOT_INSTALLED -> {
                line1 = "未安装";
                line2 = "可安装 " + e.latestVersion;
                c2 = C_GREEN;
            }
            default -> {
                line1 = e.installedVersion != null ? ("当前 " + e.installedVersion) : "未安装";
                line2 = e.downloadable() ? "点『下』用浏览器" : (e.hasPage() ? "点『网』开官网" : "暂无来源");
                c2 = C_TEXT_FAINT;
            }
        }
        g.drawString(this.font, rightAligned(line1, right), right - this.font.width(line1), y + 5, C_TEXT_DIM, false);
        g.drawString(this.font, rightAligned(line2, right), right - this.font.width(line2), y + 16, c2, false);
    }

    private String rightAligned(String s, int right) {
        return s;
    }

    /** 行内小按钮：有直链就「下」（浏览器直接下），没直链但有官网页就「网」（开官网），都没有就灰掉 */
    private void drawLinkButton(GuiGraphics g, CompatEntry e, int x, int y, int mx, int my) {
        boolean direct = e.downloadable();
        boolean pageOnly = !direct && e.hasPage();
        boolean can = direct || pageOnly;
        boolean hover = can && mx >= x && mx < x + 10 && my >= y && my < y + 10;

        g.fill(x - 1, y - 1, x + 11, y + 11, 0xFF000000);
        int bg;
        if (!can) {
            bg = 0xFF161616;
        } else if (hover) {
            bg = direct ? 0xFF3B6B2C : 0xFF2F4A63;
        } else {
            bg = 0xFF242424;
        }
        g.fill(x, y, x + 10, y + 10, bg);
        g.fill(x, y, x + 10, y + 1, can ? 0xFF6A6A6A : 0xFF2A2A2A);

        String t = direct ? "下" : (pageOnly ? "网" : "—");
        int color;
        if (!can) {
            color = 0xFF555555;
        } else if (hover) {
            color = 0xFFFFFFFF;
        } else {
            color = direct ? 0xFF9BE07A : 0xFF8AB4D8;
        }
        g.drawString(this.font, t, x + (10 - this.font.width(t)) / 2 + 1, y + 1, color, false);
    }

    private void drawCheckBox(GuiGraphics g, CompatEntry e, int x, int y) {
        boolean on = e.checked;
        boolean can = e.selectable();
        int bg = !can ? 0xFF141414 : (on ? 0xFF2F4D24 : 0xFF1A1A1A);
        g.fill(x - 1, y - 1, x + 9, y + 9, 0xFF000000);
        g.fill(x, y, x + 8, y + 8, bg);
        g.fill(x, y, x + 8, y + 1, can ? 0xFF6A6A6A : 0xFF3A3A3A);
        g.fill(x, y + 7, x + 8, y + 8, can ? 0xFF3A3A3A : 0xFF242424);
        if (on && can) {
            g.fill(x + 2, y + 3, x + 4, y + 6, 0xFF9BE07A);
            g.fill(x + 4, y + 4, x + 6, y + 7, 0xFF9BE07A);
            g.fill(x + 3, y + 4, x + 5, y + 6, 0xFF9BE07A);
        }
    }

    private void drawFoot(GuiGraphics g, int mx, int my) {
        int footY = panelY + panelH - 56;
        g.fill(panelX + 6, footY, panelX + panelW - 6, footY + 1, 0xFF3A3A3A);

        CompatDownloader dl = CompatDownloader.INSTANCE;

        if (dl.isRunning()) {
            // 第一行：状态文字 + 取消按钮
            String msg = dl.message();
            if (msg == null || msg.isBlank()) {
                msg = "下载中…";
            }
            g.drawString(this.font, trim(msg, panelW - 132), panelX + 10, footY + 7, C_TEXT, false);
            button(g, panelX + panelW - 100, footY + 4, 92, 18, "取消下载", mx, my, true, true);

            // 进度条
            int barX = panelX + 10;
            int barW = panelW - 20;
            int barY = footY + 26;
            g.fill(barX, barY, barX + barW, barY + 7, 0xFF1A1A1A);
            g.fill(barX, barY, barX + barW, barY + 1, 0xFF3A3A3A);
            long total = dl.total();
            long got = dl.got();
            float p = total > 0 ? Math.min(1f, (float) got / (float) total) : 0f;
            if (p > 0f) {
                g.fill(barX + 1, barY + 1, barX + 1 + (int) ((barW - 2) * p), barY + 6, C_GREEN);
            }

            // 第二行：已下/总 · 速度 · 剩余时间 ·（续传/代理）
            StringBuilder sb = new StringBuilder();
            sb.append(CompatDownloader.mb(got));
            if (total > 0) {
                sb.append(" / ").append(CompatDownloader.mb(total));
            }
            String sp = CompatDownloader.speedText(dl.speed());
            if (!sp.isEmpty()) {
                sb.append("  ·  ").append(sp);
            }
            if (total > 0) {
                sb.append("  ·  ").append(CompatDownloader.etaText(dl.etaSeconds()));
                sb.append("  ·  ").append((int) (p * 100)).append('%');
            }
            if (dl.resumed()) {
                sb.append("  ·  续传");
            }
            String proxy = dl.proxyNote();
            if (proxy != null && !proxy.isBlank()) {
                sb.append("  ·  代理 ").append(proxy);
            }
            g.drawString(this.font, trim(sb.toString(), barW), barX, footY + 37, C_TEXT_DIM, false);
            return;
        }

        int checked = checkedCount();
        String hint = switch (dl.phase()) {
            case FINISHED -> "全部下载完成 · 重启游戏后生效";
            case PARTIAL_FAILED -> dl.message();
            case CANCELLED -> dl.message();
            default -> checked > 0
                    ? "点右边开始下载；行里的『下』= 交给浏览器下这一项"
                    : "没勾任何项，点左下跳过直接进游戏；行里的『下』= 浏览器直接下";
        };
        int hintColor = dl.phase() == CompatDownloader.Phase.FINISHED ? C_GREEN_DIM : C_TEXT_DIM;
        g.drawString(this.font, trim(hint, panelW - 20), panelX + 10, footY + 5, hintColor, false);

        // 左下：跳过（唯一"离开这个界面"的按钮，点空白不再关闭）
        button(g, panelX + 8, footY + 22, 96, 20, "跳过，进游戏", mx, my, true, true);
        // 复制链接：勾选项的直链一次性丢到剪贴板，玩家可以粘到自己惯用的下载器
        button(g, panelX + 110, footY + 22, 78, 20, "复制链接", mx, my, true, true);

        boolean canStart = checked > 0;
        button(g, panelX + panelW - 106, footY + 22, 98, 20,
                canStart ? ("开始安装 · " + checked + " 项") : "开始安装",
                mx, my, canStart, false);
    }

    // ---------------------------------------------------------------- 风险窗

    private void drawRisk(GuiGraphics g, int mx, int my) {
        int w = Math.min(300, panelW - 40);
        int h = 96;
        int x = (this.width - w) / 2;
        int y = (this.height - h) / 2;
        g.fill(x - 2, y - 2, x + w + 2, y + h + 2, 0xFF000000);
        g.fill(x, y, x + w, y + h, 0xFF181818);
        g.fill(x, y, x + w, y + 1, 0xFF4A4A4A);
        g.fill(x, y + h - 1, x + w, y + h, 0xFF4A4A4A);

        g.drawString(this.font, "确认要升级 GeckoLib？", x + 10, y + 9, C_TITLE, true);
        String l1 = "会用官方 " + (riskEntry == null ? "新版" : riskEntry.latestVersion) + " 替换 mods 里的外部文件。";
        String l2 = "如果别的模组依赖旧版，可能加载失败。建议先备份 mods。";
        g.drawString(this.font, trim(l1, w - 20), x + 10, y + 26, C_TEXT, false);
        g.drawString(this.font, trim(l2, w - 20), x + 10, y + 38, C_TEXT_DIM, false);

        int by = y + h - 28;
        if (button(g, x + 10, by, 100, 20, "仍然升级", mx, my, true, false)) {
            // 只是 hover；点击在 mouseClicked 处理
        }
        if (button(g, x + w - 110, by, 100, 20, "取消", mx, my, true, true)) {
            // 同上
        }
    }

    // ---------------------------------------------------------------- 自绘按钮

    /** 画一个 MC 风格按钮，返回是否悬停 */
    private boolean button(GuiGraphics g, int x, int y, int w, int h, String label,
                           int mx, int my, boolean enabled, boolean secondary) {
        boolean hover = mx >= x && mx < x + w && my >= y && my < y + h;
        int base = !enabled ? C_BTN_OFF : (secondary ? 0xFF4A4A4A : C_BTN);
        int hi = !enabled ? 0xFF3A3A3A : (secondary ? 0xFF5A5A5A : C_BTN_HI);
        int low = !enabled ? 0xFF242424 : (secondary ? 0xFF363636 : C_BTN_LOW);

        g.fill(x, y, x + w, y + h, 0xFF000000);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, low);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 3, hover && enabled ? hi : base);
        g.fill(x + 1, y + 1, x + w - 1, y + 2, hover && enabled ? 0xFFFFFFFF : 0x40FFFFFF);
        int tc = enabled ? 0xFFFFFFFF : 0xFF808080;
        g.drawString(this.font, label, x + (w - this.font.width(label)) / 2, y + (h - 8) / 2, tc, true);
        return hover;
    }

    // ---------------------------------------------------------------- 交互

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        int contentH = contentHeight();
        int viewH = listBottom - listTop;
        if (contentH > viewH) {
            scroll -= delta * 18;
            clampScroll();
            return true;
        }
        return false;
    }

    private void clampScroll() {
        int contentH = contentHeight();
        int viewH = listBottom - listTop;
        double max = Math.max(0, contentH - viewH);
        if (scroll < 0) {
            scroll = 0;
        }
        if (scroll > max) {
            scroll = max;
        }
    }

    private int contentHeight() {
        int h = 0;
        CompatEntry.Section last = null;
        for (CompatEntry e : entries) {
            if (last != e.section()) {
                last = e.section();
                h += HEAD_H;
            }
            h += ROW_H + 2;
        }
        return h + 4;
    }

    @Override
    public boolean mouseClicked(double pMouseX, double pMouseY, int button) {
        int mx = (int) pMouseX;
        int my = (int) pMouseY;

        if (riskOpen) {
            int w = Math.min(300, panelW - 40);
            int h = 96;
            int x = (this.width - w) / 2;
            int y = (this.height - h) / 2;
            int by = y + h - 28;
            // 仍然升级
            if (inRect(mx, my, x + 10, by, 100, 20)) {
                if (riskEntry != null && riskEntry.selectable()) {
                    riskEntry.checked = true;
                }
                riskOpen = false;
                riskEntry = null;
                return true;
            }
            // 取消
            if (inRect(mx, my, x + w - 110, by, 100, 20)) {
                riskOpen = false;
                riskEntry = null;
                return true;
            }
            return true;
        }

        CompatDownloader dl = CompatDownloader.INSTANCE;

        int footY = panelY + panelH - 56;
        if (dl.isRunning()) {
            if (inRect(mx, my, panelX + panelW - 100, footY + 4, 92, 18)) {
                dl.cancel();
                return true;
            }
            return true;
        }
        if (inRect(mx, my, panelX + 8, footY + 22, 96, 20)) {
            onClose();
            return true;
        }
        if (inRect(mx, my, panelX + 110, footY + 22, 78, 20)) {
            copyLinks();
            return true;
        }
        if (inRect(mx, my, panelX + panelW - 106, footY + 22, 98, 20)) {
            List<CompatEntry> picked = new ArrayList<>();
            for (CompatEntry e : entries) {
                if (e.checked && e.selectable()) {
                    picked.add(e);
                }
            }
            if (!picked.isEmpty()) {
                doneHandled = false;
                queuedTotal = picked.size();
                dl.start(picked);
            }
            return true;
        }

        // 列表行
        int x = panelX + 6;
        int y = listTop - (int) scroll;
        CompatEntry.Section last = null;
        for (CompatEntry e : entries) {
            if (last != e.section()) {
                last = e.section();
                y += HEAD_H;
            }
            int rowTop = y;
            if (mx >= x && mx < x + listW && my >= rowTop && my < rowTop + ROW_H) {
                if (my < listBottom && my > listTop) {
                    // 先判右侧的『下』小按钮（用浏览器直下这一项），别误当成勾选
                    if (mx >= x + listW - 34 && mx < x + listW - 24) {
                        openDirect(e);
                    } else {
                        toggle(e);
                    }
                }
                return true;
            }
            y += ROW_H + 2;
        }

        // 点空白一律不关闭：只有左下"跳过，进游戏"或 ESC 才离开，免得点几下就误进了主菜单
        return super.mouseClicked(pMouseX, pMouseY, button);
    }

    private void toggle(CompatEntry e) {
        if (!e.selectable()) {
            // 不可勾：有官网就跳过去
            if (e.page != null && !e.page.isBlank()) {
                openPage(e.page);
                toast("已在浏览器打开官网");
            } else {
                toast("这项官网地址还没核实，先跳过");
            }
            return;
        }
        if (e.checked) {
            e.checked = false;
            return;
        }
        if (e.risk) {
            riskEntry = e;
            riskOpen = true;
            return;
        }
        e.checked = true;
    }

    private static void openPage(String url) {
        try {
            Util.getPlatform().openUri(url);
        } catch (Throwable ignored) {
        }
    }

    /** 行上的『下』/『网』：有直链就用浏览器直下，没直链但有官网页就开官网 */
    private void openDirect(CompatEntry e) {
        if (e.downloadable()) {
            openPage(e.url);
            toast("已在浏览器打开直链：" + e.fileName);
            return;
        }
        if (e.hasPage()) {
            openPage(e.page);
            toast("这项没有直链，已打开官网，手动下载即可");
            return;
        }
        toast("这一项还没有可用来源");
    }

    /** 把勾选项目的直链一次性放进剪贴板（没勾就放所有能下的项） */
    private void copyLinks() {
        List<CompatEntry> picked = new ArrayList<>();
        for (CompatEntry e : entries) {
            if (e.downloadable() && (e.checked || checkedCount() == 0)) {
                picked.add(e);
            }
        }
        if (picked.isEmpty()) {
            toast("没有可下载的链接");
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (CompatEntry e : picked) {
            for (String u : e.urls()) {
                sb.append(u).append('\n');
                break;  // 只复制主直链，备用地址不必让玩家看
            }
        }
        String text = sb.toString().trim();
        if (this.minecraft != null) {
            this.minecraft.keyboardHandler.setClipboard(text);
        }
        toast("已复制 " + picked.size() + " 条直链，粘到浏览器或下载器即可");
    }

    private void toast(String msg) {
        this.toast = msg;
        this.toastUntil = System.currentTimeMillis() + 2500;
    }

    private int checkedCount() {
        int n = 0;
        for (CompatEntry e : entries) {
            if (e.checked && e.selectable()) {
                n++;
            }
        }
        return n;
    }

    private static boolean inRect(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == 256) { // ESC
            if (riskOpen) {
                riskOpen = false;
                riskEntry = null;
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void onClose() {
        CompatAutoOpen.markHandled();
        if (this.minecraft != null) {
            this.minecraft.setScreen(new TitleScreen());
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void tick() {
        // 下载状态变了就清一下旧的勾选里的错误提示
        int phase = CompatDownloader.INSTANCE.phase().ordinal();
        if (phase != lastPhase) {
            lastPhase = phase;
            if (CompatDownloader.INSTANCE.phase() == CompatDownloader.Phase.FINISHED) {
                CompatCatalog.refresh();
                this.rebuild();
            }
        }
    }

    private void rebuild() {
        this.clearWidgets();
        this.init();
    }

    // ---------------------------------------------------------------- 小工具

    private ResourceLocation iconOf(CompatEntry e) {
        String icon = e.icon;
        if (icon == null || icon.isBlank()) {
            return null;
        }
        return iconCache.computeIfAbsent(icon, k -> new ResourceLocation("jiuwei", "textures/compat/" + k + ".png"));
    }

    /** 按像素宽度截断并加省略号 */
    private String trim(String s, int maxWidth) {
        if (s == null) {
            return "";
        }
        if (maxWidth <= 0) {
            return "";
        }
        if (this.font.width(s) <= maxWidth) {
            return s;
        }
        String cut = this.font.plainSubstrByWidth(s, Math.max(0, maxWidth - this.font.width("…")));
        return cut + "…";
    }
}
