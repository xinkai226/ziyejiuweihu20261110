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
 * 辐射圈状态条（右上角两行）。
 *
 * 第一行：阶段名 + 本阶段剩余时间（全图阶段还会带半径）。
 * 第二行：站在圈里是红字「辐射侵蚀中」，圈外是灰字「边界 xx 格」。
 * 服务端每秒推一次 RadStatePacket，3 秒没新包就自己隐藏（换维度/出图不会留残影）。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class RadiationHud {

    private static final int PURPLE = 0xFFB47BFF;
    private static final int RED = 0xFFFF5A5A;
    private static final int MUTED = 0xFF9A93AD;
    private static final int BG = 0x90181024;

    private static boolean visible;
    private static int phase;
    private static int remainSeconds;
    private static float radius;
    private static float centerX;
    private static float centerZ;
    private static boolean inZone;
    private static float edge;
    private static int shield;
    private static long lastUpdate;
    /** 上一次推给旅行地图的半径 / 阶段：变化够大才重画，别每秒刷 */
    private static float mapRadius = -1.0F;
    private static int mapPhase = -1;
    /** 上次画辐射圈时所在的维度（换维度必须重画一次，否则进图不显示） */
    private static String mapDim = "?";

    private RadiationHud() {}

    public static void apply(int phase, int remainSeconds, float radius,
                             float centerX, float centerZ, boolean inZone, float edge, int shield) {
        RadiationHud.phase = phase;
        RadiationHud.remainSeconds = Math.max(0, remainSeconds);
        RadiationHud.radius = radius;
        RadiationHud.centerX = centerX;
        RadiationHud.centerZ = centerZ;
        RadiationHud.inZone = inZone;
        RadiationHud.edge = edge;
        RadiationHud.shield = Math.max(0, shield);
        RadiationHud.visible = true;
        lastUpdate = System.currentTimeMillis();
        syncMap();
    }

    /** 辐射圈要不要重画：阶段换了、半径变了 10 格以上，或者刚换维度（进图那一刻就得画上） */
    private static void syncMap() {
        String dim = net.minecraft.client.Minecraft.getInstance().level == null ? "?"
                : net.minecraft.client.Minecraft.getInstance().level.dimension().location().toString();
        boolean dimChanged = !dim.equals(mapDim);
        boolean phaseChanged = phase != mapPhase;
        boolean radiusChanged = Math.abs(radius - mapRadius) >= 10.0F;
        if (!dimChanged && !phaseChanged && !radiusChanged) {
            return;
        }
        mapDim = dim;
        mapPhase = phase;
        mapRadius = radius;
        try {
            com.ziyete.jiuwei.client.JourneyMapPhonePlugin.refreshRad();
        } catch (Throwable ignored) {
            // 没装旅行地图 / 还没初始化：地图上不画圈，其它照常
        }
    }

    public static float zoneX() {
        return centerX;
    }

    public static float zoneZ() {
        return centerZ;
    }

    public static float zoneRadius() {
        return visible ? radius : 0.0F;
    }

    public static int zonePhase() {
        return visible ? phase : -1;
    }

    @SubscribeEvent
    public static void register(RegisterGuiOverlaysEvent event) {
        event.registerAboveAll("jiuwei_rad", RadiationHud::render);
    }

    private static void render(ForgeGui gui, GuiGraphics g, float partialTick, int width, int height) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.player == null) {
            return;
        }
        if (!visible || System.currentTimeMillis() - lastUpdate > 3000L) {
            visible = false;
            return;
        }

        String title = name(phase);
        String clock = String.format("%02d:%02d", remainSeconds / 60, remainSeconds % 60);
        String line1 = title + " · " + clock;
        if (phase == 1) {
            line1 = line1 + " · R " + (int) radius;
        }
        String line2 = inZone ? "☢ 辐射侵蚀中" : "边界 " + Math.abs((int) edge) + " 格";
        int color1 = phase == 2 ? RED : PURPLE;
        int color2 = inZone ? RED : MUTED;

        int w = Math.max(mc.font.width(line1), mc.font.width(line2));
        int x = width - w - 8;
        int y = 6;
        g.fill(x - 4, y - 3, width - 4, y + mc.font.lineHeight * 2 + 3, BG);
        g.fill(x - 4, y - 3, width - 4, y - 2, color1);
        g.drawString(mc.font, line1, x, y, color1, true);
        g.drawString(mc.font, line2, x, y + mc.font.lineHeight + 1, color2, true);

        // 防护蓝条不画在这里了 —— 已经挪到左下角的护甲板面板上（JiuweiPlateHud.drawPanel）

        // 站在圈里：四周压暗（vignette）+ 一层极淡的红，配合雾把人闷住
        if (inZone) {
            drawVignette(g, width, height);
        }
    }

    /** 四边羽化的暗角，十几层叠出渐变（淡蓝，只做氛围，不挡视线） */
    private static void drawVignette(GuiGraphics g, int width, int height) {
        int bands = 10;
        int depth = Math.min(width, height) / 4;
        int tint = 0x1E2E6BC0; // 蓝
        for (int i = 0; i < bands; i++) {
            int alpha = (int) (34.0F * (1.0F - (float) i / bands));
            int color = (alpha << 24) | (tint & 0x00FFFFFF);
            int a = depth * i / bands;
            int b = depth * (i + 1) / bands;
            g.fill(0, a, width, b, color);
            g.fill(0, height - b, width, height - a, color);
            g.fill(a, 0, b, height, color);
            g.fill(width - b, 0, width - a, height, color);
        }
        g.fill(0, 0, width, height, 0x0C12325E);
    }

    /** 圈里就是"正在被辐射"，雾和暗角都看这个 */
    public static boolean inZone() {
        return visible && inZone;
    }

    /** 这一帧的辐射状态还有效（3 秒没新包就失效） */
    public static boolean active() {
        return visible && System.currentTimeMillis() - lastUpdate <= 3000L;
    }

    /** 当前阶段：1 扩散 / 2 全图 / 3 消退 / 0 静默 */
    public static int phase() {
        return visible ? phase : 0;
    }

    /** 当前防护池秒数（护甲板面板上的蓝条要读这个） */
    public static int shield() {
        return shield;
    }

    private static String name(int phase) {
        return switch (phase) {
            case 1 -> "辐射扩散";
            case 2 -> "全图辐射";
            case 3 -> "辐射消退";
            default -> "静默期";
        };
    }
}
