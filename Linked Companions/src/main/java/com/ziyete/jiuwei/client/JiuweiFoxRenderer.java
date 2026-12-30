package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

/**
 * 九尾狐实体渲染器。模型大小按 YSM 里的 0.7 缩放折算到实体尺寸上。
 */
public class JiuweiFoxRenderer extends GeoEntityRenderer<JiuweiFoxEntity> {

    public JiuweiFoxRenderer(EntityRendererProvider.Context context) {
        super(context, new JiuweiFoxModel());
        this.shadowRadius = 0.6F;
        this.scaleWidth = 0.45F;
        this.scaleHeight = 0.45F;
    }

    /** 供玩家变身形态临时改写缩放（GeoEntityRenderer 里的字段是 protected） */
    public void setRenderScale(float width, float height) {
        this.scaleWidth = width;
        this.scaleHeight = height;
    }

    /** 终极技能"究极巨化"：放大 2.6 倍，结束后自动回原尺寸 */
    @Override
    public void render(JiuweiFoxEntity entity, float entityYaw, float partialTick,
                       com.mojang.blaze3d.vertex.PoseStack poseStack,
                       net.minecraft.client.renderer.MultiBufferSource bufferSource,
                       int packedLight) {
        float oldW = this.scaleWidth;
        float oldH = this.scaleHeight;
        if (entity.isGiant()) {
            this.scaleWidth = oldW * 3.2F;
            this.scaleHeight = oldH * 3.2F;
            this.shadowRadius = 2.0F;
        }
        try {
            super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);
        } finally {
            this.scaleWidth = oldW;
            this.scaleHeight = oldH;
            this.shadowRadius = 0.6F;
        }
    }

    public float getRenderScaleWidth() {
        return this.scaleWidth;
    }

    public float getRenderScaleHeight() {
        return this.scaleHeight;
    }

    /**
     * 传送 / 收绳 / 换维度之后"模型突然看不见"的客户端兜底。
     *
     * 原版判定是「实体自己缓存的包围箱 + 视锥 + 距离」。实体被搬运的那一瞬间，
     * 缓存包围箱可能还停在旧位置，视锥就会把它判成不可见；再加上实体剔除类模组，
     * 结果就是实体还在（能交互、有提示）但模型没了。
     * 这里只按"活着 + 没删除 + 对当事人不隐身"，并用当前位置现算一个包围箱做视锥判定。
     */
    @Override
    public boolean shouldRender(JiuweiFoxEntity entity,
                                net.minecraft.client.renderer.culling.Frustum frustum,
                                double x, double y, double z) {
        if (entity.isRemoved() || !entity.isAlive()) {
            return false;
        }
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        if (mc.player == null) {
            return false;
        }
        // 0.4.154：合体态的本体一律不画。
        // 原来只看 isInvisibleTo(mc.player)，而队伍开了 seeFriendlyInvisibles（SquadTeams 为了看队友
        // 把 team 设成 canSeeFriendlyInvisibles=true），同队成员看隐身实体就会返回 false ——
        // 于是合体玩家的兽形本体被队友照常画出来，同时 JiuweiPlayerFormRenderer 又画了合体形象，
        // 屏幕上就是"两个九尾狐"（用户报的多人链接问题）。
        if (entity.isInvisible() || ownerIsLinked(entity) || entity.isInvisibleTo(mc.player)) {
            return false;
        }
        double r = 1.5D;
        net.minecraft.world.phys.AABB box = new net.minecraft.world.phys.AABB(
                entity.getX() - r, entity.getY() - 0.5D, entity.getZ() - r,
                entity.getX() + r, entity.getY() + 2.5D, entity.getZ() + r);
        return frustum == null || frustum.isVisible(box);
    }

    /**
     * 这只九尾的主人现在是不是合体态。
     *
     * 合体形象由 {@link JiuweiPlayerFormRenderer} 单独画（一只 0.4 缩放的九尾贴玩家身上），
     * 本体若再画一次就会变成"两个九尾狐"。自己看自己用 JiuweiClientState（点一下立刻生效），
     * 别人看别人用 JiuweiFormState（服务端广播过来的变身状态）。
     */
    public static boolean ownerIsLinked(JiuweiFoxEntity entity) {
        java.util.UUID owner = entity.getOwnerUUID();
        if (owner == null) {
            return false;
        }
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        if (mc.player != null && owner.equals(mc.player.getUUID())) {
            return JiuweiClientState.isLinked();
        }
        return JiuweiFormState.isLinked(owner);
    }
}
