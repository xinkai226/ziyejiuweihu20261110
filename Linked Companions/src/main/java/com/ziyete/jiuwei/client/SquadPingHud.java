package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.List;

/**
 * 队伍标注的世界定位与小图标。
 *
 * 用世界渲染阶段抄下来的真实投影矩阵把 3D 坐标投到屏幕，所以
 * 炮艇视角（FOV 被临时缩放）也不会飘。标记出屏后就贴到屏幕边缘，
 * 方便知道"队友标的东西在哪个方向"。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class SquadPingHud {

    private static final int POINT_COLOR = 0xFF41A8FF;
    private static final int ENEMY_COLOR = 0xFFFF4D4D;
    private static final int EDGE_MARGIN = 16;

    private static Matrix4f proj;
    private static Vec3 camPos;

    private SquadPingHud() {}

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            return;
        }
        try {
            proj = new Matrix4f(event.getProjectionMatrix());
            camPos = event.getCamera().getPosition();
        } catch (Throwable ignored) {
        }
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.options.hideGui) {
            return;
        }
        List<SquadPingClientState.Mark> marks = SquadPingClientState.marks();
        if (marks.isEmpty() || proj == null) {
            return;
        }
        GuiGraphics g = event.getGuiGraphics();
        int width = mc.getWindow().getGuiScaledWidth();
        int height = mc.getWindow().getGuiScaledHeight();
        for (SquadPingClientState.Mark m : marks) {
            try {
                drawOne(g, mc, m, width, height);
            } catch (Throwable ignored) {
                // 单个标记画挂不影响其它的
            }
        }
    }

    private static void drawOne(GuiGraphics g, Minecraft mc, SquadPingClientState.Mark m,
                                int width, int height) {
        boolean enemy = m.type() == SquadPingClientState.TYPE_ENEMY;
        Entity living = null;
        if (enemy) {
            // 敌人标只认"这个实体还在、还活着、我此刻真的看得见"，否则整条不画（穿墙标一律不显示）
            if (m.entityId() <= 0 || mc.level == null) {
                return;
            }
            living = mc.level.getEntity(m.entityId());
            if (living == null || !living.isAlive()) {
                return;
            }
            if (mc.player == null || !mc.player.hasLineOfSight(living)) {
                return;
            }
        }
        Vec3 pos = markerPos(mc, m);
        if (pos == null) {
            return;
        }
        Vec3 eye = camPos != null ? camPos : mc.gameRenderer.getMainCamera().getPosition();
        double cx = pos.x - eye.x;
        double cy = pos.y - eye.y;
        double cz = pos.z - eye.z;

        var cam = mc.gameRenderer.getMainCamera();
        Matrix4f view = new Matrix4f()
                .rotationX((float) Math.toRadians(cam.getXRot()))
                .mul(new Matrix4f().rotationY((float) Math.toRadians(cam.getYRot() + 180.0F)));
        Vector3f cs = new Vector3f((float) cx, (float) cy, (float) cz);
        view.transformPosition(cs);
        double depth = -cs.z;
        if (depth < 1.0D) {
            return; // 就在镜头后面 / 贴脸，不画
        }
        Vector4f clip = new Vector4f(cs.x, cs.y, cs.z, 1.0F);
        proj.transform(clip);
        if (Math.abs(clip.w) < 1.0E-4F) {
            return;
        }
        double ndcX = clip.x / clip.w;
        double ndcY = clip.y / clip.w;

        int winW = mc.getWindow().getWidth();
        int winH = mc.getWindow().getHeight();
        double scale = Math.max(1.0D, mc.getWindow().getGuiScale());
        double sx = (ndcX * 0.5D + 0.5D) * winW / scale;
        double sy = (0.5D - ndcY * 0.5D) * winH / scale;

        boolean offscreen = Math.abs(ndcX) > 1.0D || Math.abs(ndcY) > 1.0D;
        // 敌人标：出了屏幕就不画（也不再贴边做方向箭头），只留地点标贴边
        if (enemy && offscreen) {
            return;
        }
        int x = (int) Math.round(Math.max(EDGE_MARGIN, Math.min(width - EDGE_MARGIN, sx)));
        int y = (int) Math.round(Math.max(EDGE_MARGIN, Math.min(height - EDGE_MARGIN, sy)));
        if (offscreen && sx < EDGE_MARGIN) {
            x = EDGE_MARGIN;
        }
        if (offscreen && sy < EDGE_MARGIN) {
            y = EDGE_MARGIN;
        }

        int color = enemy ? ENEMY_COLOR : POINT_COLOR;
        float alpha = offscreen ? 0.55F : 1.0F;
        int argb = (color & 0x00FFFFFF) | ((int) (alpha * 255) << 24);

        // 菱形小标：四个三角用方块拼
        int r = offscreen ? 5 : 7;
        g.fill(x - r + 1, y - 1, x + r - 1, y + 1, argb);
        g.fill(x - 1, y - r + 1, x + 1, y + r - 1, argb);
        g.fill(x - r + 3, y - 3, x + r - 3, y + 3, argb);

        String label = (m.type() == SquadPingClientState.TYPE_ENEMY ? "敌人 · " : "标注 · ") + m.owner();
        int dist = (int) Math.round(Math.sqrt(mc.player.distanceToSqr(pos)));
        String text = label + "  " + dist + "m";
        int tw = mc.font.width(text);
        int tx = Math.max(2, Math.min(width - tw - 2, x - tw / 2));
        int ty = y - 20;
        g.fill(tx - 2, ty - 1, tx + tw + 2, ty + 9, 0x66000000);
        g.drawString(mc.font, text, tx, ty, argb, false);
    }

    /** 敌人标注跟着实体走；实体没了就退回标注时的坐标 */
    private static Vec3 markerPos(Minecraft mc, SquadPingClientState.Mark m) {
        if (m.entityId() > 0 && mc.level != null) {
            Entity e = mc.level.getEntity(m.entityId());
            if (e != null && e.isAlive()) {
                return e.position().add(0, e.getBbHeight() * 0.5D, 0);
            }
        }
        return new Vec3(m.x(), m.y(), m.z());
    }

    /** 给别的渲染器用：当前帧的投影矩阵（可能为 null） */
    public static Matrix4f projection() {
        return proj;
    }
}
