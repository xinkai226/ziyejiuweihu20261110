package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 背包里的任务面板：只在打开玩家背包（含创造背包）时，画在屏幕中心偏左的位置。
 *
 * 注意用的是 ScreenEvent.Render.Post（界面自己画完之后才轮到我们），
 * 不能用 RegisterGuiOverlays 那套 HUD overlay —— 那一层在背包界面下面，会被整个盖住。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class JiuweiQuestPanel {

    private static final int PANEL_W = 148;
    private static final int PANEL_H = 84;
    /** 面板相对屏幕中心的偏移：整体挪到背包左边，右边界离背包方块格留几像素，不压格子 */
    private static final int CENTER_DX = -207;
    private static final int CENTER_DY = -34;

    private static final int BG = 0xC8181024;
    private static final int BORDER = 0xFF9A66D8;
    private static final int TITLE_COLOR = 0xFFD9A6FF;
    private static final int TEXT_COLOR = 0xFFEFEAF6;
    private static final int DIM_COLOR = 0xFF9A93AD;
    private static final int BUTTON_BG = 0xFF38121E;
    private static final int BUTTON_BORDER = 0xFFD05A6A;
    private static final int BUTTON_TEXT = 0xFFFF9AA8;
    /** 已经投过票时按钮变绿：这一下是「撤销同意」，不是「取消任务」 */
    private static final int BUTTON_BG_OK = 0xFF16301F;
    private static final int BUTTON_BORDER_OK = 0xFF4FC97A;
    private static final int BUTTON_TEXT_OK = 0xFF9BF3BD;

    private JiuweiQuestPanel() {}

    /** 上一次画出来的左上角（点「取消任务」用同一块矩形，别让画的位置和判定的位置对不上） */
    private static int panelX;
    private static int panelY;
    private static boolean placed;

    /** 背包界面（含创造背包、九尾行囊面板）才画 */
    public static boolean onInventoryScreen() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen == null) {
            return false;
        }
        return mc.screen instanceof InventoryScreen
                || mc.screen instanceof CreativeModeInventoryScreen
                || mc.screen instanceof com.ziyete.jiuwei.client.ui.JiuweiPanelScreen;
    }

    /** 面板左上角的 GUI 坐标，跟着分辨率走，不受小地图影响 */
    private static int originX(int width) {
        return Math.max(4, (width - PANEL_W) / 2 + CENTER_DX);
    }

    private static int originY(int height) {
        return Math.max(4, (height - PANEL_H) / 2 + CENTER_DY);
    }

    /** 取消按钮的矩形：x1,y1,x2,y2（GUI 坐标）。铺满卡片内宽，和上面那行文字留 8px 空 */
    public static int[] cancelRect() {
        int px;
        int py;
        if (placed) {
            px = panelX;
            py = panelY;
        } else {
            var window = Minecraft.getInstance().getWindow();
            px = originX(window.getGuiScaledWidth());
            py = originY(window.getGuiScaledHeight());
        }
        int x1 = px + 6;
        int y1 = py + PANEL_H - 24;
        return new int[]{x1, y1, px + PANEL_W - 6, y1 + 18};
    }

    public static boolean hitCancel(double mouseX, double mouseY) {
        int[] r = cancelRect();
        return mouseX >= r[0] && mouseX <= r[2] && mouseY >= r[1] && mouseY <= r[3];
    }

    @SubscribeEvent
    public static void onScreenRender(ScreenEvent.Render.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || !QuestClientState.isActive() || !onInventoryScreen()) {
            return;
        }
        render(event.getGuiGraphics(), event.getScreen().width, event.getScreen().height);
    }

    /** 指定左上角画（九尾行囊面板自己算位置，别压到行囊格子） */
    public static void renderAt(GuiGraphics graphics, int x, int y) {
        if (!QuestClientState.isActive()) {
            return;
        }
        panelX = x;
        panelY = y;
        placed = true;
        paint(graphics, x, y);
    }

    private static void render(GuiGraphics graphics, int width, int height) {
        placed = true;
        panelX = originX(width);
        panelY = originY(height);
        paint(graphics, panelX, panelY);
    }

    private static void paint(GuiGraphics graphics, int x1, int y1) {
        Font font = Minecraft.getInstance().font;

        int x2 = x1 + PANEL_W;
        int y2 = y1 + PANEL_H;
        graphics.fill(x1, y1, x2, y2, BG);
        graphics.fill(x1, y1, x2, y1 + 1, BORDER);
        graphics.fill(x1, y2 - 1, x2, y2, BORDER);
        graphics.fill(x1, y1, x1 + 1, y2, BORDER);
        graphics.fill(x2 - 1, y1, x2, y2, BORDER);

        String cardTitle = QuestClientState.getTitle();
        if (!cardTitle.isEmpty()) {
            graphics.drawString(font, "任务 · " + cardTitle, x1 + 6, y1 + 6, TITLE_COLOR, true);
            graphics.drawString(font, cut(QuestClientState.getLine1()), x1 + 6, y1 + 21, TEXT_COLOR, true);
            graphics.drawString(font, cut(QuestClientState.getLine2()), x1 + 6, y1 + 32, TEXT_COLOR, false);
            graphics.drawString(font, cut(QuestClientState.getLine3()), x1 + 6, y1 + 43, DIM_COLOR, false);
        } else {
            graphics.drawString(font, "任务 · 红衣学姐", x1 + 6, y1 + 6, TITLE_COLOR, true);
            graphics.drawString(font, stageLine(), x1 + 6, y1 + 21, TEXT_COLOR, true);

            BlockPos pos = QuestClientState.getClothes();
            String where = "衣服 " + pos.getX() + " " + pos.getY() + " " + pos.getZ();
            graphics.drawString(font, where, x1 + 6, y1 + 34, DIM_COLOR, false);

            String owner = QuestClientState.getOwner();
            if (!owner.isEmpty()) {
                if (owner.length() > 12) {
                    owner = owner.substring(0, 12) + "…";
                }
                graphics.drawString(font, "接取人 " + owner, x1 + 6, y1 + 44, DIM_COLOR, false);
            }
        }

        if (QuestClientState.canCancel()) {
            int[] r = cancelRect();
            boolean voted = QuestVoteClientState.isVoted() && QuestVoteClientState.inProgress();
            int bg = voted ? BUTTON_BG_OK : BUTTON_BG;
            int border = voted ? BUTTON_BORDER_OK : BUTTON_BORDER;
            int textColor = voted ? BUTTON_TEXT_OK : BUTTON_TEXT;
            graphics.fill(r[0], r[1], r[2], r[3], bg);
            graphics.fill(r[0], r[1], r[2], r[1] + 1, border);
            graphics.fill(r[0], r[3] - 1, r[2], r[3], border);
            graphics.fill(r[0], r[1], r[0] + 1, r[3], border);
            graphics.fill(r[2] - 1, r[1], r[2], r[3], border);
            String label = buttonLabel(voted);
            if (font.width(label) > (r[2] - r[0]) - 6) {
                // 带票数的长文案放不下就退回短文案，别把字画到框外
                label = voted ? "撤销同意" : "取消任务";
            }
            int tx = r[0] + ((r[2] - r[0]) - font.width(label)) / 2;
            graphics.drawString(font, label, tx, r[1] + 5, textColor, false);
        }
    }

    /** 按钮文案：没投票＝「取消任务」，投过了＝「撤销同意」，队伍投票时顺带标票数 */
    private static String buttonLabel(boolean voted) {
        if (!QuestVoteClientState.inProgress()) {
            return voted ? "撤销同意" : "取消任务";
        }
        int yes = QuestVoteClientState.yesCount();
        int total = QuestVoteClientState.totalCount();
        int need = QuestVoteClientState.requiredCount();
        return (voted ? "撤销同意 " : "取消任务 ") + yes + "/" + total + "（需 " + need + "）";
    }

    /** 面板一行放不下就在末尾省略，别撑出框 */
    private static String cut(String text) {
        if (text == null) {
            return "";
        }
        int max = (PANEL_W - 12) / 6;
        return text.length() > max ? text.substring(0, max) + "…" : text;
    }

    private static String stageLine() {
        int phase = QuestClientState.getPhase();
        return switch (phase) {
            case 0 -> "清场 " + QuestClientState.getKills() + "/" + QuestClientState.getTarget() + " · 30格内";
            case 1 -> "对准紫夜按 F 交货";
            case 2 -> "她在点火……";
            default -> "已完成";
        };
    }
}
