package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.client.ui.UiTheme;
import com.ziyete.jiuwei.network.JiuweiNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;
import com.mojang.blaze3d.platform.InputConstants;

import java.util.ArrayList;
import java.util.List;

/**
 * ALT 键：单击 = 原地标一个点；长按 = 打开轮盘（邀请入队 / 离开队伍 / 标注敌人）。
 *
 * <p>轮盘不是 Screen：不暂停、不吞输入，WASD 照常能走（这就是"打开面板不影响移动"）。
 * 打开时把鼠标从锁定态放开，用光标相对屏幕中心的方向选扇区；
 * 松手就执行选中的那一项，光标放回中心没选任何一项 = 当普通标注处理。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class AllyWheel {

    /** 按住多久算"长按开轮盘" */
    private static final long HOLD_MS = 280L;
    /** 死区半径（像素）：光标在中心这一圈里松手 = 普通标注 */
    private static final double DEAD_ZONE = 26.0D;
    private static final int RADIUS = 96;
    /** 扇形环的内外半径 / 每个扇形的细分段数 */
    private static final double INNER = 34.0D;
    private static final double OUTER = 92.0D;
    private static final int SEGMENTS = 22;
    private static final int CARD_W = 104;
    private static final int CARD_H = 30;

    private static boolean held;
    private static boolean opened;
    private static long heldAt;
    private static int hover = -1;
    private static String status = "";

    private AllyWheel() {}

    /** 四宫格饼状轮盘：上 邀请入队 / 右 同意入队 / 下 标注敌人 / 左 离开队伍 */
    private static final String[] LABELS = {"邀请入队", "同意入队", "标注敌人", "离开队伍"};
    private static final double[] ANGLES = {-Math.PI / 2, 0.0D, Math.PI / 2, Math.PI};
    /** 每个扇区张开的半角（4 个 90° 扇区拼成一整圈） */
    private static final double SECTOR_HALF = Math.toRadians(45.0D);

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            reset();
            return;
        }
        if (mc.screen != null) {
            // 开了别的界面就整个收起，避免鼠标状态卡在"已放开"里
            if (opened) {
                mc.mouseHandler.grabMouse();
            }
            reset();
            return;
        }
        boolean down = keyDown(mc, GLFW.GLFW_KEY_LEFT_ALT) || keyDown(mc, GLFW.GLFW_KEY_RIGHT_ALT);
        long now = System.currentTimeMillis();
        if (down && !held) {
            held = true;
            heldAt = now;
            status = "";
            return;
        }
        if (down && held && !opened && now - heldAt >= HOLD_MS) {
            openWheel(mc);
            return;
        }
        if (!down && held) {
            held = false;
            if (opened) {
                int idx = hover;
                closeWheel(mc);
                fire(mc, idx);
            } else if (now - heldAt < HOLD_MS) {
                quickMark(mc);
            }
        }
    }

    private static boolean keyDown(Minecraft mc, int key) {
        try {
            return InputConstants.isKeyDown(mc.getWindow().getWindow(), key);
        } catch (Throwable t) {
            return false;
        }
    }

    /** 光标位置换成 GUI 缩放坐标（和卡片、屏幕中心同一个坐标系） */
    private static double[] cursorGui(Minecraft mc, int guiW, int guiH) {
        double wx;
        double wy;
        int winW = 1;
        int winH = 1;
        try {
            winW = Math.max(1, mc.getWindow().getWidth());
            winH = Math.max(1, mc.getWindow().getHeight());
        } catch (Throwable ignored) {
        }
        try (org.lwjgl.system.MemoryStack stack = org.lwjgl.system.MemoryStack.stackPush()) {
            java.nio.DoubleBuffer bx = stack.mallocDouble(1);
            java.nio.DoubleBuffer by = stack.mallocDouble(1);
            GLFW.glfwGetCursorPos(mc.getWindow().getWindow(), bx, by);
            wx = bx.get(0);
            wy = by.get(0);
        } catch (Throwable t) {
            // 拿不到就用旧接口，至少别崩
            wx = mc.mouseHandler.xpos();
            wy = mc.mouseHandler.ypos();
        }
        return new double[]{wx / winW * guiW, wy / winH * guiH};
    }

    /** 松手之后的反馈一律走行动栏：以前写进 status 只在轮盘还开着时画，一关就看不见，玩家以为"啥也没发生" */
    private static void say(Minecraft mc, String text) {
        status = text;
        if (mc.player != null) {
            mc.player.displayClientMessage(net.minecraft.network.chat.Component.literal(text), true);
        }
        com.mojang.logging.LogUtils.getLogger().info("[ALT] {}", text);
    }

    private static void reset() {
        held = false;
        opened = false;
        hover = -1;
    }

    private static void openWheel(Minecraft mc) {
        opened = true;
        hover = -1;
        try {
            mc.mouseHandler.releaseMouse();
        } catch (Throwable ignored) {
        }
    }

    private static void closeWheel(Minecraft mc) {
        opened = false;
        hover = -1;
        try {
            mc.mouseHandler.grabMouse();
        } catch (Throwable ignored) {
        }
    }

    // ===== 画轮盘 =====

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        if (!opened) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui) {
            return;
        }
        GuiGraphics g = event.getGuiGraphics();
        int width = mc.getWindow().getGuiScaledWidth();
        int height = mc.getWindow().getGuiScaledHeight();
        int cx = width / 2;
        int cy = height / 2;

        // 很淡的一层压暗：不挡视野，也不影响移动
        g.fill(0, 0, width, height, 0x22000000);

        // 关键：GLFW 拿到的是"窗口像素"，扇形是按"GUI 缩放后"的坐标画的。
        // 以前直接把窗口像素丢进 pick()，光标永远被算在远处，扇区恒定选错 —— 表现就是"轮盘没用"。
        double[] cur = cursorGui(mc, width, height);
        hover = pick(cur[0], cur[1], cx, cy);

        drawRing(g, mc, cx, cy, hover);
        String invite = SquadClientState.inviteFrom();
        boolean hasInvite = invite != null && !invite.isEmpty();
        for (int i = 0; i < LABELS.length; i++) {
            double a = ANGLES[i];
            int px = cx + (int) Math.round(Math.cos(a) * (INNER + OUTER) / 2.0D);
            int py = cy + (int) Math.round(Math.sin(a) * (INNER + OUTER) / 2.0D);
            // 没有待处理的邀请时，"同意入队"整块变灰，免得玩家以为点了没反应
            boolean gray = i == 1 && !hasInvite;
            int color = i == hover ? 0xFFFFFFFF : (gray ? 0xFF69738A : 0xFFD6E0F0);
            g.drawCenteredString(mc.font, LABELS[i], px, py - 4, color);
            if (i == 1 && hasInvite) {
                String sub = invite + " · 剩 " + SquadClientState.inviteSeconds() + " 秒";
                g.drawCenteredString(mc.font, sub, px, py + 6, 0xFF7CE0A0);
            } else if (i == hover) {
                g.drawCenteredString(mc.font, hoverHint(i), px, py + 6, 0xFFFFE9A8);
            }
        }
        // 中心死区：一个小圆，光标停这里松手 = 普通标注
        fillDisc(g, cx, cy, (int) DEAD_ZONE, 0xFF0B0E16);
        g.drawCenteredString(mc.font, "标点", cx, cy - 4, hover == -1 ? 0xFFFFE9A8 : 0xFF8FA0B8);
        g.drawCenteredString(mc.font, "松手执行 · 中间 = 标个点", cx, cy + (int) OUTER + 8, 0xFFB9C6D8);
        if (!status.isEmpty()) {
            g.drawCenteredString(mc.font, status, cx, cy + (int) OUTER + 22, UiTheme.GOLD);
        }
    }

    private static String hoverHint(int i) {
        return switch (i) {
            case 0 -> "对准队友 · 松手";
            case 1 -> "松手同意";
            case 2 -> "对准目标 · 松手";
            default -> "松手退队";
        };
    }

    /** 三个 120° 的扇形环拼成一整圈（不是三个方块卡片） */
    private static void drawRing(GuiGraphics g, Minecraft mc, int cx, int cy, int hov) {
        com.mojang.blaze3d.vertex.Tesselator tes = com.mojang.blaze3d.vertex.Tesselator.getInstance();
        com.mojang.blaze3d.vertex.BufferBuilder bb = tes.getBuilder();
        com.mojang.blaze3d.systems.RenderSystem.setShader(
                net.minecraft.client.renderer.GameRenderer::getPositionColorShader);
        com.mojang.blaze3d.systems.RenderSystem.enableBlend();
        com.mojang.blaze3d.systems.RenderSystem.defaultBlendFunc();
        bb.begin(com.mojang.blaze3d.vertex.VertexFormat.Mode.TRIANGLES,
                com.mojang.blaze3d.vertex.DefaultVertexFormat.POSITION_COLOR);
        org.joml.Matrix4f mat = g.pose().last().pose();
        for (int i = 0; i < LABELS.length; i++) {
            double half = SECTOR_HALF;
            double a0 = ANGLES[i] - half;
            double a1 = ANGLES[i] + half;
            int body = i == hov ? 0xA81B3D63 : 0x5F101A2A;
            int rim = i == hov ? 0xFF7FD4FF : 0x88304A6E;
            for (int s = 0; s < SEGMENTS; s++) {
                double b0 = a0 + (a1 - a0) * s / SEGMENTS;
                double b1 = a0 + (a1 - a0) * (s + 1) / SEGMENTS;
                quad(bb, mat, cx, cy, b0, b1, INNER, OUTER, body);
                quad(bb, mat, cx, cy, b0, b1, OUTER - 2.0D, OUTER, rim);
            }
        }
        tes.end();
        com.mojang.blaze3d.systems.RenderSystem.disableBlend();
    }

    private static void quad(com.mojang.blaze3d.vertex.BufferBuilder bb, org.joml.Matrix4f mat,
                             int cx, int cy, double a0, double a1, double r0, double r1, int argb) {
        float x1 = (float) (cx + Math.cos(a0) * r0);
        float y1 = (float) (cy + Math.sin(a0) * r0);
        float x2 = (float) (cx + Math.cos(a1) * r0);
        float y2 = (float) (cy + Math.sin(a1) * r0);
        float x3 = (float) (cx + Math.cos(a1) * r1);
        float y3 = (float) (cy + Math.sin(a1) * r1);
        float x4 = (float) (cx + Math.cos(a0) * r1);
        float y4 = (float) (cy + Math.sin(a0) * r1);
        float r = ((argb >> 16) & 0xFF) / 255.0F;
        float gg = ((argb >> 8) & 0xFF) / 255.0F;
        float b = (argb & 0xFF) / 255.0F;
        float a = ((argb >> 24) & 0xFF) / 255.0F;
        bb.vertex(mat, x1, y1, 0.0F).color(r, gg, b, a).endVertex();
        bb.vertex(mat, x2, y2, 0.0F).color(r, gg, b, a).endVertex();
        bb.vertex(mat, x3, y3, 0.0F).color(r, gg, b, a).endVertex();
        bb.vertex(mat, x1, y1, 0.0F).color(r, gg, b, a).endVertex();
        bb.vertex(mat, x3, y3, 0.0F).color(r, gg, b, a).endVertex();
        bb.vertex(mat, x4, y4, 0.0F).color(r, gg, b, a).endVertex();
    }

    /** 用横线扫出来的实心圆（GUI 里没有现成的画圆接口） */
    private static void fillDisc(GuiGraphics g, int cx, int cy, int radius, int argb) {
        for (int dy = -radius; dy <= radius; dy++) {
            int half = (int) Math.sqrt((double) (radius * radius - dy * dy));
            g.fill(cx - half, cy + dy, cx + half, cy + dy + 1, argb);
        }
    }

    private static void drawCard(GuiGraphics g, Minecraft mc, int px, int py, String label,
                                 boolean hi, int index) {
        int left = px - CARD_W / 2;
        int top = py - CARD_H / 2;
        int bg = hi ? 0xCC1B2740 : 0x99121828;
        int edge = hi ? UiTheme.ACCENT : 0xFF2C3A55;
        g.fill(left, top, left + CARD_W, top + CARD_H, bg);
        g.fill(left, top, left + CARD_W, top + 1, edge);
        g.fill(left, top + CARD_H - 1, left + CARD_W, top + CARD_H, edge);
        g.fill(left, top, left + 1, top + CARD_H, edge);
        g.fill(left + CARD_W - 1, top, left + CARD_W, top + CARD_H, edge);
        String icon = switch (index) {
            case 0 -> "＋";
            case 1 -> "◎";
            default -> "→";
        };
        int textColor = hi ? 0xFFFFFFFF : 0xFFD6E0F0;
        g.drawString(mc.font, icon, left + 7, top + CARD_H / 2 - 4, hi ? UiTheme.ACCENT : textColor, false);
        g.drawString(mc.font, label, left + 22, top + CARD_H / 2 - 4, textColor, false);
    }

    private static int pick(double mx, double my, int cx, int cy) {
        double dx = mx - cx;
        double dy = my - cy;
        if (Math.sqrt(dx * dx + dy * dy) < DEAD_ZONE) {
            return -1;
        }
        double ang = Math.atan2(dy, dx);
        int best = -1;
        double bestDiff = Double.MAX_VALUE;
        for (int i = 0; i < ANGLES.length; i++) {
            double diff = Math.abs(normalize(ang - ANGLES[i]));
            if (diff < bestDiff) {
                bestDiff = diff;
                best = i;
            }
        }
        return best;
    }

    private static double normalize(double a) {
        while (a > Math.PI) {
            a -= Math.PI * 2;
        }
        while (a < -Math.PI) {
            a += Math.PI * 2;
        }
        return a;
    }

    // ===== 执行 =====

    private static void fire(Minecraft mc, int index) {
        switch (index) {
            case 0 -> inviteAimed(mc);
            case 1 -> acceptInvite(mc);
            case 2 -> markEnemy(mc);
            case 3 -> leaveSquad(mc);
            default -> quickMark(mc);   // 中间松手 = 标个点
        }
    }

    /** 收到别人的邀请时，从轮盘右侧直接同意（不用再开面板翻到队伍页） */
    private static void acceptInvite(Minecraft mc) {
        String from = SquadClientState.inviteFrom();
        if (from == null || from.isEmpty()) {
            say(mc, "同意入队：现在没有待处理的邀请");
            return;
        }
        JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.SquadActionPacket(
                JiuweiNetwork.SquadActionPacket.ACCEPT, ""));
        say(mc, "已同意 " + from + " 的入队邀请");
    }

    private static void inviteAimed(Minecraft mc) {
        Player target = aimedPlayer(mc, 32.0D);
        if (target == null) {
            say(mc, "邀请入队：准星 32 格内没有对着的玩家（先把准星对上去再松手）");
            return;
        }
        // 不在这里猜"他已经在队里"：客户端名单可能是旧的（刚退队/刚解散），
        // 一律交给服务端判定，服务端会用红字actionbar回一条真实原因
        JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.SquadActionPacket(
                JiuweiNetwork.SquadActionPacket.INVITE, target.getName().getString()));
        say(mc, "已向 " + target.getName().getString() + " 发出入队邀请（对方开面板 → 队伍页同意）");
    }

    private static void leaveSquad(Minecraft mc) {
        if (!SquadClientState.hasSquad()) {
            say(mc, "离开队伍：你现在不在队伍里");
            return;
        }
        JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.SquadActionPacket(
                JiuweiNetwork.SquadActionPacket.LEAVE, ""));
        SquadClientState.clear();
        say(mc, "已退出队伍");
    }

    private static void markEnemy(Minecraft mc) {
        LivingEntity target = aimedLiving(mc, 64.0D);
        if (target == null) {
            say(mc, "标注敌人：准星没对准敌对目标（对准后再松手）");
            return;
        }
        // 只允许标"真的看得见"的：躲在墙后 / 树后的一律标不上（服务端还会再复核一遍）
        if (mc.player == null || !mc.player.hasLineOfSight(target)) {
            say(mc, "标注失败：" + target.getName().getString() + " 被挡住了，先露头再标");
            return;
        }
        sendPing(SquadPingClientState.TYPE_ENEMY, target.position(), target);
        say(mc, "已标注敌人：" + target.getName().getString() + "（3 秒）");
    }

    /** 单击：准星打到的方块位置，没打到就取前方 16 格 */
    private static void quickMark(Minecraft mc) {
        if (mc.player == null || mc.level == null) {
            return;
        }
        Vec3 eye = mc.player.getEyePosition();
        Vec3 look = mc.player.getLookAngle().normalize();
        Vec3 to = eye.add(look.scale(64.0D));
        BlockHitResult hit = mc.level.clip(new ClipContext(eye, to,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
        Vec3 pos = hit.getType() == HitResult.Type.MISS ? eye.add(look.scale(16.0D)) : hit.getLocation();
        sendPing(SquadPingClientState.TYPE_POINT, pos, null);
        say(mc, "已标注地点：" + (int) Math.floor(pos.x) + " " + (int) Math.floor(pos.y)
                + " " + (int) Math.floor(pos.z));
    }

    private static void sendPing(int type, Vec3 pos, Entity target) {
        JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.PingPacket(
                type, pos.x, pos.y, pos.z, target == null ? 0 : target.getId()));
    }

    // ===== 瞄准工具 =====

    /** 准星真正指着的那个敌对活体（排除自己人、自己的九尾） */
    private static LivingEntity crosshairLiving(Minecraft mc, double range) {
        if (mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult ehr
                && ehr.getEntity() instanceof LivingEntity aimed
                && aimed.isAlive() && aimed != mc.player && !isSquadMember(aimed)
                && !(aimed instanceof com.ziyete.jiuwei.entity.JiuweiFoxEntity)
                && aimed.distanceTo(mc.player) <= range) {
            return aimed;
        }
        return null;
    }

    private static Player aimedPlayer(Minecraft mc, double range) {
        if (mc.player == null || mc.level == null) {
            return null;
        }
        if (mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult ehr
                && ehr.getEntity() instanceof Player aimed && aimed != mc.player
                && aimed.isAlive() && aimed.distanceTo(mc.player) <= range) {
            return aimed;
        }
        Vec3 eye = mc.player.getEyePosition();
        Vec3 look = mc.player.getLookAngle().normalize();
        Player best = null;
        double bestDot = 0.35D;
        List<Entity> list = mc.level.getEntities(mc.player, mc.player.getBoundingBox().inflate(range));
        for (Entity e : list) {
            if (!(e instanceof Player p) || p == mc.player || !p.isAlive()) {
                continue;
            }
            if (p.distanceTo(mc.player) > range) {
                continue;
            }
            Vec3 d = p.getEyePosition().subtract(eye).normalize();
            double dot = d.dot(look);
            if (dot > bestDot) {
                bestDot = dot;
                best = p;
            }
        }
        return best;
    }

    private static LivingEntity aimedLiving(Minecraft mc, double range) {
        if (mc.player == null || mc.level == null) {
            return null;
        }
        Vec3 eye = mc.player.getEyePosition();
        Vec3 look = mc.player.getLookAngle().normalize();
        // 先认准星真正指着的实体（以前只用夹角阈值，远处怪夹角差一点就判失败，表现为"标注敌人没用"）
        LivingEntity aimed = crosshairLiving(mc, range);
        if (aimed != null) {
            return aimed;
        }
        LivingEntity best = null;
        double bestDot = 0.6D;
        List<Entity> list = mc.level.getEntities(mc.player, mc.player.getBoundingBox().inflate(range));
        List<Entity> sorted = new ArrayList<>(list);
        for (Entity e : sorted) {
            if (!(e instanceof LivingEntity living) || !living.isAlive()) {
                continue;
            }
            if (living == mc.player || isSquadMember(living)) {
                continue;
            }
            if (living instanceof com.ziyete.jiuwei.entity.JiuweiFoxEntity) {
                continue;
            }
            Vec3 d = living.getEyePosition().subtract(eye).normalize();
            double dot = d.dot(look);
            if (dot > bestDot) {
                bestDot = dot;
                best = living;
            }
        }
        return best;
    }

    private static boolean isSquadMember(Entity e) {
        if (!(e instanceof Player p)) {
            return false;
        }
        String name = p.getName().getString();
        for (String n : SquadClientState.members()) {
            if (n.equalsIgnoreCase(name)) {
                return true;
            }
        }
        return false;
    }
}
