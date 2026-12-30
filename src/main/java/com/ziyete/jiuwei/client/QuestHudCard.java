package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 没开背包的时候，把任务卡贴在屏幕右侧。
 * 形状 / 配色跟背包里那张"任务 · 红衣学姐"完全一致，只是换个位置画。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, value = Dist.CLIENT)
public final class QuestHudCard {

    /** 卡片文字一秒重算一次就够，别每帧都 width() 反复裁 */
    private static long textCacheAt;
    private static String cachedTitle = "";
    private static String cachedL1 = "";
    private static String cachedL2 = "";
    private static String cachedL3 = "";

    private static final int PANEL_W = 148;
    private static final int PANEL_H = 76;

    private static final int BG = 0xC8181024;
    private static final int BORDER = 0xFF9A66D8;
    private static final int TITLE = 0xFFD9A6FF;
    private static final int TEXT = 0xFFEFEAF6;
    private static final int DIM = 0xFF9A93AD;

    private QuestHudCard() {}

    @SubscribeEvent
    public static void onRender(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null) {
            return;
        }
        // 连杀模组占着输入（炮艇/遥控/平板/进场）时整块不画
        if (com.ziyete.jiuwei.compat.KillstreakCompat.busyWithInput()) {
            return;
        }
        boolean own = QuestClientState.isActive();
        java.util.List<SquadQuestClientState.Entry> mates = SquadQuestClientState.active();
        if (!own && mates.isEmpty()) {
            return;
        }
        GuiGraphics g = event.getGuiGraphics();
        // 装了连杀模组时，屏幕右边缘是它的连杀栏（要保留常显），任务卡挪到左边，别互相盖
        int x1 = com.ziyete.jiuwei.compat.KillstreakCompat.installed()
                ? 8
                : mc.getWindow().getGuiScaledWidth() - PANEL_W - 8;
        int y1 = Math.max(8, mc.getWindow().getGuiScaledHeight() / 2 - PANEL_H - 24);
        int x2 = x1 + PANEL_W;
        int y2 = y1 + PANEL_H;

        if (own) {
            g.fill(x1, y1, x2, y2, BG);
            g.renderOutline(x1, y1, PANEL_W, PANEL_H, BORDER);

            String title = QuestClientState.getTitle();
            if (!title.isEmpty()) {
                refreshText(mc, title);
                g.drawString(mc.font, cachedTitle, x1 + 6, y1 + 6, TITLE, true);
                g.drawString(mc.font, cachedL1, x1 + 6, y1 + 21, TEXT, true);
                g.drawString(mc.font, cachedL2, x1 + 6, y1 + 32, TEXT, false);
                g.drawString(mc.font, cachedL3, x1 + 6, y1 + 43, DIM, false);
            } else {
                g.drawString(mc.font, "任务 · 红衣学姐", x1 + 6, y1 + 6, TITLE, true);
                g.drawString(mc.font, "清场 " + QuestClientState.getKills() + "/" + QuestClientState.getTarget(),
                        x1 + 6, y1 + 21, TEXT, true);
                var pos = QuestClientState.getClothes();
                g.drawString(mc.font, "衣服 " + pos.getX() + " " + pos.getY() + " " + pos.getZ(),
                        x1 + 6, y1 + 34, DIM, false);
                String owner = QuestClientState.getOwner();
                if (!owner.isEmpty()) {
                    g.drawString(mc.font, "接取人 " + (owner.length() > 12 ? owner.substring(0, 12) + "…" : owner),
                            x1 + 6, y1 + 44, DIM, false);
                }
            }

            if (QuestClientState.canCancel()) {
                int bx1 = x1 + (PANEL_W - 66) / 2;
                int by1 = y2 - 22;
                g.fill(bx1, by1, bx1 + 66, by1 + 16, 0xFF38121E);
                g.renderOutline(bx1, by1, 66, 16, 0xFFD05A6A);
                g.drawString(mc.font, "取消任务", bx1 + 16, by1 + 4, 0xFFFF9AA8, false);
            }
        }
        // 队友任务：贴着任务卡下沿（自己没有任务时就用卡片原位）
        if (!mates.isEmpty()) {
            int startY = own ? y2 + 4 : y1;
            int h = 12 + mates.size() * 11;
            g.fill(x1, startY, x1 + PANEL_W, startY + h, 0xB80B1220);
            g.renderOutline(x1, startY, PANEL_W, h, 0xFF3C6E9A);
            g.drawString(mc.font, "队友任务", x1 + 6, startY + 2, 0xFF9AD9FF, false);
            int row = startY + 13;
            for (SquadQuestClientState.Entry e : mates) {
                String name = e.owner().length() > 8 ? e.owner().substring(0, 8) + "…" : e.owner();
                String text = cut(mc, "· " + name + " " + e.title());
                g.drawString(mc.font, text, x1 + 6, row, TEXT, false);
                if (e.target() > 0) {
                    g.drawString(mc.font, e.kills() + "/" + e.target(), x1 + PANEL_W - 34, row, DIM, false);
                }
                row += 11;
            }
        }
    }

    /** 每 1 秒重算一次裁剪后的四行文字，避免每帧跑 font.width */
    private static void refreshText(Minecraft mc, String title) {
        long now = System.currentTimeMillis();
        if (now - textCacheAt < 1000L) {
            return;
        }
        textCacheAt = now;
        cachedTitle = cut(mc, "任务 · " + title);
        cachedL1 = cut(mc, QuestClientState.getLine1());
        cachedL2 = cut(mc, QuestClientState.getLine2());
        cachedL3 = cut(mc, QuestClientState.getLine3());
    }

    private static String cut(Minecraft mc, String text) {
        if (text == null) {
            return "";
        }
        int max = PANEL_W - 12;
        while (!text.isEmpty() && mc.font.width(text) > max) {
            text = text.substring(0, text.length() - 1);
        }
        return text;
    }
}
