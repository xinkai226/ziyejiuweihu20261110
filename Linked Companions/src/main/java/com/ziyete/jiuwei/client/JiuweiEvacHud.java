package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 紧急撤离倒计时：屏幕中央大标题 + 秒数。
 * 服务端每秒推一次 EvacHudPacket；500 格内的玩家都会收到。
 *
 * 注意：GuiGraphics 的 scale 会把"绘制坐标"一起放大，
 * 所以必须先 translate 到目标点，再 scale，最后按 (0,0) 相对绘制。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class JiuweiEvacHud {

    private static final int GREEN = 0xFF66FF88;
    private static final int RED = 0xFFFF5555;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int MUTED = 0xFFB8C4D0;

    private static boolean visible;
    private static boolean inside;
    private static int seconds;
    private static long lastUpdate;

    private JiuweiEvacHud() {}

    /** 网络包回调：inside = 自己是否站进圈里；xyz = 光柱中心 */
    public static void apply(int remainSeconds, boolean active, boolean inCircle, double x, double y, double z) {
        visible = active;
        inside = inCircle;
        seconds = Math.max(0, remainSeconds);
        lastUpdate = System.currentTimeMillis();
        JiuweiEvacBeam.apply(x, y, z, active);
    }

    @SubscribeEvent
    public static void register(RegisterGuiOverlaysEvent event) {
        event.registerAboveAll("jiuwei_evac", JiuweiEvacHud::render);
    }

    private static void render(ForgeGui gui, GuiGraphics g, float partialTick, int width, int height) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.player == null) {
            return;
        }
        // 没在倒计时 / 3 秒没收到新包（撤离传送后不会再推包，避免大标题挂在屏幕上）
        if (!visible || System.currentTimeMillis() - lastUpdate > 3000L) {
            visible = false;
            prompt(mc, g, width, height);
            return;
        }

        String title = "紧急撤离";
        String clock = String.format("%02d:%02d", seconds / 60, seconds % 60);
        String hint = "站进绿色光圈内 · 圈外不算";

        float cx = width / 2.0F;
        float top = height / 4.0F;

        // 标题：2 倍
        g.pose().pushPose();
        g.pose().translate(cx, top, 0.0F);
        g.pose().scale(2.0F, 2.0F, 1.0F);
        g.drawString(mc.font, title, -mc.font.width(title) / 2, 0, GREEN, true);
        g.pose().popPose();

        // 倒计时：3 倍。站进圈里变绿，圈外正常白（最后 10 秒转红催人）
        g.pose().pushPose();
        g.pose().translate(cx, top + 26.0F, 0.0F);
        g.pose().scale(3.0F, 3.0F, 1.0F);
        int clockColor = inside ? GREEN : (seconds <= 10 ? RED : WHITE);
        g.drawString(mc.font, clock, -mc.font.width(clock) / 2, 0, clockColor, true);
        g.pose().popPose();

        // 副标题
        g.drawString(mc.font, hint, (int) (cx - mc.font.width(hint) / 2.0F),
                (int) (top + 26.0F + mc.font.lineHeight * 3.0F + 10.0F), MUTED, true);
    }

    /**
     * 站在撤离点旁边（16 格内）时，屏幕中下方给一条带框的"按 F"。
     * 准星压在九尾身上就不画：那时候 F 归九尾补给/面板，提示不能误导人。
     * 0.5.21：再分两态——准星真的指向这个点才写"按 F 撤离"，没指向时给灰字让玩家先对准，
     * 免得"站在旁边随手一按就撤"或者"明明能撤却按了没反应"。
     */
    private static void prompt(Minecraft mc, GuiGraphics g, int width, int height) {
        if (mc.screen != null || com.ziyete.jiuwei.client.JiuweiClientState.isDowned()) {
            return;
        }
        int[] near = EvacPointClient.nearest(com.ziyete.jiuwei.client.JiuweiKeyHandler.EVAC_RANGE);
        if (near == null || JiuweiKeyHandler.crosshairOnFoxEntity()) {
            return;
        }
        boolean aim = JiuweiKeyHandler.evacAimedAt(near);
        if (!aim) {
            // 没对准时只在 8 格内提示（远远地糊一条灰字很烦）
            double d = Math.sqrt(mc.player.distanceToSqr(near[1] + 0.5D, near[2] + 0.5D, near[3] + 0.5D));
            if (d > 8.0D) {
                return;
            }
        }
        boolean urgent = near[0] == 1;
        String text = aim
                ? (urgent ? "按 F  紧急撤离（30 秒）" : "按 F  开始撤离（60 秒）")
                : "对准撤离光柱 / 脚下光圈再按 F";
        int color = aim ? (urgent ? 0xFFFFC21A : GREEN) : 0xFF9AA6B2;
        int w = mc.font.width(text);
        int cx = width / 2;
        // 撤到 height-84：给下面原版 actionbar 留出空位，上面 108 那条是字幕
        int y = height - 84;
        int x1 = cx - w / 2 - 10;
        int x2 = cx + w / 2 + 10;
        int y1 = y - 6;
        int y2 = y + mc.font.lineHeight + 6;
        g.fill(x1, y1, x2, y2, 0xA0101820);          // 半透明底
        g.fill(x1, y1, x2, y1 + 1, color);           // 四边描
        g.fill(x1, y2 - 1, x2, y2, color);
        g.fill(x1, y1, x1 + 1, y2, color);
        g.fill(x2 - 1, y1, x2, y2, color);
        g.drawString(mc.font, text, cx - w / 2, y, color, true);
    }
}
