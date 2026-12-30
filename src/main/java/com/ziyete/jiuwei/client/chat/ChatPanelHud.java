package com.ziyete.jiuwei.client.chat;

import com.ziyete.jiuwei.client.music.MusicConfig;
import com.ziyete.jiuwei.client.music.MusicEngine;
import com.ziyete.jiuwei.client.music.MusicTrack;
import com.ziyete.jiuwei.compat.GodKarma;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;

import java.util.List;

/**
 * 只读态面板：贴着屏幕左下、压在原版聊天区的上方，底部自动避开九尾状态面板（152x64 @0.8）。
 * 常驻只显示 2 行消息，想输入 / 切歌按 T 展开交互态。
 */
public class ChatPanelHud {

    /** 九尾状态面板占用的高度（PANEL_H 64 + 上下留白） */
    public static final int STATUS_BAR_H = 66;
    public static final int MAX_W = 240;
    public static final int BAR_H = 14;
    public static final int LINE_H = 10;
    public static final int VISIBLE_LINES = 2;
    public static final int FOOT_H = 13;

    public static boolean visible() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options == null) return false;
        // 打开背包 / 容器界面时不画：否则会盖住背包右缘那条效果详情栏
        if (mc.screen != null) return false;
        if (!MusicConfig.get().panelEnabled) return false;
        return mc.options.chatVisibility().get() != net.minecraft.world.entity.player.ChatVisiblity.HIDDEN;
    }

    /** 面板矩形 x, y, w, h（跟随 panelCorner：0 左下 · 1 右下 · 2 左上 · 3 右中） */
    public static int[] bounds(Minecraft mc) {
        int h = BAR_H + LINE_H * VISIBLE_LINES + FOOT_H + 8;
        int gw = mc.getWindow().getGuiScaledWidth();
        int cap = Math.max(160, (int) (gw * 0.42));
        int w = Math.min(Math.min(MAX_W, gw - 10), cap);
        int gh = mc.getWindow().getGuiScaledHeight();
        int corner = MusicConfig.get().panelCorner;
        int x;
        int y;
        switch (corner) {
            case 1 -> {
                x = gw - w - 6;
                y = gh - STATUS_BAR_H - h;
            }
            case 2 -> {
                x = 6;
                y = 8;
            }
            case 3 -> {
                x = gw - w - 6;
                // 右中偏上：原来垂直居中会压住连杀模组右侧那列图标（它从屏幕约 40% 高处往下排），
                // 这里把面板底边抬到连杀栏顶上边之上，两者竖着错开。
                y = (int) (gh * 0.25);
            }
            default -> {
                x = 6;
                y = gh - STATUS_BAR_H - h;
            }
        }
        return new int[]{Math.max(4, x), Math.max(4, y), w, h};
    }

    public static void render(GuiGraphics g) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        if (!visible()) return;

        int[] b = bounds(mc);
        int x = b[0], y = b[1], w = b[2], h = b[3];

        com.mojang.blaze3d.systems.RenderSystem.enableBlend();
        com.mojang.blaze3d.systems.RenderSystem.defaultBlendFunc();
        g.fill(x, y, x + w, y + h, 0xB40A0C11);
        g.fill(x, y, x + w, y + 1, 0x33FFFFFF);

        // ---- 音乐条
        MusicEngine eng = MusicEngine.get();
        MusicTrack cur = eng.current();
        String bar = cur == null ? "♪ 未播放" : ("♪ " + cur.title + (cur.artist.isEmpty() ? "" : " · " + cur.artist));
        String right;
        boolean failed = eng.error() != null;
        if (cur == null) right = "T 打开";
        else if (failed) right = "✕ 失败";
        else if (eng.isPlaying() && eng.positionMs() == 0) right = "连接中…";
        else if (cur.live) right = "LIVE";
        else {
            long dur = eng.durationMs();
            right = dur > 0 ? ChatPanelHud.time(eng.positionMs()) + "/" + ChatPanelHud.time(dur) : "…";
        }
        int barColor = failed ? 0xFFE06C6C : (cur != null && eng.isPlaying() ? 0xFF7FE3A0 : 0xFFB0B0B0);
        g.drawString(mc.font, mc.font.plainSubstrByWidth(bar, w - 10 - mc.font.width(right)), x + 4, y + 3, barColor, false);
        g.drawString(mc.font, right, x + w - 4 - mc.font.width(right), y + 3, 0xFF9FD8FF, false);

        long dur = eng.durationMs();
        if (cur != null && !cur.live && dur > 0) {
            int pw = (int) ((w - 8) * Mth.clamp(eng.positionMs() / (double) dur, 0, 1));
            g.fill(x + 4, y + BAR_H - 3, x + 4 + pw, y + BAR_H - 2, 0xFF4FA3FF);
        }
        g.fill(x, y + BAR_H, x + w, y + BAR_H + 1, 0x22FFFFFF);

        // ---- 消息（只留最新两行）
        ChatStore.Channel ch = ChatScreenState.channel();
        List<ChatStore.Line> lines = ChatStore.lines(ch);
        int show = Math.min(VISIBLE_LINES, lines.size());
        int baseY = y + BAR_H + 3;
        if (show == 0) {
            String empty = ch == ChatStore.Channel.TEAM
                    ? (ChatStore.inAnySquad() ? "队伍频道：还没有小队消息" : "你不在小队里")
                    : "没有消息";
            g.drawString(mc.font, empty, x + 5, baseY + LINE_H * (VISIBLE_LINES - 1), 0xFF8A8A8A, false);
        }
        int start = lines.size() - show;
        for (int i = 0; i < show; i++) {
            ChatStore.Line l = lines.get(start + i);
            int color = l.team ? 0xFF8FE7B8 : (l.system ? 0xFFA9A9A9 : l.color);
            String txt = l.team ? "[队伍] " + l.text : l.text;
            g.drawString(mc.font, mc.font.plainSubstrByWidth(txt, w - 12), x + 5, baseY + i * LINE_H, color, false);
        }

        // ---- 频道
        int footY = y + h - FOOT_H + 1;
        g.drawString(mc.font, ch == ChatStore.Channel.ALL ? "[全部]" : "全部 ", x + 5, footY,
                ch == ChatStore.Channel.ALL ? 0xFFFFFFFF : 0xFF888888, false);
        g.drawString(mc.font, ch == ChatStore.Channel.TEAM ? "[队伍]" : "队伍 ", x + 40, footY,
                ch == ChatStore.Channel.TEAM ? 0xFF8FE7B8 : 0xFF888888, false);
        String hint = "T 展开";
        String note = MusicEngine.get().notice();
        int hintColor = 0xFF707070;
        if (note != null && !note.isEmpty()) {
            hint = note;
            hintColor = 0xFFE0A860;
        }
        int hintX = x + w - 5 - mc.font.width(hint);

        // ---- 业力（The God 的 Karma，默认显示；模组不在 / 关掉时不画）
        if (Boolean.TRUE.equals(MusicConfig.get().showGodKarma)
                && (GodKarma.present() || GodKarma.debugOverridden())) {
            double karma = GodKarma.value();
            if (karma >= 0) {
                int kv = (int) Math.round(Math.min(100.0D, karma));
                String ks = "业力 " + kv;
                int kx = hintX - 10 - mc.font.width(ks);
                // 和 [队伍] 后面留 4px，跟右侧提示也不撞才画
                if (kx > x + 74) {
                    int kColor = kv >= 75 ? 0xFFE06C6C : 0xFFE0C060;
                    g.drawString(mc.font, ks, kx, footY, kColor, false);
                }
            }
        }

        g.drawString(mc.font, hint, hintX, footY, hintColor, false);
        com.mojang.blaze3d.systems.RenderSystem.disableBlend();
    }

    public static String time(long ms) {
        if (ms < 0) ms = 0;
        long s = ms / 1000;
        return String.format("%d:%02d", s / 60, s % 60);
    }
}
