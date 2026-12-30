package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 点位指路 HUD（0.4.191）。
 *
 * 两块内容，只在**非主世界、非末地**显示（主世界/末地有旅行地图图标，不缺这一层）：
 *
 * 1. 左下角竖排指路条：200 格内的目标，最多两行，例如
 *      「撤离点 34格 东北」（绿）
 *      「紧急撤离 18格 东南」（金）
 *    方位按世界八方位算（北 = -Z，东 = +X），跟地图上的方向一致。
 *
 * 2. 屏幕边缘箭头：800 格内但超过 200 格、或者转到屏幕外的撤离点，
 *    在屏幕边上画一个小三角 + 距离，例如「撤离点 620m」，告诉玩家往哪边找。
 *
 * 取点统一来自 JiuweiPointMarks.targets()（撤离点 800 内最近 2 个 + 话机 100 内最近 1 台），
 * 保证浮标、指路条、边缘箭头三处说的是同两个点。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class JiuweiWaypointHud {

    private static final int COLOR_BG = 0x90101820;
    /** 屏幕边缘内缩 */
    private static final float PAD_X = 16.0F;
    private static final float PAD_Y = 18.0F;
    /** 指路条最多几行 */
    private static final int MAX_ROWS = 3;
    /** 指路条距离上限 */
    private static final double ROW_RANGE = 200.0D;
    private static final String[] DIRS = {"北", "东北", "东", "东南", "南", "西南", "西", "西北"};

    private JiuweiWaypointHud() {}

    @SubscribeEvent
    public static void register(RegisterGuiOverlaysEvent event) {
        event.registerAboveAll("jiuwei_waypoint", JiuweiWaypointHud::render);
    }

    private static void render(ForgeGui gui, GuiGraphics g, float partialTick, int width, int height) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.options.hideGui || mc.screen != null) {
            return;
        }
        if (JiuweiPointMarks.standardDimension(mc)) {
            return;
        }
        List<JiuweiPointMarks.Target> targets = JiuweiPointMarks.targets();
        if (targets.isEmpty()) {
            return;
        }
        drawRows(mc, g, width, height, targets);
        drawEdgeArrows(mc, g, width, height, targets);
    }

    // ---------------- 左下指路条 ----------------

    private static void drawRows(Minecraft mc, GuiGraphics g, int width, int height,
                                 List<JiuweiPointMarks.Target> targets) {
        List<JiuweiPointMarks.Target> near = new ArrayList<>();
        JiuweiPointMarks.Target rad = null;
        for (JiuweiPointMarks.Target t : targets) {
            // 辐射源不限距离：空投落地就得知道泄漏点在哪边，不能等走到 200 格内才显示
            if (t.kind == JiuweiPointMarks.KIND_RAD) {
                rad = t;
                continue;
            }
            if (t.dist <= ROW_RANGE) {
                near.add(t);
            }
        }
        near.sort(Comparator.comparingDouble(t -> t.dist));
        if (rad != null) {
            near.add(0, rad);
        }
        if (near.isEmpty()) {
            return;
        }
        int lineH = mc.font.lineHeight + 3;
        // 从 hotbar 上方往上排，避免压到物品栏
        int y = height - 40 - lineH;
        for (int i = 0; i < near.size() && i < MAX_ROWS; i++) {
            JiuweiPointMarks.Target t = near.get(i);
            String dir = direction(mc.player.getX(), mc.player.getZ(), t.x, t.z);
            String text = t.name() + " " + Math.round(t.dist) + "格 " + dir;
            int w = mc.font.width(text);
            int x = 6;
            g.fill(x - 3, y - 2, x + w + 4, y + lineH - 2, COLOR_BG);
            g.fill(x - 3, y - 2, x - 2, y + lineH - 2, t.color());
            g.drawString(mc.font, text, x, y, t.color(), true);
            y -= lineH;
        }
    }

    /** 世界八方位：北 = -Z，东 = +X */
    private static String direction(double px, double pz, double tx, double tz) {
        double angle = Math.toDegrees(Math.atan2(tx - px, -(tz - pz)));
        if (angle < 0) {
            angle += 360.0D;
        }
        int idx = (int) Math.round(angle / 45.0D) % 8;
        return DIRS[idx];
    }

    // ---------------- 屏幕边缘箭头 ----------------

    private static void drawEdgeArrows(Minecraft mc, GuiGraphics g, int width, int height,
                                       List<JiuweiPointMarks.Target> targets) {
        Camera cam = mc.gameRenderer.getMainCamera();
        if (cam == null) {
            return;
        }
        Vec3 eye = cam.getPosition();
        float yawDeg = cam.getYRot();
        float pitchDeg = cam.getXRot();
        double fov = mc.options.fov().get();
        double tanV = Math.tan(Math.toRadians(fov * 0.5));
        float aspect = (float) width / (float) height;
        Matrix4f view = new Matrix4f()
                .rotationX((float) Math.toRadians(pitchDeg))
                .mul(new Matrix4f().rotationY((float) Math.toRadians(yawDeg + 180.0F)));

        for (JiuweiPointMarks.Target t : targets) {
            // 只处理撤离点：200 格内是浮标的活，屏幕内且近的不需要箭头
            if (t.kind == JiuweiPointMarks.KIND_QUEST || t.dist > JiuweiPointMarks.EVAC_RANGE) {
                continue;
            }
            double dx = t.x - eye.x;
            double dy = t.y + 1.0D - eye.y;
            double dz = t.z - eye.z;
            Vector3f cs = new Vector3f((float) dx, (float) dy, (float) dz);
            view.transformPosition(cs);
            float depth = -cs.z;
            float sx;
            float sy;
            boolean behind = depth < 1.0F;
            if (behind) {
                // 目标在背后：按相机右向的符号放到左右边缘
                sx = cs.x >= 0 ? width + 50.0F : -50.0F;
                sy = height / 2.0F;
            } else {
                float ndcX = cs.x / (depth * (float) tanV * aspect);
                float ndcY = cs.y / (depth * (float) tanV);
                sx = (ndcX * 0.5F + 0.5F) * width;
                sy = (1.0F - (ndcY * 0.5F + 0.5F)) * height;
                // 已经在屏幕内、且不贴边的：不画箭头（浮标会负责 200 内，远处留空不碍事）
                if (sx > PAD_X && sx < width - PAD_X && sy > PAD_Y && sy < height - PAD_Y) {
                    continue;
                }
            }

            int cx;
            int cy;
            int dir;
            if (sx < PAD_X) {
                cx = (int) PAD_X;
                cy = clamp(sy, PAD_Y + 6, height - PAD_Y - 6);
                dir = 1;    // 指左
            } else if (sx > width - PAD_X) {
                cx = width - (int) PAD_X;
                cy = clamp(sy, PAD_Y + 6, height - PAD_Y - 6);
                dir = 0;    // 指右
            } else if (sy < PAD_Y) {
                cx = clamp(sx, PAD_X, width - PAD_X);
                cy = (int) PAD_Y;
                dir = 3;    // 指上
            } else if (sy > height - PAD_Y) {
                cx = clamp(sx, PAD_X, width - PAD_X);
                cy = height - (int) PAD_Y;
                dir = 2;    // 指下
            } else {
                // 屏幕上沿之外 / 极端角度兜底：贴在顶部中间
                cx = clamp(sx, PAD_X, width - PAD_X);
                cy = (int) PAD_Y;
                dir = 3;
            }

            triangle(g, cx, cy, dir, t.color());

            String text = t.name() + " " + Math.round(t.dist) + "m";
            int w = mc.font.width(text);
            int tx;
            int ty;
            if (dir == 0) {
                tx = cx - 8 - w;
                ty = cy - 4;
            } else if (dir == 1) {
                tx = cx + 8;
                ty = cy - 4;
            } else if (dir == 3) {
                tx = cx - w / 2;
                ty = cy + 8;
            } else {
                tx = cx - w / 2;
                ty = cy - 12;
            }
            tx = clamp(tx, 2, width - w - 2);
            ty = clamp(ty, 2, height - mc.font.lineHeight - 2);
            g.fill(tx - 3, ty - 2, tx + w + 3, ty + mc.font.lineHeight, COLOR_BG);
            g.drawString(mc.font, text, tx, ty, t.color(), true);
        }
    }

    /** 5px 小三角：0 右 / 1 左 / 2 下 / 3 上 */
    private static void triangle(GuiGraphics g, int x, int y, int dir, int color) {
        int s = 6;
        for (int i = 0; i < s; i++) {
            int len = s - i;
            switch (dir) {
                case 0 -> g.fill(x + i, y - len + 1, x + i + 1, y + len, color);
                case 1 -> g.fill(x - i - 1, y - len + 1, x - i, y + len, color);
                case 3 -> g.fill(x - len + 1, y - i - 1, x + len, y - i, color);
                default -> g.fill(x - len + 1, y + i, x + len, y + i + 1, color);
            }
        }
    }

    private static int clamp(double v, double min, double max) {
        return (int) Math.max(min, Math.min(max, v));
    }
}
