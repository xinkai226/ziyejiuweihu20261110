package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.JiuweiMod;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 点位透墙浮标（0.4.191）。
 *
 * 用户要解决的问题：下界 / 模组维度里点位可能在洞穴夹层、墙后，地图上给的大概坐标
 * 走到附近还是找不到。这里在世界里直接给"隔墙可见"的浮标：
 *
 *   · 撤离点（绿/黄）：800 格内取最近 **2 个**，其中 **200 格内**才画浮标文字，
 *     200~800 格交给 HUD 画屏幕边缘箭头（JiuweiWaypointHud）；
 *   · 任务点（话机）：100 格内取最近 **1 个**，直接画浮标；
 *   · 只在**非主世界、非末地**启用（主世界/末地有旅行地图图标，不缺定位手段）；
 *   · 文字用 Font.DisplayMode.SEE_THROUGH 画：不做深度测试，被墙挡住照样看得见。
 *
 * 数据来源全是客户端已有的：EvacPointClient.points()（服务端按可见性筛过）、
 * PhoneWaypointClient.spots()。不需要新网络包，黄色点"只有自己和队友看见"的规则天然成立。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class JiuweiPointMarks {

    /** 撤离点取点半径 */
    public static final double EVAC_RANGE = 800.0D;
    /** 任务点取点半径 */
    public static final double QUEST_RANGE = 100.0D;
    /** 撤离点在这个半径内才画浮标，更远的只画屏幕边缘箭头 */
    public static final double FLOATER_RANGE = 200.0D;
    /** 同屏最多几个 */
    private static final int MAX_EVAC = 2;
    private static final int MAX_QUEST = 1;
    /** 目标屏幕字高（像素） */
    private static final float TARGET_PX = 20.0F;
    private static final float SCALE_MIN = 0.02F;
    private static final float SCALE_MAX = 0.9F;
    private static final float EDGE_PAD = 12.0F;
    /** 文字浮在目标格上方多少格 */
    private static final double LIFT = 2.2D;

    public static final int KIND_GREEN = 0;
    public static final int KIND_YELLOW = 1;
    public static final int KIND_QUEST = 2;
    /** 辐射源（只在辐射维度里出现，紫色） */
    public static final int KIND_RAD = 3;

    public static final int COLOR_GREEN = 0xFF66FF88;
    public static final int COLOR_YELLOW = 0xFFFFC21A;
    public static final int COLOR_QUEST = 0xFFC08CFF;
    public static final int COLOR_RAD = 0xFFB47BFF;

    /** 一个已选中的目标 */
    public static final class Target {
        public final int kind;
        public final double x;
        public final double y;
        public final double z;
        /** 水平距离（格） */
        public final double dist;
        public final String label;

        Target(int kind, double x, double y, double z, double dist, String label) {
            this.kind = kind;
            this.x = x;
            this.y = y;
            this.z = z;
            this.dist = dist;
            this.label = label;
        }

        public int color() {
            return switch (kind) {
                case KIND_YELLOW -> COLOR_YELLOW;
                case KIND_QUEST -> COLOR_QUEST;
                case KIND_RAD -> COLOR_RAD;
                default -> COLOR_GREEN;
            };
        }

        public String name() {
            return switch (kind) {
                case KIND_YELLOW -> "紧急撤离";
                case KIND_QUEST -> "任务点";
                case KIND_RAD -> "辐射源";
                default -> "撤离点";
            };
        }
    }

    private static final List<Target> TARGETS = new ArrayList<>();

    private JiuweiPointMarks() {}

    public static List<Target> targets() {
        return TARGETS;
    }

    /** 只有非主世界、非末地才需要这套透墙标记 */
    public static boolean standardDimension(Minecraft mc) {
        if (mc.level == null) {
            return true;
        }
        return mc.level.dimension().equals(Level.OVERWORLD) || mc.level.dimension().equals(Level.END);
    }

    // ---------------- 每 tick 取点 ----------------

    public static void tick() {
        TARGETS.clear();
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            return;
        }
        if (standardDimension(mc)) {
            return;
        }
        String dim = mc.level.dimension().location().toString();
        double px = mc.player.getX();
        double pz = mc.player.getZ();

        // 辐射源：只要在辐射维度里、而且是"有圈"的阶段（静默/扩散/全图），就一直指引到位
        if (mc.level.dimension().location().getPath().equals("radiation_zone")) {
            int phase = RadiationHud.zonePhase();
            if (phase >= 0 && phase != 3) {
                double rx = RadiationHud.zoneX();
                double rz = RadiationHud.zoneZ();
                double d = Math.sqrt((px - rx) * (px - rx) + (pz - rz) * (pz - rz));
                String title = phase == 0 ? "辐射源" : "辐射区";
                TARGETS.add(new Target(KIND_RAD, rx, 65.0D, rz, d,
                        title + " " + Math.round(d) + "m"));
            }
        }

        // 撤离点：800 格内最近两个
        if (dim.equals(EvacPointClient.dimension())) {
            List<int[]> near = new ArrayList<>();
            for (int[] p : EvacPointClient.points()) {
                double dx = Math.abs(px - (p[1] + 0.5D));
                double dz = Math.abs(pz - (p[3] + 0.5D));
                double d = Math.sqrt(dx * dx + dz * dz);
                if (d <= EVAC_RANGE) {
                    near.add(p);
                }
            }
            near.sort(Comparator.comparingDouble(p -> horizontal(px, pz, p[1], p[3])));
            for (int i = 0; i < near.size() && i < MAX_EVAC; i++) {
                int[] p = near.get(i);
                double d = horizontal(px, pz, p[1], p[3]);
                int kind = p[0] == 1 ? KIND_YELLOW : KIND_GREEN;
                String title = kind == KIND_YELLOW ? "紧急撤离" : "撤离点";
                TARGETS.add(new Target(kind, p[1] + 0.5D, p[2], p[3] + 0.5D, d,
                        title + " " + Math.round(d) + "m"));
            }
        }

        // 任务点（话机）：100 格内最近一台
        if (dim.equals(PhoneWaypointClient.dimension())) {
            BlockPos best = null;
            double bestD = QUEST_RANGE;
            for (BlockPos pos : PhoneWaypointClient.spots()) {
                double d = horizontal(px, pz, pos.getX(), pos.getZ());
                if (d <= bestD) {
                    bestD = d;
                    best = pos;
                }
            }
            if (best != null) {
                TARGETS.add(new Target(KIND_QUEST, best.getX() + 0.5D, best.getY(), best.getZ() + 0.5D,
                        bestD, "任务点 " + Math.round(bestD) + "m"));
            }
        }
    }

    private static double horizontal(double px, double pz, double tx, double tz) {
        double dx = px - (tx + 0.5D);
        double dz = pz - (tz + 0.5D);
        return Math.sqrt(dx * dx + dz * dz);
    }

    // ---------------- 渲染 ----------------

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.screen != null || mc.options.hideGui) {
            return;
        }
        if (TARGETS.isEmpty()) {
            return;
        }
        Camera cam = event.getCamera();
        Vec3 eye = cam.getPosition();
        float yawDeg = cam.getYRot();
        float pitchDeg = cam.getXRot();
        double yaw = Math.toRadians(yawDeg);
        double pitch = Math.toRadians(pitchDeg);
        double cp = Math.cos(pitch);
        double sp = Math.sin(pitch);
        double fx = -Math.sin(yaw) * cp;
        double fy = -sp;
        double fz = Math.cos(yaw) * cp;

        double fov = mc.options.fov().get();
        double tanV = Math.tan(Math.toRadians(fov * 0.5));
        int winW = mc.getWindow().getWidth();
        int winH = mc.getWindow().getHeight();
        float aspect = (float) winW / (float) winH;

        Matrix4f view = new Matrix4f()
                .rotationX((float) Math.toRadians(pitchDeg))
                .mul(new Matrix4f().rotationY((float) Math.toRadians(yawDeg + 180.0F)));
        Matrix4f billboard = new Matrix4f().rotation(cam.rotation());

        float oldFogStart = RenderSystem.getShaderFogStart();
        float oldFogEnd = RenderSystem.getShaderFogEnd();
        RenderSystem.setShaderFogStart(-1000.0F);
        RenderSystem.setShaderFogEnd(1_000_000.0F);

        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();
        for (Target t : TARGETS) {
            // 撤离点超过 200 格不画浮标（交给 HUD 边缘箭头），任务点/辐射源一律画
            if (t.kind != KIND_QUEST && t.kind != KIND_RAD && t.dist > FLOATER_RANGE) {
                continue;
            }
            double dx = t.x - eye.x;
            double dy = t.y + LIFT - eye.y;
            double dz = t.z - eye.z;
            double zc = dx * fx + dy * fy + dz * fz;
            if (zc < 4.0D) {
                continue;
            }
            Vector3f cs = new Vector3f((float) dx, (float) dy, (float) dz);
            view.transformPosition(cs);
            float depth = -cs.z;
            if (depth < 4.0F) {
                continue;
            }
            double worldH = TARGET_PX * 2.0 * depth * tanV / (double) winH;
            float scale = (float) (worldH / 9.0);
            if (scale < SCALE_MIN) {
                scale = SCALE_MIN;
            } else if (scale > SCALE_MAX) {
                scale = SCALE_MAX;
            }
            int w = mc.font.width(t.label);
            float ndcX = cs.x / (depth * (float) tanV * aspect);
            float ndcY = cs.y / (depth * (float) tanV);
            float sx = (ndcX * 0.5F + 0.5F) * winW;
            float sy = (1.0F - (ndcY * 0.5F + 0.5F)) * winH;
            float wPx = (w * scale) * winW / (2.0F * depth * (float) tanV * aspect);
            float hPx = 9.0F * scale * winH / (2.0F * depth * (float) tanV);
            // 出屏的不画：HUD 那层会补屏幕边缘箭头
            if (sx - wPx / 2.0F < EDGE_PAD || sx + wPx / 2.0F > winW - EDGE_PAD
                    || sy - hPx / 2.0F < EDGE_PAD || sy + hPx / 2.0F > winH - EDGE_PAD) {
                continue;
            }
            Matrix4f matrix = new Matrix4f(view)
                    .translate((float) dx, (float) dy, (float) dz)
                    .mul(billboard)
                    .scale(-scale, -scale, scale);
            // SEE_THROUGH = 不做深度测试，隔墙可见；FULL_BRIGHT 永远亮
            mc.font.drawInBatch(t.label, -w * 0.5F, -mc.font.lineHeight * 0.5F, t.color(), true,
                    matrix, buffer, Font.DisplayMode.SEE_THROUGH, 0, LightTexture.FULL_BRIGHT);
        }
        buffer.endBatch();

        RenderSystem.setShaderFogStart(oldFogStart);
        RenderSystem.setShaderFogEnd(oldFogEnd);
    }
}
