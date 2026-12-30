package com.ziyete.jiuwei.client.chat;

import com.ziyete.jiuwei.client.music.LocalMusicLibrary;
import com.ziyete.jiuwei.client.music.MusicConfig;
import com.ziyete.jiuwei.client.music.MusicEngine;
import com.ziyete.jiuwei.client.music.MusicTrack;
import com.ziyete.jiuwei.client.music.NeteaseQr;
import com.ziyete.jiuwei.client.music.NeteaseWeb;
import com.ziyete.jiuwei.client.music.QrRenderer;
import com.ziyete.jiuwei.client.music.RadioBrowser;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * 交互态：按 T 展开。聊天和播放器是「同一个面板」，不是两套界面：
 *
 *   顶条        ♪ 歌名 · 歌手       进度   ⏮ ⏸ ⏭ ✕   ← 永远在
 *   音源行      [本地][电台][网易云]        音量 60     ← 只在音乐模式
 *   搜索行      [搜索框] [搜索] [填Key]                ← 只在音乐模式
 *   列表区      歌曲列表 / 聊天消息（二选一占主区）
 *   消息尾巴    音乐模式下固定露出最后 2 行聊天          ← 合并的关键
 *   输入行      [输入框]                    [发送]
 *   底按钮      [全部][音乐]        Tab 切频道 · Esc 关闭
 *
 * 所有纵坐标都从 py()/ph() 推出来，屏幕越小行数越少，绝不互相压。
 */
public class JiuweiChatScreen extends Screen {

    private static final int MAX_W = 352;
    private static final int MAX_H = 220;
    private static final int BAR_H = 18;
    private static final int SRC_H = 15;
    private static final int SEARCH_H = 17;
    private static final int MSG_H = 10;
    private static final int ROW_H = 12;

    private EditBox input;
    private EditBox search;
    private int scroll;
    private int musicScroll;

    // ---- 命令补全（0.4.193）----
    // 面板是自绘的，原版 CommandSuggestions 用不上；这里直接拿客户端同步下来的命令树，
    // 用 brigadier 的 parse + getCompletionSuggestions 自己算候选（子命令、参数都能列），
    // 再按"当前节点路径"配一版中文注释。
    private final List<String> suggestions = new ArrayList<>();
    /** 每条候选在输入框文本里的替换区间（v 坐标）；null = 替换 "/" 之后的整段 */
    private final List<int[]> suggestRanges = new ArrayList<>();
    private boolean suggestVisible;
    private int suggestIndex;
    /** 列表滚动到的第一行（候选超过可见行数时用） */
    private int suggestScroll;
    /** 上次算补全时的输入原文：只有文字变了才把选中项复位 */
    private String suggestQuery = "";
    /** 当前已匹配到的命令路径，例如 "jiuwei map"，用来查中文注释、拼显示文本 */
    private String suggestBase = "";

    private final List<MusicTrack> results = new ArrayList<>();
    private int sourceTab = 1;
    private String status = "";
    /** 正在等玩家粘贴网易云 Cookie */
    private boolean fillCookie;
    /** 正在显示扫码登录 */
    private boolean qrMode;
    /** 点了「播第一条」但列表还在探测：等列表到位后自动播 */
    private boolean pendingFirst;

    public JiuweiChatScreen() {
        super(Component.literal("九尾聊天"));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ------------------------------------------------------------ 布局

    /** 宽度不超过屏宽 58%：GUI 缩放调大时面板不会横跨整块屏幕把别的 HUD 全压住 */
    private int pw() {
        int cap = Math.max(176, (int) (this.width * 0.58));
        return Math.min(Math.min(MAX_W, this.width - 12), cap);
    }

    /** 高度不超过屏高 72% */
    private int ph() {
        int cap = Math.max(104, (int) (this.height * 0.72));
        return Math.min(Math.min(MAX_H, this.height - ChatPanelHud.STATUS_BAR_H - 8), cap);
    }

    /** 停靠位置：0 左下 · 1 右下 · 2 左上 · 3 右中（默认右中，避开左下角的队友/多人 HUD） */
    private int corner() { return MusicConfig.get().panelCorner; }

    private int px() {
        int w = pw();
        return switch (corner()) {
            case 1, 3 -> Math.max(4, this.width - w - 6);
            default -> 6;
        };
    }

    private int py() {
        int h = ph();
        return switch (corner()) {
            case 2 -> 8;
            case 3 -> Math.max(4, (this.height - h) / 2);
            default -> Math.max(4, this.height - h - ChatPanelHud.STATUS_BAR_H);
        };
    }

    private boolean musicMode() { return ChatScreenState.musicPanelOpen(); }

    private int srcY() { return py() + BAR_H; }

    private int searchY() { return srcY() + SRC_H; }

    /** 搜索状态单独占一行，别和列表首行压在一起 */
    private int statusH() {
        if (!musicMode() || qrMode) return 0;
        return (status != null && !status.isEmpty()) ? 10 : 0;
    }

    private int contentTop() {
        return musicMode() ? searchY() + SEARCH_H + statusH() : py() + BAR_H;
    }

    private int inputY() { return py() + ph() - 46; }

    private int footY() { return py() + ph() - 26; }

    private int contentBottom() { return inputY() - 6; }

    /** 音乐模式下消息尾巴的高度：固定 2 行，让聊天始终露在播放器下面（扫码层要整块地方，先收起） */
    private int tailH() { return (musicMode() && !qrMode) ? MSG_H * 2 : 0; }

    private int listBottom() { return contentBottom() - tailH(); }

    private int listRows() { return Math.max(0, (listBottom() - contentTop()) / ROW_H); }

    private int msgTop() { return musicMode() ? listBottom() : contentTop(); }

    private int msgRows() { return Math.max(1, (contentBottom() - msgTop()) / MSG_H); }

    @Override
    protected void init() {
        int x = px(), w = pw();

        input = new EditBox(this.font, x + 8, inputY(), w - 76, 14, Component.literal("说点什么…"));
        input.setBordered(false);
        input.setMaxLength(512);
        this.addRenderableWidget(input);
        input.setFocused(true);
        this.setInitialFocus(input);

        search = new EditBox(this.font, x + 8, searchY(), w - 176, 12, Component.literal("搜索…"));
        search.setBordered(false);
        search.setMaxLength(80);
        this.addRenderableWidget(search);
        search.setVisible(musicMode());

        if (musicMode() && results.isEmpty()) {
            loadSource(sourceTab);
        }
    }

    // ------------------------------------------------------------ 数据

    private void loadSource(int tab) {
        sourceTab = tab;
        results.clear();
        musicScroll = 0;
        status = "加载中…";
        final String kw = search == null ? "" : search.getValue();
        CompletableFuture.runAsync(() -> {
            List<MusicTrack> got;
            if (tab == 0) got = LocalMusicLibrary.scan();
            else if (tab == 1) {
                String k = kw == null ? "" : kw.trim();
                if (k.startsWith("http://") || k.startsWith("https://")) {
                    // 直接粘一个网络音乐/电台地址：不查目录，直接播
                    List<MusicTrack> one = new java.util.ArrayList<>();
                    one.add(MusicTrack.radio("自定义地址", k, "", "MP3"));
                    got = one;
                } else {
                    // 内置台先放上去：目录连不上 / 探测全被剔除时，列表也不会空
                    List<MusicTrack> list = new java.util.ArrayList<>(RadioBrowser.builtin());
                    try {
                        list.addAll(RadioBrowser.search(k, 25));
                    } catch (Exception e) {
                        RadioBrowser.lastError = "电台目录异常：" + e.getClass().getSimpleName();
                    }
                    got = list;
                }
            } else got = NeteaseWeb.search(kw == null || kw.isEmpty() ? "热门" : kw, 25);
            List<MusicTrack> f = got;
            String radioErr = RadioBrowser.lastError;
            boolean fromCache = RadioBrowser.lastFromCache;
            net.minecraft.client.Minecraft.getInstance().execute(() -> {
                results.clear();
                results.addAll(f);
                status = f.isEmpty() ? "没有结果" : ("共 " + f.size() + " 条");
                if (tab == 1) {
                    if (f.isEmpty() && radioErr != null && !radioErr.isEmpty()) status = radioErr;
                    else if (fromCache) status = "共 " + f.size() + " 条（目录连不上，用的是上次缓存）";
                    else if (RadioBrowser.lastFiltered > 0)
                        status = "共 " + f.size() + " 条（已剔除 " + RadioBrowser.lastFiltered + " 个播不了的台）";                }
                if (tab == 2 && !NeteaseWeb.loggedIn()) {
                    status = (f.isEmpty() ? "没有结果" : "共 " + f.size() + " 条")
                            + " · 未登录：点「扫码」或「粘Cookie」";
                }
                if (pendingFirst && !results.isEmpty()) {
                    pendingFirst = false;
                    playFirst();
                }
            });
        });
    }

    // ------------------------------------------------------------ 渲染

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        int x = px(), y = py(), w = pw(), h = ph();

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        // 70% 黑：身后的世界能透出来，文字仍然看得清
        g.fill(x, y, x + w, y + h, 0xB40A0D13);
        g.fill(x, y, x + w, y + 1, 0x884FA3FF);

        renderBar(g, x, y, w, mouseX, mouseY);

        NeteaseQr.tick();
        if (musicMode()) {
            renderSourceRow(g, x, w, mouseX, mouseY);
            renderSearchRow(g, x, w, mouseX, mouseY);
            if (qrMode) renderQr(g, x, w, mouseX, mouseY);
            else renderList(g, x, w, mouseX, mouseY);
        }
        renderMessages(g, x, w, mouseX, mouseY);

        // 输入行
        refreshSuggestions();
        g.fill(x + 4, inputY() - 3, x + w - 68, inputY() + 14,
                fillCookie ? 0x55FFAA33 : 0x33FFFFFF);
        drawButton(g, x + w - 64, inputY() - 3, 60, 17, fillCookie ? "保存" : "发送", mouseX, mouseY,
                fillCookie ? 0xFFB7791F : 0xFF2E7D32);
        if (null != input) input.setY(inputY() - 2);
        renderSuggestions(g, x, w);

        // 底部按钮行：[全部][队伍] 是两个独立频道按钮，点哪个就发到哪个
        boolean allOn = ChatScreenState.channel() == ChatStore.Channel.ALL;
        drawButton(g, x + 6, footY(), 40, 14, "全部", mouseX, mouseY,
                allOn ? 0xFF2E7D32 : 0xFF37474F);
        drawButton(g, x + 50, footY(), 40, 14, "队伍", mouseX, mouseY,
                allOn ? 0xFF37474F : 0xFF2E7D32);
        drawButton(g, x + 94, footY(), 36, 14, musicMode() ? "聊天" : "音乐", mouseX, mouseY,
                musicMode() ? 0xFF4FA3FF : 0xFF303030);
        String hint = "Tab 切频道 · Esc 关闭";
        g.drawString(this.font, hint, x + w - 8 - this.font.width(hint), footY() + 3, 0xFF707070, false);

        super.render(g, mouseX, mouseY, partial);
        // 补全的灰字尾巴必须画在 EditBox 之后，否则会被输入框自己的文字盖掉
        renderGhost(g);
        RenderSystem.disableBlend();
    }

    private void renderBar(GuiGraphics g, int x, int y, int w, int mx, int my) {
        MusicEngine eng = MusicEngine.get();
        MusicTrack cur = eng.current();
        boolean failed = eng.error() != null;
        boolean buffering = !failed && cur != null && eng.isPlaying() && eng.positionMs() == 0;
        String note = eng.notice();
        String left;
        int leftColor = 0xFFB8C4D0;
        if (failed) {
            left = "✕ 播放失败：" + eng.error();
            leftColor = 0xFFE06C6C;
        } else if (buffering) {
            // 台词/电台正在连或攒缓冲：明确告诉玩家"在干活"，别让人以为又失败了
            left = "… 连接中 · " + cur.title;
            leftColor = 0xFF9FD8FF;
        } else if (note != null && !note.isEmpty()) {
            left = "⚠ " + note;
            leftColor = 0xFFE0A860;
        } else if (cur == null) {
            left = "♪ 未播放 · 点这行切到音乐页";
        } else {
            left = "♪ " + cur.title + (cur.artist.isEmpty() ? "" : " · " + cur.artist);
        }
        boolean hov = mx >= x && mx <= x + w - 96 && my >= y && my <= y + 17;
        g.drawString(this.font, this.font.plainSubstrByWidth(left, w - 130), x + 6, y + 5,
                hov && !failed ? 0xFF4FA3FF : leftColor, false);

        String right = cur == null ? "" : (cur.live ? "LIVE"
                : ChatPanelHud.time(eng.positionMs()) + "/" + ChatPanelHud.time(eng.durationMs()));
        if (!right.isEmpty()) {
            g.drawString(this.font, right, x + w - 90 - this.font.width(right), y + 5, 0xFF9FD8FF, false);
        }
        drawIcon(g, x + w - 88, y + 3, "⏮", mx, my);
        drawIcon(g, x + w - 72, y + 3, eng.isPaused() ? "▶" : "⏸", mx, my);
        drawIcon(g, x + w - 56, y + 3, "⏭", mx, my);
        drawIcon(g, x + w - 34, y + 3, musicMode() ? "✕" : "≡", mx, my);
        g.fill(x, y + BAR_H - 1, x + w, y + BAR_H, 0x22FFFFFF);
    }

    private void renderSourceRow(GuiGraphics g, int x, int w, int mx, int my) {
        String[] tabs = {"本地", "电台", "网易云"};
        int y = srcY();
        for (int i = 0; i < tabs.length; i++) {
            int bx = x + 6 + i * 46;
            boolean act = sourceTab == i;
            boolean hov = mx >= bx && mx <= bx + 42 && my >= y + 1 && my <= y + 14;
            g.fill(bx, y + 1, bx + 42, y + 14, act ? 0xFF4FA3FF : (hov ? 0x55FFFFFF : 0x33FFFFFF));
            g.drawString(this.font, tabs[i], bx + 4, y + 4, act ? 0xFFFFFFFF : 0xFFB0B0B0, false);
        }
        int vol = MusicEngine.get().volume();
        String vt = "音量" + vol;
        int vtX = x + w - 8 - this.font.width(vt);
        g.drawString(this.font, vt, vtX, y + 4, 0xFFA8B4C0, false);
        int vx = vtX - 6 - 44;
        int vw = Math.max(20, vx - (x + 6 + 3 * 46) - 4);
        vx = x + 6 + 3 * 46 + 4;
        g.fill(vx, y + 6, vx + vw, y + 10, 0xFF333333);
        g.fill(vx, y + 6, vx + (int) (vw * vol / 100.0), y + 10, 0xFF4FA3FF);
    }

    private void renderSearchRow(GuiGraphics g, int x, int w, int mx, int my) {
        int y = searchY();
        g.fill(x + 4, y - 2, x + w - 152, y + 12, 0x33FFFFFF);
        if (search != null) {
            search.setVisible(!qrMode);
            search.setX(x + 7);
            search.setY(y - 1);
            search.setWidth(Math.max(40, w - 176));
        }
        // 目录：直接打开本地音乐保存目录（config/jiuwei/music）
        drawButton(g, x + w - 146, y - 2, 42, 15, "目录", mx, my, 0xFF37474F);
        drawButton(g, x + w - 100, y - 2, 50, 15, "搜索", mx, my, 0xFF2E7D32);
        drawButton(g, x + w - 46, y - 2, 42, 15, "扫码", mx, my, 0xFF0F7ABF);
        if (statusH() > 0) {
            g.drawString(this.font, status, x + 6, y + 15, 0xFF8A8A8A, false);
        }
    }

    /** 扫码登录界面：二维码 + 状态 + 三个小按钮 */
    private void renderQr(GuiGraphics g, int x, int w, int mx, int my) {
        int top = contentTop();
        int bottom = listBottom();
        int avail = bottom - top - 20;
        int size = Math.max(36, Math.min(w - 60, avail));
        NeteaseQr.State st = NeteaseQr.state();
        String msg = NeteaseQr.message();

        int real = 0;
        if (st == NeteaseQr.State.WAITING || st == NeteaseQr.State.SCANNED || st == NeteaseQr.State.CONFIRM) {
            real = QrRenderer.draw(g, x + (w - size) / 2, top + 2, size, NeteaseQr.loginUrl());
        }
        int ty = Math.min(bottom - 26, top + (real > 0 ? real + 4 : 4));
        String line = switch (st) {
            case OK -> "✓ " + msg;
            case ERROR, EXPIRED, BLOCKED -> "✕ " + msg;
            default -> msg;
        };
        int color = st == NeteaseQr.State.OK ? 0xFF7FE3A0
                : (st == NeteaseQr.State.ERROR || st == NeteaseQr.State.EXPIRED
                || st == NeteaseQr.State.BLOCKED) ? 0xFFE06C6C : 0xFFB8C4D0;
        g.drawString(this.font, this.font.plainSubstrByWidth(line, w - 16), x + 8, ty, color, false);

        if (st == NeteaseQr.State.BLOCKED) {
            g.drawString(this.font, "扫不了码也能用：点「粘Cookie」", x + 8, ty + 11, 0xFFE0A860, false);
        } else if (st == NeteaseQr.State.IDLE) {
            g.drawString(this.font, "点「重扫码」生成二维码", x + 8, top + 8, 0xFF909090, false);
        } else if (st == NeteaseQr.State.ERROR || st == NeteaseQr.State.EXPIRED) {
            g.drawString(this.font, "点「重扫码」再来一次，或直接用「粘Cookie」", x + 8, ty + 11, 0xFF909090, false);
        }

        int by = bottom - 16;
        boolean can = NeteaseQr.canStart();
        drawButton(g, x + 6, by, 62, 14, "重扫码", mx, my, can ? 0xFF0F7ABF : 0xFF37474F);
        drawButton(g, x + 72, by, 72, 14, "粘Cookie", mx, my,
                st == NeteaseQr.State.BLOCKED ? 0xFFB7791F : 0xFF455A64);
        // 打开本地帮助 Word 文档（找不到就打开 help 目录让人放进去）
        drawButton(g, x + 148, by, 50, 14, "帮助", mx, my, 0xFF37474F);
        drawButton(g, x + w - 50, by, 44, 14, "关闭", mx, my, 0xFF37474F);
    }

    private void renderList(GuiGraphics g, int x, int w, int mx, int my) {
        MusicEngine eng = MusicEngine.get();
        int ly = contentTop();
        int rows = listRows();
        if (results.isEmpty()) {
            g.drawString(this.font, status.isEmpty() ? "点「搜索」加载列表" : status, x + 8, ly + 3, 0xFF909090, false);
            return;
        }
        for (int i = 0; i < Math.min(rows, results.size() - musicScroll); i++) {
            int idx = i + musicScroll;
            if (idx >= results.size()) break;
            MusicTrack t = results.get(idx);
            int yy = ly + i * ROW_H;
            boolean isCur = eng.current() != null && t.uri != null && t.uri.equals(eng.current().uri);
            boolean hov = mx >= x + 4 && mx <= x + w - 4 && my >= yy - 1 && my <= yy + 10;
            if (hov || isCur) g.fill(x + 4, yy - 1, x + w - 4, yy + 10, isCur ? 0x554FA3FF : 0x33FFFFFF);
            String line = (isCur ? "▶ " : "  ") + t.title + (t.artist.isEmpty() || t.artist.equals("电台") ? "" : " · " + t.artist);
            g.drawString(this.font, this.font.plainSubstrByWidth(line, w - 60), x + 8, yy + 1,
                    isCur ? 0xFF8FE3FF : 0xFFDDDDDD, false);
            if (!t.quality.isEmpty()) {
                g.drawString(this.font, t.quality, x + w - 6 - this.font.width(t.quality), yy + 1, 0xFF7F8C99, false);
            }
        }
        if (musicScroll > 0) {
            String s = "↑" + musicScroll;
            g.drawString(this.font, s, x + w - 8 - this.font.width(s), ly - 9, 0xFF6FA8DC, false);
        }
    }

    private void renderMessages(GuiGraphics g, int x, int w, int mx, int my) {
        if (qrMode) return;
        if (musicMode()) {
            // 音乐模式下只露最后 2 行，但画一条分隔，让它看起来是同一个面板的下半截
            g.fill(x, msgTop() - 2, x + w, msgTop() - 1, 0x22FFFFFF);
        }
        int top = msgTop() + (musicMode() ? 2 : 0);
        int rows = msgRows();
        ChatStore.Channel ch = ChatScreenState.channel();
        List<ChatStore.Line> all = ChatStore.lines(ch);
        int total = all.size();
        int end = Math.max(0, total - scroll);
        int start = Math.max(0, end - rows);
        if (total == 0) {
            String empty = ch == ChatStore.Channel.TEAM
                    ? (ChatStore.inAnySquad() ? "队伍频道：还没有小队消息" : "你不在小队里，队伍频道不显示别人的消息")
                    : "没有消息";
            g.drawString(this.font, empty, x + 8, top + MSG_H * (rows - 1), 0xFF808080, false);
            return;
        }
        for (int i = start; i < end; i++) {
            ChatStore.Line l = all.get(i);
            int yy = top + (i - start) * MSG_H;
            int color = l.team ? 0xFF8FE7B8 : (l.system ? 0xFFA9A9A9 : l.color);
            String txt = l.team ? "[队伍] " + l.text : l.text;
            g.drawString(this.font, this.font.plainSubstrByWidth(txt, w - 16), x + 8, yy, color, false);
        }
        if (scroll > 0) {
            String s = "↑" + scroll;
            g.drawString(this.font, s, x + w - 8 - this.font.width(s), top, 0xFF6FA8DC, false);
        }
    }

    // ------------------------------------------------------------ 命令补全

    /**
     * 重算补全候选（0.4.193）。
     *
     * 走 brigadier：dispatcher.parse(输入去掉"/") + getCompletionSuggestions(光标在末尾)。
     *   · 只打了 "/" 或 "/ji"     → 列匹配的顶层命令；
     *   · 已经打了子命令 "/jiuwei map " → 列该节点下的子命令 / 参数候选；
     *   · "/gamemode " 这种        → 出 survival / creative / adventure / spectator 等，
     *     原版参数建议在客户端本地就有，不依赖服务端下发；
     *   · 替换区间用 brigadier 给的 range（+1 是因为开头那个 "/" 被去掉了），
     *     补全只换当前这一截，不会吃掉前面已经打好的字。
     * 解析失败（未知命令 / 空输入）时退回"顶层命令名前缀过滤"，避免列表直接空掉。
     */
    private void refreshSuggestions() {
        String v = input == null ? "" : input.getValue();
        boolean same = v.equals(suggestQuery);
        suggestions.clear();
        suggestRanges.clear();
        suggestBase = "";
        if (v.startsWith("/") && this.minecraft != null && this.minecraft.player != null
                && this.minecraft.player.connection != null) {
            var dispatcher = this.minecraft.player.connection.getCommands();
            if (dispatcher != null) {
                String body = v.substring(1);
                boolean pending = false;
                String head = body;
                try {
                    // 光标位置自己算：brigadier 的 parse 结束后会把 reader 的 cursor "还原"成进来时的值，
                    // 所以 reader.getCursor() 出来永远是 0。拿 0 去要建议，
                    // findSuggestionContext 就认为"光标还在命令名开头"，建议退化成根节点的子命令 ——
                    // 表现就是打 /gamemode 后面冒出一串顶层命令、灰字尾巴也乱画。
                    // 正确：caret = 输入框光标 - 1（去掉开头的 "/"），parse 只解析到光标处，建议也用这个位置。
                    int caret = input.getCursorPosition() - 1;
                    if (caret < 0) {
                        caret = 0;
                    }
                    if (caret > body.length()) {
                        caret = body.length();
                    }
                    head = body.substring(0, caret);
                    StringReader reader = new StringReader(head);
                    SharedSuggestionProvider src = this.minecraft.player.createCommandSourceStack();
                    ParseResults<SharedSuggestionProvider> parsed = dispatcher.parse(reader, src);
                    StringBuilder path = new StringBuilder();
                    for (var parsedNode : parsed.getContext().getNodes()) {
                        // 只拼"字面量节点"：参数节点（例如 <gamemode>）的名字不是玩家打的词，拼上去会显示成 /gamemode mode xxx
                        if (!(parsedNode.getNode() instanceof LiteralCommandNode)) {
                            continue;
                        }
                        String name = parsedNode.getNode().getName();
                        if (name == null || name.isEmpty()) {
                            continue;
                        }
                        if (path.length() > 0) {
                            path.append(' ');
                        }
                        path.append(name);
                    }
                    suggestBase = path.toString();
                    // 非阻塞取结果：绝大多数情况是立即完成的 completedFuture；
                    // 万一还没算完，这一帧先不出候选，下一帧（render 每帧都会重算）再取，绝不卡主线程
                    CompletableFuture<Suggestions> fut = dispatcher.getCompletionSuggestions(parsed, caret);
                    Suggestions sug = fut.getNow(null);
                    if (sug != null) {
                        for (Suggestion s : sug.getList()) {
                            suggestions.add(s.getText());
                            suggestRanges.add(new int[]{1 + s.getRange().getStart(), 1 + s.getRange().getEnd()});
                        }
                    } else {
                        // 结果还没算完：这一帧先不出候选（也不走前缀兜底，免得列表先冒一串错的再被替换）
                        pending = true;
                    }
                } catch (Throwable ignored) {
                    // 命令树还没同步下来 / 输入里有非法字符：走下面的前缀兜底
                }
                if (suggestions.isEmpty() && !pending) {
                    String first = head.trim();
                    int sp = first.indexOf(' ');
                    if (sp >= 0) {
                        suggestBase = first.substring(0, sp);
                        first = suggestBase;
                    }
                    for (CommandNode<SharedSuggestionProvider> node : dispatcher.getRoot().getChildren()) {
                        if (node.getName().startsWith(first)) {
                            suggestions.add(node.getName());
                            suggestRanges.add(null);
                        }
                    }
                    suggestions.sort(String.CASE_INSENSITIVE_ORDER);
                }
            }
        }
        if (!same) {
            suggestQuery = v;
            suggestIndex = 0;
            suggestScroll = 0;
        }
        suggestVisible = !suggestions.isEmpty() && !fillCookie && !qrMode;
        if (suggestIndex >= suggestions.size()) {
            suggestIndex = Math.max(0, suggestions.size() - 1);
        }
        fixScroll();
    }

    private int suggestRowH() {
        return 12;
    }

    private int suggestMaxRows() {
        int room = inputY() - (py() + BAR_H) - 4;
        return Math.max(1, Math.min(6, room / suggestRowH()));
    }

    /** 列表贴在输入框上方；上方实在放不下就压到面板顶部内 */
    private int suggestTop(int show) {
        int top = inputY() - 4 - show * suggestRowH();
        return Math.max(py() + BAR_H + 1, top);
    }

    /** 选中项始终夹在可见窗口里，滚到头就停住，不会越滚越空 */
    private void fixScroll() {
        int show = Math.min(suggestions.size(), suggestMaxRows());
        if (suggestIndex < suggestScroll) {
            suggestScroll = suggestIndex;
        }
        if (suggestIndex >= suggestScroll + show) {
            suggestScroll = suggestIndex - show + 1;
        }
        int max = Math.max(0, suggestions.size() - show);
        suggestScroll = Mth.clamp(suggestScroll, 0, max);
    }

    /**
     * 一条候选显示的文本 —— 跟原版一样，只显示「当前这一截」候选词：
     * 前面已经打好的 /jiuwei map 就在输入框里，列表里再重复一遍反而看不清。
     */
    private String suggestionLabel(int index) {
        return suggestions.get(index);
    }

    /** 列表宽度自适应：按可见行里最宽的一条算，最多不超过面板内宽（原版也是贴着文字宽度，不是拉满） */
    private int suggestWidth(int show) {
        int need = 0;
        for (int row = 0; row < show; row++) {
            int idx = suggestScroll + row;
            if (idx >= suggestions.size()) {
                break;
            }
            int lw = this.font.width(suggestionLabel(idx));
            String note = suggestionNote(idx);
            need = Math.max(need, lw + (note == null ? 0 : this.font.width(note) + 10));
        }
        return Math.min(Math.max(40, need + 10), pw() - 16);
    }

    /** 查中文注释：先按"完整路径"查，再按单个词查；都没有就返回 null（不显示） */
    private String suggestionNote(int index) {
        String token = suggestions.get(index);
        String full = suggestBase.isEmpty() ? token : (suggestBase + " " + token);
        String note = NOTES.get(full);
        return note != null ? note : NOTES.get(token);
    }

    /**
     * 补全列表：照原版 CommandSuggestions 的样子画。
     *   · 黑底 0xD0000000，贴在输入行左上方，左沿一条浅灰竖线
     *   · 每行只画候选词本身（不带 /、不带路径）
     *   · 选中行只把文字染成亮黄 0xFFFF55，不画选中背景条（原版就是这样）
     *   · 右侧灰字是中文注释（这是我们额外加的，位置右对齐、不抢命令）
     *   · 超过一页时，列表外侧上方给一行「1-6 / 116」当页码
     */
    private void renderSuggestions(GuiGraphics g, int x, int w) {
        if (!suggestVisible || suggestions.isEmpty()) {
            return;
        }
        fixScroll();
        int show = Math.min(suggestions.size(), suggestMaxRows());
        int rowH = suggestRowH();
        int top = suggestTop(show);
        int sw = suggestWidth(show);
        int left = x + 8;
        g.fill(left - 2, top - 2, left + sw + 2, top + show * rowH + 1, 0xD0000000);
        g.fill(left - 2, top - 2, left - 1, top + show * rowH + 1, 0xFFB8B8B8);
        for (int row = 0; row < show; row++) {
            int idx = suggestScroll + row;
            if (idx >= suggestions.size()) {
                break;
            }
            int yy = top + row * rowH;
            boolean sel = idx == suggestIndex;
            String label = suggestionLabel(idx);
            String note = suggestionNote(idx);
            int noteW = note == null ? 0 : this.font.width(note);
            g.drawString(this.font, this.font.plainSubstrByWidth(label, sw - 6), left + 2, yy,
                    sel ? 0xFFFF55 : 0xFFB0B0B0, false);
            if (note != null) {
                g.drawString(this.font, note, left + sw - noteW, yy,
                        sel ? 0xFFBFB060 : 0xFF6E6E6E, false);
            }
        }
        if (suggestions.size() > show) {
            String page = (suggestScroll + 1) + "-" + Math.min(suggestions.size(), suggestScroll + show)
                    + " / " + suggestions.size();
            g.drawString(this.font, page, left - 1, top - 11, 0xFF808080, false);
        }
    }

    /**
     * 输入框里的灰色"半截补全"（原版那行 /gamemode adventure 里的 adventure）。
     * 必须画在 EditBox 之后，否则会被输入框自己的文字盖掉；只在光标停在待补全词末尾时画。
     */
    private void renderGhost(GuiGraphics g) {
        if (!suggestVisible || suggestions.isEmpty() || input == null) {
            return;
        }
        String v = input.getValue();
        if (this.font.width(v) > input.getWidth() - 8) {
            return; // 文字已经超出框宽、EditBox 自己会滚动，这里不画，免得错位
        }
        int idx = Math.min(suggestIndex, suggestions.size() - 1);
        int[] range = idx < suggestRanges.size() ? suggestRanges.get(idx) : null;
        if (range == null) {
            return;
        }
        String token = suggestions.get(idx);
        int start = Mth.clamp(range[0], 1, v.length());
        int end = Mth.clamp(range[1], start, v.length());
        if (end != v.length()) {
            return;
        }
        String typed = v.substring(start);
        if (!token.startsWith(typed)) {
            return;
        }
        String rest = token.substring(typed.length());
        if (rest.isEmpty()) {
            return;
        }
        int gx = px() + 8 + 4 + this.font.width(v);
        g.drawString(this.font, rest, gx, inputY() + 1, 0xFF7F7F7F, false);
    }

    /** 把选中的那条填进输入框（不发送）：按 brigadier 的区间替换，只换当前这一截 */
    private void acceptSuggestion() {
        if (suggestions.isEmpty() || input == null) {
            return;
        }
        int idx = Math.min(suggestIndex, suggestions.size() - 1);
        String token = suggestions.get(idx);
        String v = input.getValue();
        int start = 1;
        int end = v.length();
        int[] range = idx < suggestRanges.size() ? suggestRanges.get(idx) : null;
        if (range != null) {
            start = Mth.clamp(range[0], 1, v.length());
            end = Mth.clamp(range[1], start, v.length());
        }
        String tail = v.substring(end);
        input.setValue(v.substring(0, start) + token + (tail.isEmpty() ? " " : tail));
        input.setCursorPosition(input.getValue().length());
        suggestVisible = false;
        refreshSuggestions();
    }

    // ------------------------------------------------------------ 命令中文注释
    // key 用"完整路径"（jiuwei map）或单个词（gamemode / survival）；先按完整路径查，再按单字查。
    private static final java.util.Map<String, String> NOTES = new java.util.HashMap<>();

    private static void n(String key, String note) {
        NOTES.put(key, note);
    }

    static {
        // —— 九尾自己 ——
        n("jiuwei", "九尾主命令");
        n("jiuwei map", "旅行地图标签：off 隐藏 / short 短词 / full 全名");
        n("jiuwei map label", "地图标签显示模式");
        n("jiuwei map scale", "地图标签字号（0.3~3.0）");
        n("jiuwei map reload", "重读地图标签配置");
        n("jiuwei marks", "单位框选标注 on/off/debug");
        n("jiuwei quest", "任务：查看 / 开局 / 取消");
        n("jiuwei quest capture", "开局据点任务【OP】");
        n("jiuwei quest hunt", "开局猎杀任务【OP】");
        n("jiuwei quest deliver", "开局运输任务【OP】");
        n("jiuwei quest sabotage", "开局破坏(C4)任务【OP】");
        n("jiuwei quest ignite", "点燃全部 C4（自测）【OP】");
        n("jiuwei quest cancel", "发起取消（队伍走投票）");
        n("jiuwei quest vote", "同意/撤销取消票");
        n("jiuwei quest cancelnow", "强制取消，绕过投票【OP】");
        n("jiuwei squad", "队伍：上限 / 退出 / 踢人");
        n("jiuwei squad max", "查看或设置队伍上限");
        n("jiuwei squad leave", "退出当前队伍");
        n("jiuwei squad kick", "踢出队员");
        n("jiuwei money", "钱包：查看 / 加 / 设 / 扣 / 转账");
        n("jiuwei money add", "加钱【OP】");
        n("jiuwei money set", "设置金额【OP】");
        n("jiuwei money take", "扣钱【OP】");
        n("jiuwei money give", "给别的玩家转钱【OP】");
        n("jiuwei deploy", "复活部署 vanilla/airdrop");
        n("jiuwei spawn", "出生方式 village/default");
        n("jiuwei starter", "重发开局补给 + 补九尾蛋");
        n("jiuwei charge", "技能充满 all/q/e/x");
        n("jiuwei supply", "召唤行商补给");
        n("jiuwei anvil", "脚下放九尾锻造台");
        n("jiuwei chat", "话痨档位 chatty/normal/quiet/off/status");
        n("jiuwei horror", "恐怖生物名单 list/scan/learned/purge/reload/add");
        n("jiuwei compat", "连杀模组兼容【Forge】");
        n("jiuwei downed", "直接进入倒地状态");
        n("jiuwei killtest", "必杀自测【OP】");
        n("jiuwei screen", "查看 UI 状态");
        n("jiuwei ai", "AI 台词接口");
        // —— 原版常用命令 ——
        n("advancement", "进度：给予 / 撤销");
        n("attribute", "属性：查看 / 修改");
        n("bossbar", "BOSS 血条");
        n("clear", "清空背包");
        n("clone", "复制一段区域");
        n("damage", "对实体造成伤害");
        n("data", "读写方块/实体数据");
        n("datapack", "数据包：启用 / 停用");
        n("defaultgamemode", "设置服务器默认游戏模式");
        n("difficulty", "难度 peaceful/easy/normal/hard");
        n("effect", "状态效果：给予 / 清除");
        n("enchant", "附魔手上物品");
        n("execute", "条件执行：坐标/实体/判定");
        n("experience", "经验：给予 / 查询");
        n("fill", "填充方块区域");
        n("forceload", "强制加载区块");
        n("function", "运行函数");
        n("gamemode", "切换游戏模式");
        n("gamerule", "查询/修改游戏规则");
        n("give", "给物品");
        n("help", "命令帮助");
        n("item", "物品：替换 / 修改 NBT");
        n("kick", "踢出玩家");
        n("kill", "杀死自己（或目标）");
        n("list", "在线玩家列表");
        n("locate", "定位结构 / 群系");
        n("loot", "生成战利品");
        n("me", "以第三人称发一句话");
        n("msg", "私聊");
        n("op", "给管理权限");
        n("pardon", "解除封禁");
        n("particle", "生成粒子");
        n("place", "放置结构 / 地物");
        n("playsound", "播放音效");
        n("publish", "开放到局域网");
        n("recipe", "解锁 / 收回配方");
        n("reload", "重载数据包");
        n("ride", "让实体骑乘");
        n("save-all", "立即存档");
        n("say", "全服广播");
        n("schedule", "定时执行函数");
        n("scoreboard", "计分板");
        n("seed", "查看世界种子");
        n("setblock", "放置单个方块");
        n("setworldspawn", "设置世界出生点");
        n("spawnpoint", "设置个人重生点");
        n("spectate", "旁观某个实体");
        n("spreadplayers", "把玩家分散传送");
        n("summon", "召唤实体");
        n("tag", "给实体加减标签");
        n("team", "队伍管理");
        n("teammsg", "队伍频道发言");
        n("teleport", "传送");
        n("tell", "私聊");
        n("tellraw", "发 JSON 富文本");
        n("time", "时间 set/add/query");
        n("title", "屏幕标题 / 副标题 / 动作栏");
        n("tp", "传送（简写）");
        n("trigger", "触发计分板触发器");
        n("w", "私聊（简写）");
        n("weather", "天气 clear/rain/thunder");
        n("whitelist", "白名单管理");
        n("worldborder", "世界边界");
        n("xp", "经验（简写）");
        // —— 常用参数值 ——
        n("survival", "生存模式");
        n("creative", "创造模式");
        n("adventure", "冒险模式");
        n("spectator", "旁观模式");
        n("peaceful", "和平");
        n("easy", "简单");
        n("normal", "普通");
        n("hard", "困难");
        n("rain", "下雨");
        n("thunder", "雷雨");
        n("day", "白天");
        n("noon", "正午");
        n("night", "夜晚");
        n("midnight", "午夜");
        n("add", "加");
        n("take", "扣");
    }

    private void drawButton(GuiGraphics g, int x, int y, int w, int h, String label, int mx, int my, int color) {
        boolean hov = mx >= x && mx <= x + w && my >= y && my <= y + h;
        g.fill(x, y, x + w, y + h, hov ? brighten(color) : color);
        g.drawCenteredString(this.font, label, x + w / 2, y + (h - 8) / 2, 0xFFFFFFFF);
    }

    private void drawIcon(GuiGraphics g, int x, int y, String s, int mx, int my) {
        boolean hov = mx >= x && mx <= x + 14 && my >= y && my <= y + 13;
        g.drawString(this.font, s, x + 3, y + 2, hov ? 0xFFFFFFFF : 0xFF93A0AC, false);
    }

    private int brighten(int c) {
        int a = (c >> 24) & 0xFF;
        int r = Math.min(255, ((c >> 16) & 0xFF) + 30);
        int gg = Math.min(255, ((c >> 8) & 0xFF) + 30);
        int b = Math.min(255, (c & 0xFF) + 30);
        return (a << 24) | (r << 16) | (gg << 8) | b;
    }

    // ------------------------------------------------------------ 交互

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        int x = px(), y = py(), w = pw();

        // 补全列表：点哪条就把哪条补进输入框（优先处理，它压在消息区上）
        if (suggestVisible && !suggestions.isEmpty()) {
            int show = Math.min(suggestions.size(), suggestMaxRows());
            int rowH = suggestRowH();
            int top = suggestTop(show);
            int sw = suggestWidth(show);
            int left = x + 8;
            if (mx >= left - 2 && mx <= left + sw + 2 && my >= top - 2 && my <= top + show * rowH - 1) {
                int idx = suggestScroll + (int) Math.floor((my - top) / rowH);
                if (idx >= 0 && idx < suggestions.size()) {
                    suggestIndex = idx;
                    acceptSuggestion();
                }
                return true;
            }
        }

        // 顶条：图标 + 左区切音乐页
        if (my >= y + 1 && my <= y + 17) {
            if (mx >= x + w - 88 && mx <= x + w - 74) { MusicEngine.get().playPrev(); return true; }
            if (mx >= x + w - 72 && mx <= x + w - 58) { MusicEngine.get().togglePause(); return true; }
            if (mx >= x + w - 56 && mx <= x + w - 42) { MusicEngine.get().playNext(); return true; }
            if (mx >= x + w - 34 && mx <= x + w - 18) { toggleMusic(); return true; }
            if (mx >= x && mx <= x + w - 92) { toggleMusic(); return true; }
        }

        if (musicMode()) {
            // 音源页签
            int sy = srcY();
            if (my >= sy + 1 && my <= sy + 14) {
                for (int i = 0; i < 3; i++) {
                    int bx = x + 6 + i * 46;
                    if (mx >= bx && mx <= bx + 42) { loadSource(i); return true; }
                }
                int vol = MusicEngine.get().volume();
                String vt = "音量" + vol;
                int vtX = x + w - 8 - this.font.width(vt);
                int vx = x + 6 + 3 * 46 + 4;
                int vw = Math.max(20, (vtX - 6 - 4) - vx);
                if (my >= sy + 4 && my <= sy + 12 && mx >= vx - 2 && mx <= vx + vw + 2) {
                    MusicEngine.get().setVolume((int) Mth.clamp((mx - vx) / (double) vw * 100, 0, 100));
                    MusicConfig.get().save();
                    return true;
                }
            }
            // 搜索 / 扫码
            int sy2 = searchY();
            if (my >= sy2 - 2 && my <= sy2 + 13) {
                if (mx >= x + w - 146 && mx <= x + w - 104) {
                    openLocalMusicFolder();
                    return true;
                }
                if (mx >= x + w - 100 && mx <= x + w - 50) {
                    if (qrMode) qrMode = false; else loadSource(sourceTab);
                    return true;
                }
                if (mx >= x + w - 46 && mx <= x + w - 4) {
                    qrMode = true;
                    sourceTab = 2;
                    NeteaseQr.start(false);
                    return true;
                }
            }
            // 扫码层按钮
            if (qrMode) {
                int by = listBottom() - 16;
                if (my >= by && my <= by + 14) {
                    if (mx >= x + 6 && mx <= x + 68) { NeteaseQr.start(false); return true; }
                    if (mx >= x + 72 && mx <= x + 144) { startFillCookie(); qrMode = false; return true; }
                    if (mx >= x + 148 && mx <= x + 198) { openHelpDoc(); return true; }
                    if (mx >= x + w - 50 && mx <= x + w - 6) { qrMode = false; NeteaseQr.reset(); return true; }
                }
                return true;
            }
            // 列表
            int ly = contentTop();
            int rows = listRows();
            for (int i = 0; i < Math.min(rows, results.size() - musicScroll); i++) {
                int yy = ly + i * ROW_H;
                if (mx >= x + 4 && mx <= x + w - 4 && my >= yy - 1 && my <= yy + 10) {
                    int idx = i + musicScroll;
                    MusicEngine.get().setQueue(results, idx);
                    MusicEngine.get().playIndex(idx);
                    return true;
                }
            }
        }

        // 发送 / 保存
        if (mx >= x + w - 64 && mx <= x + w - 4 && my >= inputY() - 3 && my <= inputY() + 14) { send(); return true; }

        // 底部按钮：[全部][队伍] 点哪个就直接切到哪个
        if (my >= footY() && my <= footY() + 14) {
            if (mx >= x + 6 && mx <= x + 46) { ChatScreenState.channel(ChatStore.Channel.ALL); return true; }
            if (mx >= x + 50 && mx <= x + 90) { ChatScreenState.channel(ChatStore.Channel.TEAM); return true; }
            if (mx >= x + 94 && mx <= x + 130) { toggleMusic(); return true; }
        }

        return super.mouseClicked(mx, my, button);
    }

    /** 用系统默认程序打开文件/文件夹：Desktop → explorer.exe → cmd start 三级回退 */
    private boolean openPath(java.nio.file.Path p) {
        try {
            if (java.awt.Desktop.isDesktopSupported()
                    && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
                java.awt.Desktop.getDesktop().open(p.toFile());
                return true;
            }
        } catch (Throwable ignored) {
        }
        // MC 客户端可能以 headless 启动，Desktop 不可用：用 explorer 直接用关联程序打开
        try {
            new ProcessBuilder("explorer.exe", p.toAbsolutePath().toString()).start();
            return true;
        } catch (Throwable ignored) {
        }
        try {
            new ProcessBuilder("cmd.exe", "/c", "start", "", p.toAbsolutePath().toString()).start();
            return true;
        } catch (Throwable t) {
            status = "打开失败（请手动打开）：" + p;
            return false;
        }
    }

    /** 打开本地音乐保存目录（本地页签扫描、也就是能读取播放的那个文件夹） */
    private void openLocalMusicFolder() {
        try {
            java.nio.file.Path dir = com.ziyete.jiuwei.client.music.LocalMusicLibrary.ensureFolder();
            if (openPath(dir)) status = "已打开本地音乐目录：" + dir.getFileName();
        } catch (Throwable t) {
            status = "打开目录失败：" + t;
        }
    }

    /** 打开本地帮助 Word 文档：优先取 config/jiuwei 下找到的第一个 .docx/.doc，没有就打开 help 目录 */
    private void openHelpDoc() {
        try {
            java.nio.file.Path base = net.minecraftforge.fml.loading.FMLPaths.GAMEDIR.get()
                    .resolve("config").resolve("jiuwei");
            java.nio.file.Files.createDirectories(base);
            java.nio.file.Path doc = null;
            try (java.util.stream.Stream<java.nio.file.Path> s = java.nio.file.Files.walk(base, 2)) {
                doc = s.filter(java.nio.file.Files::isRegularFile)
                        .filter(p -> {
                            String n = p.getFileName().toString().toLowerCase();
                            return n.endsWith(".docx") || n.endsWith(".doc");
                        })
                        .sorted()
                        .findFirst()
                        .orElse(null);
            }
            if (doc == null) {
                java.nio.file.Path help = base.resolve("help");
                java.nio.file.Files.createDirectories(help);
                openPath(help);
                status = "没找到帮助文档，已打开 help 目录，把 Word 文档放进去即可";
                return;
            }
            if (openPath(doc)) status = "已打开帮助文档：" + doc.getFileName();
        } catch (Throwable t) {
            status = "打开帮助文档失败：" + t;
        }
    }

    private void toggleMusic() {
        ChatScreenState.musicPanelOpen(!ChatScreenState.musicPanelOpen());
        this.rebuild();
    }

    private void startFillCookie() {
        fillCookie = true;
        if (input != null) {
            input.setValue("");
            input.setFocused(true);
            this.setFocused(input);
        }
        status = "粘贴网页登录后的整段 Cookie，回车保存";
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        // 补全列表：滚轮在列表上翻页（列表压在最上层，优先吃掉滚轮）
        if (suggestVisible && !suggestions.isEmpty()) {
            int sx = px();
            int sw = pw();
            int show = Math.min(suggestions.size(), suggestMaxRows());
            int rowH = suggestRowH();
            int top = suggestTop(show);
            int boxW = suggestWidth(show);
            int left = sx + 8;
            if (mx >= left - 2 && mx <= left + boxW + 2 && my >= top - 2 && my <= top + show * rowH + 1) {
                int max = Math.max(0, suggestions.size() - show);
                suggestScroll = (int) Mth.clamp(suggestScroll - delta * 2, 0, max);
                suggestIndex = (int) Mth.clamp(suggestIndex, suggestScroll,
                        Math.min(suggestions.size() - 1, suggestScroll + show - 1));
                return true;
            }
        }
        if (musicMode() && my >= contentTop() && my <= listBottom()) {
            int max = Math.max(0, results.size() - Math.max(1, listRows()));
            musicScroll = (int) Mth.clamp(musicScroll - delta * 2, 0, max);
            return true;
        }
        int total = ChatStore.size(ChatScreenState.channel());
        scroll = (int) Mth.clamp(scroll + delta * 2, 0, Math.max(0, total - 1));
        return true;
    }

    /**
     * 面板打开后焦点丢了（Forge 接管 ChatScreen 时 init 里的 setInitialFocus 有时不生效）：
     * 只要当前没有任何控件被聚焦，就把焦点塞回输入框。
     * 已经有控件聚焦（比如玩家点了音乐页的搜索框）就不动，免得抢方向盘。
     */
    private void ensureInputFocus() {
        if (input == null) {
            return;
        }
        if (this.getFocused() == null) {
            this.setFocused(input);
        }
        // 焦点挂在输入框上但输入框自己没亮（rebuild / 切页后会出现）：直接点亮
        if (this.getFocused() == input) {
            input.setFocused(true);
        }
    }

    @Override
    public boolean charTyped(char c, int mods) {
        // 字符输入前再兜一次底：这样第一下按键就能打进输入框，不用先点一下
        ensureInputFocus();
        return super.charTyped(c, mods);
    }

    @Override
    public boolean keyPressed(int key, int scancode, int mods) {
        // 面板一打开就得能直接打字：焦点没落到任何框上时，先把输入框抢回来
        ensureInputFocus();
        // 命令补全：↑↓ 在候选里换选中，Tab 把选中的补进输入框。
        // 回车（257 / 小键盘 335）**永远等于发送**，不再被补全面板吞掉：
        // 以前回车先补全，而补全完 refreshSuggestions() 又把面板点亮，
        // 结果就是怎么按回车都只是在补全、命令永远发不出去。
        if (suggestVisible && !suggestions.isEmpty() && key != 256) {
            if (key == 265) {
                suggestIndex = Math.max(0, suggestIndex - 1);
                fixScroll();
                return true;
            }
            if (key == 264) {
                suggestIndex = Math.min(suggestions.size() - 1, suggestIndex + 1);
                fixScroll();
                return true;
            }
            if (key == 258) {
                acceptSuggestion();
                return true;
            }
        }
        if (key == 256 && (qrMode || fillCookie)) {
            qrMode = false;
            fillCookie = false;
            NeteaseQr.reset();
            return true;
        }
        if (key == 258) { ChatScreenState.toggleChannel(); return true; }
        if (key == 265) {
            scroll = Math.min(scroll + 1, Math.max(0, ChatStore.size(ChatScreenState.channel()) - 1));
            return true;
        }
        if (key == 264) { scroll = Math.max(0, scroll - 1); return true; }
        if (key == 257 || key == 335) {
            if (search != null && search.isFocused()) { loadSource(sourceTab); return true; }
            send();
            return true;
        }
        return super.keyPressed(key, scancode, mods);
    }

    private void send() {
        if (input == null || this.minecraft == null || this.minecraft.player == null) return;

        if (fillCookie) {
            String v = input.getValue().trim();
            if (v.isEmpty()) { fillCookie = false; status = "已取消填写"; return; }
            if (v.length() < 20) {
                status = "Cookie 只有 " + v.length() + " 个字符，要复制浏览器里整段 Cookie（含 MUSIC_U=…）";
                return;
            }
            MusicConfig.Netease n = MusicConfig.get().netease;
            n.cookie = v;
            MusicConfig.get().save();
            fillCookie = false;
            input.setValue("");
            status = "Cookie 已保存（" + v.length() + " 字符），可以播 VIP 歌了";
            return;
        }

        String s = input.getValue().trim();
        if (s.isEmpty()) {
            // 空输入时不要静默 return（以前点了发送像没反应一样）：给条提示，让玩家知道是空的
            status = "输入框是空的：先打字或粘贴内容，再按回车 / 点发送";
            return;
        }
        if (s.startsWith("/")) {
            ChatStore.expectSelfTeam(false);
            this.minecraft.player.connection.sendCommand(s.substring(1));
        } else if (ChatScreenState.channel() == ChatStore.Channel.TEAM) {
            if (ChatStore.inAnySquad() && this.minecraft.player.getTeam() != null) {
                // 九尾小队 + 计分板队伍都在：走原版 teammsg，服务端会把消息只发给同队
                ChatStore.expectSelfTeam(true);
                this.minecraft.player.connection.sendCommand("teammsg " + s);
            } else if (ChatStore.inAnySquad()) {
                ChatStore.expectSelfTeam(true);
                this.minecraft.player.connection.sendChat(s);
                ChatStore.push("[队伍] " + s, 0xFF8FE7B8, true, false);
            } else {
                ChatStore.push("你不在队伍里，这条按公共聊天发出去", 0xFFAAAAAA, false, true);
                ChatStore.expectSelfTeam(false);
                this.minecraft.player.connection.sendChat(s);
            }
        } else {
            ChatStore.expectSelfTeam(false);
            this.minecraft.player.connection.sendChat(s);
        }
        input.setValue("");
        this.onClose();
    }

    private void rebuild() {
        String keep = input == null ? "" : input.getValue();
        this.clearWidgets();
        this.init();
        if (input != null) {
            input.setValue(keep);
            // 光标放到末尾：不然切页回来打字会插到最前面
            input.setCursorPosition(keep.length());
        }
    }

    /** 自测用：直接切到音乐页（等于点底部「音乐」按钮） */
    public void openMusic() {
        ChatScreenState.musicPanelOpen(true);
        this.rebuild();
    }

    /** 自测用：直接进扫码层（等于点「扫码」按钮） */
    public void openQr() {
        this.qrMode = true;
        this.sourceTab = 2;
        NeteaseQr.start(false);
    }

    /** 自测用：直接播一个 m3u8 直播流，验证 HLS 这条链路能否出声 */
    public void playHlsTest() {
        java.util.List<MusicTrack> one = new java.util.ArrayList<>();
        one.add(MusicTrack.radio("CNR-3 音乐之声 (HLS)", "https://ngcdn001.cnr.cn/live/yyzs/index.m3u8", "", "HLS/AAC"));
        com.ziyete.jiuwei.client.music.MusicEngine.get().setQueue(one, 0);
        com.ziyete.jiuwei.client.music.MusicEngine.get().playIndex(0);
        status = "HLS 试播：CNR-3 音乐之声";
    }

    /** 自测用：直接播国内 qtfm 台（TCP 握手慢、且以前被 mp3spi 卡住的那类） */
    public void playQtfmTest() {
        java.util.List<MusicTrack> one = new java.util.ArrayList<>();
        one.add(MusicTrack.radio("德云社相声合集 (MP3)",
                "https://proxy.breezeradio.com.cn/proxy/audio?url=https%3A%2F%2Fstream.zeno.fm%2Fyqawwmweq8mtv", "128kbps", "MP3"));
        com.ziyete.jiuwei.client.music.MusicEngine.get().setQueue(one, 0);
        com.ziyete.jiuwei.client.music.MusicEngine.get().playIndex(0);
        status = "MP3 试播：德云社相声合集";
    }

    /** 自测用：把当前列表当播放队列，从第一首开始播（用来核对电台到底能不能出声） */
    public void playFirst() {
        if (results.isEmpty()) {
            pendingFirst = true;
            status = "加载中…（出来就自动播第一条）";
            return;
        }
        pendingFirst = false;
        com.ziyete.jiuwei.client.music.MusicEngine.get().setQueue(new java.util.ArrayList<>(results), 0);
        com.ziyete.jiuwei.client.music.MusicEngine.get().playIndex(0);
        status = "试播：" + results.get(0).title;
    }
}
