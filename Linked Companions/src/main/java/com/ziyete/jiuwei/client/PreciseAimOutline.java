package com.ziyete.jiuwei.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.List;

/**
 * 「精确瞄准」铭刻的红色描边：视野锥内的**非队友**玩家套一圈红线。
 *
 * <p>按 0.6.76 的口径：
 * <ul>
 *   <li>锥角 30°（半角 15°）、距离 ≤ 100 格；</li>
 *   <li>**不标队友**：自己队里的人交给 {@link SquadOutline} 的蓝框，这里跳过；</li>
 *   <li>不显血条、不出任何提示文字；</li>
 *   <li>纯客户端，不发包、不改服务端状态。</li>
 * </ul>
 *
 * <p>没装这个铭刻（等级 0）时整段直接返回，零开销。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE,
        value = net.minecraftforge.api.distmarker.Dist.CLIENT)
public final class PreciseAimOutline {

    /** 敌人红线 */
    private static final float CR = 1.00F;
    private static final float CG = 0.26F;
    private static final float CB = 0.26F;
    private static final float CA = 0.95F;

    /** 作用距离：100 格 */
    private static final double MAX_DIST = 100.0D;
    /** 锥角 30° → 半角 15° 的余弦 */
    private static final double HALF_ANGLE_COS = Math.cos(Math.toRadians(15.0D));

    private PreciseAimOutline() {}

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            return;
        }
        if (TacticalClientState.aimLevel() <= 0) {
            return;                                  // 没装铭刻：什么都不画
        }
        Minecraft mc = Minecraft.getInstance();
        Player me = mc.player;
        ClientLevel level = mc.level;
        if (me == null || level == null) {
            return;
        }

        Vec3 eye = me.getEyePosition(event.getPartialTick());
        Vec3 look = me.getViewVector(event.getPartialTick()).normalize();
        List<String> squad = SquadClientState.hasSquad() ? SquadClientState.members() : List.of();

        PoseStack pose = event.getPoseStack();
        Vec3 cam = event.getCamera().getPosition();
        float partial = event.getPartialTick();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        VertexConsumer lines = buffers.getBuffer(RenderType.lines());

        RenderSystem.enableBlend();
        RenderSystem.disableDepthTest();              // 穿墙可见，和队友蓝框保持一致
        RenderSystem.depthMask(false);
        RenderSystem.lineWidth(2.0F);
        try {
            pose.pushPose();
            pose.translate(-cam.x, -cam.y, -cam.z);
            Matrix4f mv = pose.last().pose();
            for (Player p : level.players()) {
                if (p == me || !p.isAlive()) {
                    continue;
                }
                if (p.isSpectator()) {
                    continue;
                }
                if (inSquad(squad, p)) {
                    continue;                         // 队友不标红
                }
                Vec3 target = p.getEyePosition(event.getPartialTick());
                Vec3 dir = target.subtract(eye);
                double dist = dir.length();
                if (dist < 0.5D || dist > MAX_DIST) {
                    continue;
                }
                if (dir.normalize().dot(look) < HALF_ANGLE_COS) {
                    continue;                         // 不在 30° 锥内
                }
                double dx = Mth.lerp(partial, p.xo, p.getX()) - p.getX();
                double dy = Mth.lerp(partial, p.yo, p.getY()) - p.getY();
                double dz = Mth.lerp(partial, p.zo, p.getZ()) - p.getZ();
                AABB box = p.getBoundingBox().inflate(0.10D, 0.05D, 0.10D).move(dx, dy, dz);
                drawWireBox(lines, mv, box);
            }
            pose.popPose();
        } catch (Throwable ignored) {
            // 渲染层出错不能让游戏崩，宁可这一帧没框
        } finally {
            buffers.endBatch(RenderType.lines());
            RenderSystem.depthMask(true);
            RenderSystem.enableDepthTest();
            RenderSystem.lineWidth(1.0F);
            RenderSystem.disableBlend();
        }
    }

    private static boolean inSquad(List<String> squad, Player p) {
        if (squad.isEmpty()) {
            return false;
        }
        String name = p.getName().getString();
        String scoreboard = p.getScoreboardName();
        for (String n : squad) {
            if (n.equalsIgnoreCase(name) || n.equalsIgnoreCase(scoreboard)) {
                return true;
            }
        }
        return false;
    }

    private static void drawWireBox(VertexConsumer vb, Matrix4f mv, AABB b) {
        float x0 = (float) b.minX;
        float y0 = (float) b.minY;
        float z0 = (float) b.minZ;
        float x1 = (float) b.maxX;
        float y1 = (float) b.maxY;
        float z1 = (float) b.maxZ;
        line(vb, mv, x0, y0, z0, x1, y0, z0);
        line(vb, mv, x1, y0, z0, x1, y0, z1);
        line(vb, mv, x1, y0, z1, x0, y0, z1);
        line(vb, mv, x0, y0, z1, x0, y0, z0);
        line(vb, mv, x0, y1, z0, x1, y1, z0);
        line(vb, mv, x1, y1, z0, x1, y1, z1);
        line(vb, mv, x1, y1, z1, x0, y1, z1);
        line(vb, mv, x0, y1, z1, x0, y1, z0);
        line(vb, mv, x0, y0, z0, x0, y1, z0);
        line(vb, mv, x1, y0, z0, x1, y1, z0);
        line(vb, mv, x1, y0, z1, x1, y1, z1);
        line(vb, mv, x0, y0, z1, x0, y1, z1);
    }

    private static void line(VertexConsumer vb, Matrix4f mv, float x1, float y1, float z1,
                             float x2, float y2, float z2) {
        float dx = x2 - x1;
        float dy = y2 - y1;
        float dz = z2 - z1;
        float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1.0E-6F) {
            return;
        }
        float nx = dx / len;
        float ny = dy / len;
        float nz = dz / len;
        Vector3f a = new Vector3f(x1, y1, z1);
        Vector3f b = new Vector3f(x2, y2, z2);
        mv.transformPosition(a);
        mv.transformPosition(b);
        vb.vertex(a.x(), a.y(), a.z()).color(CR, CG, CB, CA).normal(nx, ny, nz).endVertex();
        vb.vertex(b.x(), b.y(), b.z()).color(CR, CG, CB, CA).normal(nx, ny, nz).endVertex();
    }
}
