package com.ziyete.jiuwei.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import com.ziyete.jiuwei.entity.FrostwolfEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 链接形态：把玩家本体换成九尾人形（复用九尾体模型 / 贴图 / 动画）。
 *
 * 自己：看本地 JiuweiClientState（点一下立刻生效）；
 * 别人：看服务端广播过来的 JiuweiFormState（他变没变身、哪套肤色）。
 * 每个玩家各用一只影子实体，多人同屏不会互相抢状态。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class JiuweiPlayerFormRenderer {

    /** 人形形态的整体缩放：模型高约 70.3 单位，压到 1.8 格 */
    private static final float PLAYER_FORM_SCALE =
            Float.parseFloat(System.getProperty("jiuwei.formscale", "0.40"));

    /**
     * 霜风狼合体形态的缩放：狼模型在 U=1/16 下就是 1.92 格高 / 3.35 格长（渲染器日志实测），
     * 按实体原尺寸画（1.0）才和宠物态看到的那只一样大；九尾那套 0.40 是按九尾模型 70 单位压到 1.8 格算的，不能套给狼。
     */
    private static final float WOLF_FORM_SCALE =
            Float.parseFloat(System.getProperty("jiuwei.wolfformscale", "1.0"));

    private static final Map<UUID, JiuweiFoxEntity> SHADOWS = new HashMap<>();
    /** 霜风狼合体态的影子实体（0.6.23：按 J 链接时如果上场的是霜风狼，画这一套） */
    private static final Map<UUID, FrostwolfEntity> WOLF_SHADOWS = new HashMap<>();
    private static final Map<UUID, Float> LAST_ATTACK_ANIM = new HashMap<>();
    private static int DBG;
    private static int BONE_DBG;

    private JiuweiPlayerFormRenderer() {}

    /**
     * 优先级 HIGHEST = 最先执行 + receiveCanceled = true（0.6.77 修正）。
     *
     * <p>以前写的是 LOWEST，注释又写成"LOWEST = 最先执行"——这句是反的：Forge 的派发顺序是
     * HIGHEST → HIGH → NORMAL → LOW → LOWEST，LOWEST 是最后一个。YSM 2.6.5 的
     * {@code O0oOOo00o0oooOo0OoO0OOo0} 挂的就是这个事件（{@code @SubscribeEvent} 不带 priority
     * = NORMAL），它先 {@code setCanceled(true)} 再自己画皮；事件一旦取消，Forge 就不再派发给
     * 声明 receiveCanceled=false 的监听器 —— 我们的监听器排在最后又收不到，于是合体模型一次都没画，
     * 屏幕上只剩 YSM 的人形皮，看起来就是"合体没有让位"。
     *
     * <p>现在抢先：我们先取消并画自己的形态模型，YSM 的 NORMAL 监听因事件已取消又没声明
     * receiveCanceled，就不会再被派发 → 它的皮不出现在同一个人身上。这才是真正的让位，
     * 不依赖 {@code /ysm model disable} 那条 OP 级命令。
     *
     * <p>未合体时这里直接 return 不取消，YSM / SSC 照常各画自己的。
     */
    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.HIGHEST,
            receiveCanceled = true)
    public static void onRenderPlayerPre(RenderPlayerEvent.Pre event) {
        Player player = event.getEntity();
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return;
        }
        boolean self = player == mc.player;
        if (Boolean.getBoolean("jiuwei.dbgform") && self && (DBG++ % 40 == 0)) {
            com.mojang.logging.LogUtils.getLogger().info(
                    "[形态渲染] 进入 Pre self={} linked={} kind={} 先被别处取消={} 隐身={} 相机={}",
                    true, JiuweiClientState.isLinked(), JiuweiClientState.linkedKind(),
                    event.isCanceled(), player.isInvisible(), mc.options.getCameraType());
        }
        boolean linked = self ? JiuweiClientState.isLinked()
                : JiuweiFormState.isLinked(player.getUUID());
        if (!linked) {
            return;
        }
        // kind 1 = 霜风狼合体（0.6.23）：上场的是狼就画狼，不再把冰九尾套上去
        int kind = self ? JiuweiClientState.linkedKind() : JiuweiFormState.kind(player.getUUID());
        // 变身时玩家本体被服务端设成隐身（把原版/YSM 那张皮藏起来），这里仍然要画形态模型
        if (player.isSpectator()) {
            return;
        }
        if (self && mc.options.getCameraType().isFirstPerson()) {
            event.setCanceled(true);
            return;
        }
        if (mc.player.distanceToSqr(player) > 48.0D * 48.0D) {
            return;
        }
        if (kind == 1) {
            renderWolfForm(event, player, mc);
            return;
        }

        JiuweiFoxEntity fox = SHADOWS.get(player.getUUID());
        if (fox == null || fox.level() != mc.level) {
            fox = JiuweiMod.JIUWEI_FOX.get().create(mc.level);
            if (fox == null) {
                return;
            }
            fox.setInvulnerable(true);
            fox.setNoAi(true);
            SHADOWS.put(player.getUUID(), fox);
        }

        fox.setPos(player.getX(), player.getY(), player.getZ());
        fox.setYRot(player.getYRot());
        fox.yRotO = player.yRotO;
        fox.setXRot(player.getXRot());
        fox.xRotO = player.xRotO;
        fox.yHeadRot = player.yHeadRot;
        fox.yHeadRotO = player.yHeadRotO;
        fox.yBodyRot = player.yBodyRot;
        fox.yBodyRotO = player.yBodyRotO;
        fox.tickCount = player.tickCount;

        // 把玩家动作翻译成九尾模型自带的动画（walk / run / sneak / jump / fly / swim / swing）
        double dx = player.getX() - player.xo;
        double dz = player.getZ() - player.zo;
        boolean moving = Math.sqrt(dx * dx + dz * dz) > 0.008D || player.walkAnimation.speed() > 0.04F;
        boolean sprinting = player.isSprinting();
        boolean sneaking = player.isShiftKeyDown() || player.isCrouching();
        boolean flying = player.getAbilities().flying
                || (!player.onGround() && player.getDeltaMovement().y < -0.08D);
        boolean swimming = player.isSwimming() || player.isUnderWater();
        boolean jumping = !player.onGround() && !flying && player.getDeltaMovement().y > 0.05D;
        fox.setFormPose(moving, sprinting, sneaking, flying, swimming, jumping);
        // 挥动手臂：attackAnim 归零说明这一下挥拳刚开始，比抓某个时间窗靠谱
        Float prevSwing = LAST_ATTACK_ANIM.get(player.getUUID());
        if (prevSwing != null && player.attackAnim + 0.4F < prevSwing) {
            fox.formSwing();
        }
        LAST_ATTACK_ANIM.put(player.getUUID(), player.attackAnim);

        fox.setVariant(self ? JiuweiClientState.getVariant()
                : JiuweiFormState.variant(player.getUUID()));

        if (Boolean.getBoolean("jiuwei.animtest") && (DBG++ % 60 == 0)) {
            java.util.List<JiuweiFoxEntity> near = mc.level.getEntitiesOfClass(JiuweiFoxEntity.class,
                    player.getBoundingBox().inflate(12.0D));
            StringBuilder sb = new StringBuilder();
            for (JiuweiFoxEntity f : near) {
                sb.append(String.format(" [实体 d=%.1f 隐身=%s noai=%s]", Math.sqrt(f.distanceToSqr(player)),
                        f.isInvisible(), f.isNoAi()));
            }
            com.mojang.logging.LogUtils.getLogger().info(
                    "[形态渲染] 相机={} 影子缩放={} 姿态 走{} 潜{} 飞{} 游{} 跳{} 周围九尾实体={}{}",
                    mc.options.getCameraType(), PLAYER_FORM_SCALE,
                    moving, sneaking, flying, swimming, jumping, near.size(), sb);
        }

        EntityRenderer<?> renderer = mc.getEntityRenderDispatcher().getRenderer(fox);
        if (!(renderer instanceof JiuweiFoxRenderer foxRenderer)) {
            return;
        }

        event.setCanceled(true);

        float oldW = foxRenderer.getRenderScaleWidth();
        float oldH = foxRenderer.getRenderScaleHeight();
        foxRenderer.setRenderScale(PLAYER_FORM_SCALE, PLAYER_FORM_SCALE);

        PoseStack poseStack = event.getPoseStack();
        poseStack.pushPose();
        try {
            @SuppressWarnings("unchecked")
            EntityRenderer<JiuweiFoxEntity> casted = (EntityRenderer<JiuweiFoxEntity>) foxRenderer;
            casted.render(fox, 0.0F, event.getPartialTick(), poseStack,
                    event.getMultiBufferSource(), event.getPackedLight());
            if (Boolean.getBoolean("jiuwei.animtest") && (BONE_DBG++ % 20 == 0)) {
                software.bernie.geckolib.core.animatable.model.CoreGeoBone leg =
                        foxRenderer.getGeoModel().getAnimationProcessor().getBone("LeftLeg2");
                software.bernie.geckolib.core.animation.AnimatableManager<?> mgr =
                        fox.getAnimatableInstanceCache().getManagerForId(fox.getId());
                com.mojang.logging.LogUtils.getLogger().info(
                        "[骨骼自检] 时间={} 动画={} 左腿X={} 左腿Y={} 左腿Z={}",
                        String.format("%.2f", mgr.getLastUpdateTime()), fox.lastFormAnimName(),
                        leg == null ? "无" : String.format("%.1f", leg.getRotX()),
                        leg == null ? "无" : String.format("%.1f", leg.getRotY()),
                        leg == null ? "无" : String.format("%.1f", leg.getRotZ()));
            }
        } finally {
            poseStack.popPose();
            foxRenderer.setRenderScale(oldW, oldH);
        }
    }

    /**
     * 霜风狼合体态：把玩家的坐标 / 朝向 / 动作搬到一只影子狼上画出来。
     * 渲染器（FrostwolfRenderer）按水平速度挑 idle / walk / run，蹲下走 ANIM_CROUCH。
     */
    private static void renderWolfForm(RenderPlayerEvent.Pre event, Player player, Minecraft mc) {
        // 自检开关（-Djiuwei.nowolfform=true）：只把人形藏起来、不画狼，用来分辨"剩下来的那个是谁画的"
        if (Boolean.getBoolean("jiuwei.nowolfform")) {
            event.setCanceled(true);
            return;
        }
        FrostwolfEntity wolf = WOLF_SHADOWS.get(player.getUUID());
        if (wolf == null || wolf.level() != mc.level) {
            wolf = JiuweiMod.FROSTWOLF.get().create(mc.level);
            if (wolf == null) {
                return;
            }
            wolf.setNoAi(true);
            wolf.setInvulnerable(true);
            // 合体态影子狼按"停放"处理：嘴里一直衔着冰刃，动作跟主人走（否则永远播待机）
            wolf.setParked(true);
            WOLF_SHADOWS.put(player.getUUID(), wolf);
        }

        wolf.setPos(player.getX(), player.getY(), player.getZ());
        wolf.setYRot(player.getYRot());
        wolf.yRotO = player.yRotO;
        wolf.setXRot(player.getXRot());
        wolf.xRotO = player.xRotO;
        wolf.yHeadRot = player.yHeadRot;
        wolf.yHeadRotO = player.yHeadRotO;
        wolf.yBodyRot = player.yBodyRot;
        wolf.yBodyRotO = player.yBodyRotO;
        wolf.tickCount = player.tickCount;

        // 动作：把玩家的移动搬成"影子狼的速度"，渲染器按 0.16 / 0.02 两档挑 run / walk / idle
        double dx = player.getX() - player.xo;
        double dz = player.getZ() - player.zo;
        boolean moving = Math.sqrt(dx * dx + dz * dz) > 0.004D || player.walkAnimation.speed() > 0.04F;
        double dv = moving ? (player.isSprinting() ? 0.24D : 0.07D) : 0.0D;
        wolf.setDeltaMovement(dv, 0.0D, 0.0D);
        if (player.isShiftKeyDown() || player.isCrouching()) {
            wolf.setAnimState(FrostwolfEntity.ANIM_CROUCH, 6);
        }

        EntityRenderer<?> renderer = mc.getEntityRenderDispatcher().getRenderer(wolf);
        // 0.6.30：霜风狼改走 GeckoLib 渲染器，这里不再写死某个实现类，只要渲染器回来的泛型是狼就借它画
        if (renderer == null) {
            return;
        }
        @SuppressWarnings("unchecked")
        EntityRenderer<FrostwolfEntity> wolfRenderer = (EntityRenderer<FrostwolfEntity>) (EntityRenderer<?>) renderer;

        event.setCanceled(true);
        PoseStack poseStack = event.getPoseStack();
        poseStack.pushPose();
        try {
            poseStack.scale(WOLF_FORM_SCALE, WOLF_FORM_SCALE, WOLF_FORM_SCALE);
            @SuppressWarnings("unchecked")
            EntityRenderer<FrostwolfEntity> casted = (EntityRenderer<FrostwolfEntity>) wolfRenderer;
            // 渲染器自己会按传入的 yaw 转 -yaw（模型正面是 +Z）：这里必须把玩家朝向传进去，
            // 传 0 会让狼永远朝世界 +Z，看着就像"横躺/歪着"。
            casted.render(wolf, player.getYRot(), event.getPartialTick(), poseStack,
                    event.getMultiBufferSource(), event.getPackedLight());
        } finally {
            poseStack.popPose();
        }
    }

    /** 退出世界时清影子，避免拿着旧 level 的实体 */
    public static void clearShadows() {
        SHADOWS.clear();
        WOLF_SHADOWS.clear();
        LAST_ATTACK_ANIM.clear();
        JiuweiFormState.clear();
    }

    @SubscribeEvent
    public static void onLogout(net.minecraftforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) {
        clearShadows();
    }
}
