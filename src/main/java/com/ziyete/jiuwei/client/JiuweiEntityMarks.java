package com.ziyete.jiuwei.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.List;

/**
 * 单位框选标记：纯 2D 屏幕投影 + GUI 画框。
 *
 * <p>0.4.66 那版虽然已经改成 2D，但约束条件错了：扫描圆心用的是相机实体，
 * 所以普通视角下一堆远处小怪被框成满屏小红点，炮艇视角下（相机在天上）玩家和己方单位全在范围外；
 * 另外它炮艇会开一个自定义 Screen，原代码看到 mc.screen != null 就直接早退了。
 *
 * <p>这一版：
 * <ul>
 *   <li>圆心固定用玩家自己，不再跟着相机跑；炮艇/遥控/平板瞄准时范围放大，并且允许在它的界面上画；</li>
 *   <li>只框有意义的：敌对生物 48 格内（炮艇 96 格），己方 96 格内（炮艇 140 格）；</li>
 *   <li>本人黄框（第一人称不画，炮艇里画）、己方蓝框、敌对红框；每帧最多 24 个，避免糊屏；</li>
 *   <li>四角括号样式 + 最小尺寸，远距离也不会变成看不清的小红点。</li>
 * </ul>
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class JiuweiEntityMarks {

    private static final int YELLOW = 0xFFFFD24A;
    private static final int BLUE = 0xFF4A9DFF;
    private static final int RED = 0xFFEE3E3E;

    private static final double ALLY_RANGE = 96.0D;
    private static final double ALLY_RANGE_TACTICAL = 140.0D;
    private static final double HOSTILE_RANGE = 48.0D;
    private static final double HOSTILE_RANGE_TACTICAL = 96.0D;

    private static final int RESCAN_TICKS = 6;
    private static final int MAX_BOXES = 24;

    private static int tickCounter;
    private static List<Entity> cached = List.of();

    /**
     * 上一帧世界渲染用的投影矩阵。
     *
     * <p>炮艇/遥控视角会临时缩放 FOV（它自己调 GameRenderer 的投影），
     * 如果直接拿选项里的 fov 去算，屏幕坐标就会整体跑偏，框落不到单位身上。
     * 所以在世界渲染阶段把真实投影矩阵抄下来，GUI 阶段直接用它投影。
     */
    private static Matrix4f projCache;

    /**
     * 当帧世界渲染用的视锥。
     *
     * <p>这才是"框飘在空地上、后面什么也没有"的正解：实体距离缩放（0.6）和视距（≤8 区块）
     * 会把远处的实体直接剔除不画，但我们自己还在给它们画框，看起来就是幻影框。
     * 拿渲染器自己的判定（视锥 + 剔除距离 + shouldRender）来筛，画框的对象和真正画出来的实体就完全一致。
     */
    private static net.minecraft.client.renderer.culling.Frustum frustumCache;

    /** 标注层总开关，用来分辨"屏幕上这些框到底是我们画的，还是模组自己残留的" */
    private static boolean enabled = true;

    public static boolean toggle() {
        enabled = !enabled;
        return enabled;
    }

    public static boolean isEnabled() {
        return enabled;
    }

    private JiuweiEntityMarks() {}

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            return;
        }
        try {
            projCache = new Matrix4f(event.getProjectionMatrix());
            frustumCache = event.getFrustum();
        } catch (Throwable ignored) {
        }
    }

    /** 这一帧渲染器到底会不会把这个实体画出来 */
    private static boolean renderedThisFrame(Minecraft mc, Entity e) {
        if (frustumCache == null) {
            return true;
        }
        try {
            return mc.getEntityRenderDispatcher().shouldRender(e, frustumCache, e.getX(), e.getY(), e.getZ());
        } catch (Throwable t) {
            return true;
        }
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (!enabled || mc.player == null || mc.level == null || mc.options.hideGui) {
            return;
        }
        boolean tactical;
        try {
            tactical = com.ziyete.jiuwei.compat.KillstreakCompat.busyWithInput();
        } catch (Throwable t) {
            tactical = false;
        }
        // 只在连杀的战术视角（炮艇 / 遥控 / 平板瞄准）里画标注；
        // 退出炮艇、回到普通第一/第三人称视角后，这一层整块不画。
        if (!tactical) {
            return;
        }
        if (mc.screen != null && !tactical) {
            return;
        }

        if (tickCounter++ % RESCAN_TICKS == 0 || cached.isEmpty()) {
            cached = scan(mc, tactical);
        }
        if (cached.isEmpty()) {
            return;
        }

        Camera cam = mc.gameRenderer.getMainCamera();
        if (cam == null || !cam.isInitialized()) {
            return;
        }

        Player me = mc.player;
        boolean camOnPlayer = mc.getCameraEntity() == me;
        boolean firstPerson = mc.options.getCameraType() == CameraType.FIRST_PERSON;

        GuiGraphics g = event.getGuiGraphics();
        RenderSystem.enableBlend();

        int drawn = 0;
        for (Entity e : cached) {
            if (drawn >= MAX_BOXES) {
                break;
            }
            int color = colorFor(e, me, tactical, firstPerson && camOnPlayer);
            if (color == 0) {
                continue;
            }
            // 渲染器这一帧没画的实体（超出剔除距离 / 视锥外 / shouldRender 为假）就不给框
            if (e != me && !renderedThisFrame(mc, e)) {
                continue;
            }
            if (drawBox(g, mc, cam, e, color, tactical)) {
                drawn++;
            }
        }
    }

    private static List<Entity> scan(Minecraft mc, boolean tactical) {
        List<Entity> out = new ArrayList<>();
        try {
            Player me = mc.player;
            Camera cam = mc.gameRenderer.getMainCamera();
            Vec3 eye = cam != null && cam.isInitialized() ? cam.getPosition() : me.getEyePosition();
            // 玩家自己必须手动放进来：Level.getEntities(except, aabb) 会把 me 排除掉，
            // 这就是上一版"玩家实体能看见却没有黄框"的直接原因
            out.add(me);
            double range = tactical ? ALLY_RANGE_TACTICAL : ALLY_RANGE;
            AABB area = me.getBoundingBox().inflate(range);
            List<Entity> found = mc.level.getEntities(me, area);
            for (Entity e : found) {
                if (e == null || !e.isAlive() || e.isRemoved()) {
                    continue;
                }
                // 隐身（含隐身药水，不只是 isInvisible 标志位）的实体看不见，不给框
                if (e != me && e.isInvisibleTo(me)) {
                    continue;
                }
                boolean candidate;
                if (e == me || isAlly(e, me)) {
                    // 己方只认"会走路会喘气"的生物：我们自己那些标记类实体（据点信标、任务点、
                    // 纯数据实体）本身没有模型，框出来就是空气里几个蓝括号
                    candidate = e == me || e instanceof net.minecraft.world.entity.LivingEntity;
                } else if (e instanceof Monster) {
                    double d = e.distanceToSqr(me);
                    double limit = tactical ? HOSTILE_RANGE_TACTICAL : HOSTILE_RANGE;
                    candidate = d <= limit * limit;
                } else {
                    candidate = false;
                }
                // 凡不是自己，都要确认"屏幕上真的看得见"：
                // 被地形挡住的（地下洞穴、山背面、坡下）一律不给框。
                // 战术视角（炮艇/遥控/平板）是从高处往下看，遮挡采样既贵又几乎用不上，
                // 那一段整段跳过——这是这套标注里最费 CPU 的一步。
                if (candidate && e != me && !tactical) {
                    candidate = hasClearLine(mc, eye, e);
                }
                if (candidate) {
                    out.add(e);
                }
                // 候选太多时提前收手：反正一帧最多只画 MAX_BOXES 个
                if (out.size() >= 48) {
                    break;
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    /** 相机到实体之间有没有被实心方块挡住（只对敌对生物用） */
    private static boolean hasClearLine(Minecraft mc, Vec3 from, Entity e) {
        try {
            if (mc.level == null) {
                return true;
            }
            // 打到"眼睛"而不是包围盒中心：怪躲在下坡/草垛后面时，中心可能被挡而头是露出来的
            Vec3 to = e.getEyePosition();
            double dist = from.distanceTo(to);
            if (dist < 6.0D) {
                return true;
            }
            Vec3 dir = to.subtract(from).scale(1.0D / dist);
            // 1 格步长：一格厚的墙以前会被 2 格步长跨过去，漏判成"没挡"
            double step = 1.0D;
            net.minecraft.core.BlockPos.MutableBlockPos pos = new net.minecraft.core.BlockPos.MutableBlockPos();
            for (double d = step; d < dist - 1.2D; d += step) {
                Vec3 p = from.add(dir.scale(d));
                pos.set(p.x, p.y, p.z);
                net.minecraft.world.level.block.state.BlockState st = mc.level.getBlockState(pos);
                if (st.canOcclude() && st.isSolidRender(mc.level, pos)) {
                    return false;
                }
            }
            return true;
        } catch (Throwable t) {
            return true;
        }
    }

    /** 把当前这一帧"正在被我们框住"的单位列出来，供 /jiuwei marks debug 使用 */
    public static List<String> describeAll() {
        List<String> out = new ArrayList<>();
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            out.add("没有玩家/世界");
            return out;
        }
        Player me = mc.player;
        Camera cam = mc.gameRenderer.getMainCamera();
        boolean camOnPlayer = mc.getCameraEntity() == me;
        boolean firstPerson = mc.options.getCameraType() == CameraType.FIRST_PERSON;
        for (Entity e : cached) {
            int color = colorFor(e, me, false, firstPerson && camOnPlayer);
            if (color == 0) {
                continue;
            }
            String tag = color == YELLOW ? "黄" : (color == BLUE ? "蓝" : "红");
            out.add(tag + " · " + e.getType().toString().replace("entity.", "")
                    + " · " + String.format("%.1f", Math.sqrt(e.distanceToSqr(me))) + "格"
                    + " @ " + String.format("%.1f, %.1f, %.1f", e.getX(), e.getY(), e.getZ())
                    + (renderedThisFrame(mc, e) ? "" : " · 渲染器未画"));
            if (out.size() >= 12) {
                break;
            }
        }
        if (out.isEmpty()) {
            out.add("当前没有任何被框住的目标");
        }
        return out;
    }

    private static int colorFor(Entity e, Player me, boolean tactical, boolean hideSelf) {
        if (e == me) {
            // 自己本身就看不见（第一人称 / 与九尾合体后 setInvisible(true)）时不给框，
            // 否则屏幕上就会出现一个"空的黄框"套在空气里
            if (hideSelf || me.isInvisible()) {
                return 0;
            }
            return YELLOW;
        }
        if (isAlly(e, me)) {
            return BLUE;
        }
        if (tactical) {
            // 炮艇/遥控它自己会标红框，我们只补己方，避免两套红框叠一起
            return 0;
        }
        return RED;
    }

    private static boolean isAlly(Entity e, Player me) {
        if (e instanceof OwnableEntity ownable) {
            java.util.UUID owner = ownable.getOwnerUUID();
            if (owner != null && owner.equals(me.getUUID())) {
                return true;
            }
        }
        if (e instanceof Player p && p.getUUID().equals(me.getUUID())) {
            return true;
        }
        ResourceLocation id = ForgeRegistries.ENTITY_TYPES.getKey(e.getType());
        return id != null && JiuweiMod.MODID.equals(id.getNamespace()) && !(e instanceof Monster);
    }

    /** 投影 + 画框，返回是否真的画出来了 */
    private static boolean drawBox(GuiGraphics g, Minecraft mc, Camera cam, Entity e, int color, boolean tactical) {
        Vec3 eye = cam.getPosition();

        int winW = mc.getWindow().getWidth();
        int winH = mc.getWindow().getHeight();
        double aspect = (double) winW / (double) winH;

        Matrix4f proj = projCache;
        // 炮艇那种缩放 FOV 的情况必须用真实投影矩阵；拿不到才退回选项里的 fov
        double tanV = proj != null
                ? 1.0D / Math.max(0.0001D, Math.abs((double) proj.m11()))
                : Math.tan(Math.toRadians(mc.options.fov().get() * 0.5D));

        AABB bb = e.getBoundingBox();
        double cx = (bb.minX + bb.maxX) * 0.5D - eye.x;
        double cy = (bb.minY + bb.maxY) * 0.5D - eye.y;
        double cz = (bb.minZ + bb.maxZ) * 0.5D - eye.z;

        // 相机空间：沿用 world tags 那套已验证的旋转约定（前方向对应 -Z，深度取 -z）
        Matrix4f view = new Matrix4f()
                .rotationX((float) Math.toRadians(cam.getXRot()))
                .mul(new Matrix4f().rotationY((float) Math.toRadians(cam.getYRot() + 180.0F)));
        Vector3f cs = new Vector3f((float) cx, (float) cy, (float) cz);
        view.transformPosition(cs);
        double depth = -cs.z;
        if (depth < 1.5D) {
            return false;
        }

        double ndcX;
        double ndcY;
        if (proj != null) {
            Vector4f clip = new Vector4f(cs.x, cs.y, cs.z, 1.0F);
            proj.transform(clip);
            if (Math.abs((double) clip.w) < 1.0E-4D) {
                return false;
            }
            ndcX = clip.x / clip.w;
            ndcY = clip.y / clip.w;
        } else {
            ndcX = (cs.x / depth) / (tanV * aspect);
            ndcY = (cs.y / depth) / tanV;
        }
        if (Math.abs(ndcX) > 1.15D || Math.abs(ndcY) > 1.15D) {
            return false;
        }

        double sxPx = (ndcX * 0.5D + 0.5D) * winW;
        double syPx = (0.5D - ndcY * 0.5D) * winH;

        double halfH = (bb.maxY - bb.minY) * 0.5D;
        double halfW = Math.max(bb.maxX - bb.minX, bb.maxZ - bb.minZ) * 0.5D;
        double hPx = halfH / depth / tanV * 0.5D * winH;
        double wPx = halfW / depth / (tanV * aspect) * 0.5D * winW;

        double scale = Math.max(1.0D, mc.getWindow().getGuiScale());
        double sx = sxPx / scale;
        double sy = syPx / scale;
        double hw = Math.max(tactical ? 7.0D : 5.0D, wPx / scale);
        double hh = Math.max(tactical ? 8.0D : 6.0D, hPx / scale);
        // 贴到镜头上的巨大空框没有意义（骑乘/合体时常见），超过 1/6 屏就丢掉
        if (hw > winW / scale / 6.0D || hh > winH / scale / 4.0D) {
            return false;
        }
        if (hw > 200 || hh > 240) {
            return false;
        }

        int x1 = (int) Math.round(sx - hw);
        int x2 = (int) Math.round(sx + hw);
        int y1 = (int) Math.round(sy - hh);
        int y2 = (int) Math.round(sy + hh);
        int corner = (int) Math.max(3.0D, Math.min(hw, hh) * 0.35D);
        int t = 1;

        // 四角括号（偏原版那种风格），只画角
        g.fill(x1, y1, x1 + corner, y1 + t, color);
        g.fill(x1, y1, x1 + t, y1 + corner, color);

        g.fill(x2 - corner, y1, x2, y1 + t, color);
        g.fill(x2 - t, y1, x2, y1 + corner, color);

        g.fill(x1, y2 - t, x1 + corner, y2, color);
        g.fill(x1, y2 - corner, x1 + t, y2, color);

        g.fill(x2 - corner, y2 - t, x2, y2, color);
        g.fill(x2 - t, y2 - corner, x2, y2, color);

        // 正中心一个小十字：这是我们自己画的框的"指纹"，
        // 屏幕上若出现没有十字的同款括号，那是它模组自己残留的，不是我们画的
        int cd = 3;
        g.fill((int) Math.round(sx) - cd, (int) Math.round(sy), (int) Math.round(sx) + cd + 1, (int) Math.round(sy) + 1, color);
        g.fill((int) Math.round(sx), (int) Math.round(sy) - cd, (int) Math.round(sx) + 1, (int) Math.round(sy) + cd + 1, color);
        return true;
    }
}
