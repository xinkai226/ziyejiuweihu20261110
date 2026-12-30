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
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * 队友蓝框：只有"我队里的人"才看得见，敌人 / 外人 / 不在队伍时一律不画。
 *
 * 以前这条需求只落在文字条上（左下角成员名单），人身上什么都没有；
 * 现在补一个世界空间的蓝色线框，套在每个活着的队友身上，穿墙也看得见，
 * 方便联机时一眼认出自己人。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE,
        value = net.minecraftforge.api.distmarker.Dist.CLIENT)
public final class SquadOutline {

    /** 蓝色描边（跟 HUD 队伍条同一个蓝） */
    private static final float CR = 0.32F;
    private static final float CG = 0.72F;
    private static final float CB = 1.00F;
    private static final float CA = 0.95F;
    /** 超过这个距离就不画了（再远也只是一点像素） */
    private static final double MAX_DIST = 320.0D;

    private SquadOutline() {}

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        Player me = mc.player;
        ClientLevel level = mc.level;
        if (me == null || level == null) {
            return;
        }
        if (!SquadClientState.hasSquad()) {
            return;
        }
        List<String> squad = SquadClientState.members();
        if (squad.size() < 2) {
            return; // 队里只有自己一个人，没有要标的对象
        }

        List<Player> mates = new ArrayList<>(4);
        for (Player p : level.players()) {
            if (p == me || !p.isAlive()) {
                continue;
            }
            if (p.isInvisibleTo(me) && !p.isSpectator()) {
                continue;
            }
            if (p.distanceToSqr(me) > MAX_DIST * MAX_DIST) {
                continue;
            }
            if (!inSquad(squad, p)) {
                continue;
            }
            mates.add(p);
        }
        if (mates.isEmpty()) {
            return;
        }

        PoseStack pose = event.getPoseStack();
        Vec3 cam = event.getCamera().getPosition();
        float partial = event.getPartialTick();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        VertexConsumer lines = buffers.getBuffer(RenderType.lines());

        RenderSystem.enableBlend();
        RenderSystem.disableDepthTest();   // 穿墙可见：队友跑到坡后面 / 屋里也能看见
        RenderSystem.depthMask(false);
        RenderSystem.lineWidth(2.0F);
        try {
            pose.pushPose();
            pose.translate(-cam.x, -cam.y, -cam.z);
            Matrix4f mv = pose.last().pose();
            for (Player p : mates) {
                double dx = Mth.lerp(partial, p.xo, p.getX()) - p.getX();
                double dy = Mth.lerp(partial, p.yo, p.getY()) - p.getY();
                double dz = Mth.lerp(partial, p.zo, p.getZ()) - p.getZ();
                AABB box = p.getBoundingBox().inflate(0.10D, 0.05D, 0.10D).move(dx, dy, dz);
                drawWireBox(lines, mv, box);
            }
            pose.popPose();
        } catch (Throwable ignored) {
            // 渲染层出错绝不能让游戏崩，宁可这一帧没框
        } finally {
            buffers.endBatch(RenderType.lines());
            RenderSystem.depthMask(true);
            RenderSystem.enableDepthTest();
            RenderSystem.lineWidth(1.0F);
            RenderSystem.disableBlend();
        }
    }

    /** 名字对不对得上（离线账号名 / 大小写都算） */
    private static boolean inSquad(List<String> squad, Player p) {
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
        // 下面 4 条
        line(vb, mv, x0, y0, z0, x1, y0, z0);
        line(vb, mv, x1, y0, z0, x1, y0, z1);
        line(vb, mv, x1, y0, z1, x0, y0, z1);
        line(vb, mv, x0, y0, z1, x0, y0, z0);
        // 上面 4 条
        line(vb, mv, x0, y1, z0, x1, y1, z0);
        line(vb, mv, x1, y1, z0, x1, y1, z1);
        line(vb, mv, x1, y1, z1, x0, y1, z1);
        line(vb, mv, x0, y1, z1, x0, y1, z0);
        // 4 条立柱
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

    /** 退出世界时把队伍状态清掉，避免"退队 / 换存档了左下角还挂着旧名单" */
    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        SquadClientState.clear();
        SquadQuestClientState.clear();
        SquadPingClientState.clear();
    }
}
