package com.ziyete.jiuwei.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.ziyete.jiuwei.entity.FrostwolfEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * 自研渲染：把 bbmodel 的三角面直接画出来，骨骼变换自己算。
 * 单位换算：模型 1 单位 = 1/16 格；模型 y 向上、脚在 y=0，与实体原点对齐。
 *
 * 0.6.21：采样与混合方式改成与 Blockbench 视口一致 ——
 * 贴图走自建 mip 链（见 {@link MipTexture}）、三线性缩小、半透明混合且不做 alpha 截断。
 * 这样远景的细毛片会融成柔和的一团，而不是"抓到透明被裁掉 / 抓到奶油色边变白点"的碎屑。
 * 模型几何、UV、骨骼一点没动，所以近景的毛量和配色与 Blockbench 里看到的一致。
 */
public class FrostwolfRenderer extends EntityRenderer<FrostwolfEntity> {
    /**
     * 0.6.21：整体缩放 1.0（模型 1 单位 = 1/16 格）。
     * 同距离同帧实机标定：0.75→狼/狐高度比 0.76、0.80→0.80、0.92→0.92，
     * 把比例外推到 1.0 即与九尾狐立起来等高（狼身更长是模型本身的体型比例，不是缩放问题）。
     */
    /** 正常狼的基准倍率（日志参考值）。实际绘制按实体的 {@code getRenderScale()} 算。 */
    private static final float SCALE = 1.0F;

    /** 原贴图位置 -> 半透明 RenderType（贴到自建 mipmap 副本上） */
    private static boolean LOGGED_GEO;
    private static boolean LOGGED_LIGHT;
    private static boolean LOGGED_BONE;

    private static final Map<ResourceLocation, RenderType> TYPES = new HashMap<>();
    private static final AbstractTexture[] OURS = new AbstractTexture[FrostwolfModelData.TEXTURES.length];
    private static boolean inited;
    private static boolean usable;

    public FrostwolfRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
    }

    /** 资源包重载后 TextureManager 会清空贴图，这里把缓存作废，下一帧重建 */
    public static void invalidate() {
        inited = false;
        usable = false;
        TYPES.clear();
        Arrays.fill(OURS, null);
    }

    @Override
    public ResourceLocation getTextureLocation(FrostwolfEntity entity) {
        return FrostwolfModelData.TEXTURES[0];
    }

    @Override
    public void render(FrostwolfEntity entity, float yaw, float partial, PoseStack pose,
                       MultiBufferSource buffers, int light) {
        // 合体态：这只狼被塞进玩家身上（隐形 + 关 AI），形态模型由
        // JiuweiPlayerFormRenderer 单独画。这里必须让位，否则玩家位置会多出一只不动的"雕像"。
        if (entity.isInvisible() || entity.isInvisibleTo(Minecraft.getInstance().player)) {
            return;
        }
        FrostwolfModelData.Model model = FrostwolfModelData.get();
        if (model == null || model.bones.length == 0) {
            return;
        }
        ensureTextures();
        if (!LOGGED_GEO) {
            LOGGED_GEO = true;
            float[] mn = {1e9F, 1e9F, 1e9F};
            float[] mx = {-1e9F, -1e9F, -1e9F};
            int n = 0;
            for (FrostwolfModelData.Bone b : model.bones) {
                for (float[] arr : b.tris) {
                    if (arr == null) continue;
                    for (int i = 0; i + 4 < arr.length; i += 5) {
                        for (int k = 0; k < 3; k++) {
                            mn[k] = Math.min(mn[k], arr[i + k]);
                            mx[k] = Math.max(mx[k], arr[i + k]);
                        }
                        n++;
                    }
                }
            }
            com.ziyete.jiuwei.client.FrostwolfModelData.LOG.info(
                    "[霜风狼] 几何：{} 顶点，模型包围盒 x[{} {}] y[{} {}] z[{} {}] -> 实际 {} / {} / {} 格（U={}）",
                    n, mn[0], mx[0], mn[1], mx[1], mn[2], mx[2],
                    (mx[0] - mn[0]) * (1.0F / 16.0F) * SCALE,
                    (mx[1] - mn[1]) * (1.0F / 16.0F) * SCALE,
                    (mx[2] - mn[2]) * (1.0F / 16.0F) * SCALE, (1.0F / 16.0F) * SCALE);
        }
        FrostwolfModelData.Anim anim = NOANIM ? null : pickAnim(model, entity);
        float time = anim == null ? 0F : animTime(entity, partial, anim);
        // 每只按自己的渲染倍率算单位：正常 1.0，究极态天降的临时巨狼 2.6（只放大画面，不动碰撞箱）
        float u = (1.0F / 16.0F) * entity.getRenderScale();
        if (!LOGGED_LIGHT) {
            LOGGED_LIGHT = true;
            int self = net.minecraft.client.renderer.LevelRenderer.getLightColor(
                    entity.level(), net.minecraft.core.BlockPos.containing(
                            entity.getX(), entity.getY() + entity.getBbHeight() * 0.5D, entity.getZ()));
            com.ziyete.jiuwei.client.FrostwolfModelData.LOG.info(
                    "[霜风狼光照] 传入 light={} 自算 light={} 位置=({},{},{})", light, self,
                    entity.getX(), entity.getY(), entity.getZ());
            light = Math.max(light, self);
        }

        pose.pushPose();
        // 朝向：实机标定过 —— bbmodel 里鼻子朝 -Z（和原版实体模型同一套约定），
        // 所以必须跟原版一样转 (180 - yaw)。之前按"正面朝 +Z"少转了 180 度，
        // 结果狼的屁股对着行走方向（合体后从背后看反而看到脸）。
        pose.mulPose(Axis.YP.rotationDegrees(180.0F - yaw));
        pose.scale(u, u, u);
        // 阴影与光照沿用实体光照
        for (int i = 0; i < model.bones.length; i++) {
            if (model.bones[i].parent < 0) {
                drawBone(model, i, anim, time, pose, buffers, light, null);
            }
        }
        if (!LOGGED_BONE) {
            LOGGED_BONE = true;
        }
        pose.popPose();
        super.render(entity, yaw, partial, pose, buffers, light);
    }

    // ---------------------------------------------------------------- 贴图 / RenderType

    private static ResourceLocation mipLoc(ResourceLocation src) {
        return new ResourceLocation(src.getNamespace(), src.getPath().replace(".png", "_mip.png"));
    }

    private static boolean alive(TextureManager tm) {
        for (int i = 0; i < OURS.length; i++) {
            if (OURS[i] == null || tm.getTexture(mipLoc(FrostwolfModelData.TEXTURES[i])) != OURS[i]) {
                return false;
            }
        }
        return true;
    }

    /**
     * 每帧调用（很便宜：已就绪时只做几次 map 查表）。
     * 首次进世界 / 资源重载后重新生成 mip 链并注册；失败则整体回退到原版 cutout。
     */
    private static void ensureTextures() {
        if (RAW) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        TextureManager tm = mc.getTextureManager();
        if (inited && alive(tm)) {
            return;
        }
        TYPES.clear();
        Arrays.fill(OURS, null);
        usable = true;
        for (int i = 0; i < FrostwolfModelData.TEXTURES.length; i++) {
            ResourceLocation src = FrostwolfModelData.TEXTURES[i];
            ResourceLocation mip = mipLoc(src);
            try {
                MipTexture tex = new MipTexture(src);
                tm.register(mip, tex);
                tex.load(mc.getResourceManager());
                OURS[i] = tex;
                TYPES.put(src, translucent(mip));
            } catch (Throwable t) {
                FrostwolfModelData.LOG.warn("[霜风狼] mipmap 贴图载入失败，回退原版 cutout：" + src, t);
                usable = false;
                break;
            }
        }
        inited = true;
        if (usable) {
            FrostwolfModelData.LOG.info("[霜风狼] mipmap 贴图就绪：{} 张，三线性缩小 + 半透明混合（缩放 {}）",
                    OURS.length, SCALE);
        }
    }

    /**
     * 实体渲染：必须用 cutout（写深度、做 alpha 裁断）。
     * entityTranslucent 不写深度，同一个模型里前后三角会互相穿透，看起来就是"一堆乱色块/平板"。
     * 贴图采样方式由 MipTexture#setFilter 强制成"双线性放大 + 三线性缩小"，
     * 而且贴图在打包前已做过透明像素 RGB 外扩，不会把黑色混进来压暗。
     */
    private static RenderType translucent(ResourceLocation tex) {
        return RenderType.entityCutoutNoCull(tex);
    }

    /** 调试开关：-Djiuwei.frostwolf.raw=true 时直接用原版贴图 + cutout（测色彩通路是否正常） */
    private static final boolean RAW =
            Boolean.parseBoolean(System.getProperty("jiuwei.frostwolf.raw", "false"));
    /** 调试开关：-Djiuwei.frostwolf.flat=true 时全部三角用同一块纯粉色 texel（区分采样问题 / 光照问题） */
    private static final boolean FLAT =
            Boolean.parseBoolean(System.getProperty("jiuwei.frostwolf.flat", "false"));

    private static final boolean NOANIM =
            Boolean.parseBoolean(System.getProperty("jiuwei.frostwolf.noanim", "false"));

    private static RenderType typeFor(ResourceLocation tex) {
        if (FLAT) {
            return RenderType.entityCutoutNoCull(FrostwolfModelData.TEXTURES[0]);
        }
        if (RAW) {
            return RenderType.entityCutoutNoCull(tex);
        }
        RenderType rt = TYPES.get(tex);
        return rt != null ? rt : RenderType.entityCutoutNoCull(tex);
    }

    // ---------------------------------------------------------------- 动画

    private static float animTime(FrostwolfEntity e, float partial, FrostwolfModelData.Anim anim) {
        float t = (e.tickCount + partial) / 20.0F;
        if (anim.loop && anim.length > 0) {
            t = t % anim.length;
        }
        return t;
    }

    private static FrostwolfModelData.Anim pickAnim(FrostwolfModelData.Model model, FrostwolfEntity e) {
        // 技能动作优先：甩头（冰刃 / 冰封龙卷）、蹲伏（霜刺尾击）
        int state = e.getAnimState();
        String name;
        if (state == FrostwolfEntity.ANIM_CROUCH) {
            FrostwolfModelData.Anim crouch = model.anims.get("crouch_in");
            if (crouch != null) {
                crouch.loop = false;
                return crouch;
            }
            name = "crouch";
        } else if (state == FrostwolfEntity.ANIM_FLICK && model.anims.containsKey("prism_flick")) {
            return model.anims.get("prism_flick");
        } else {
            float speed = (float) e.getDeltaMovement().horizontalDistance();
            if (e.isShiftKeyDown()) {
                name = "crouch";
            } else if (speed > 0.16F) {
                name = "run";
            } else if (speed > 0.02F) {
                name = "walk";
            } else {
                name = "idle";
            }
        }
        FrostwolfModelData.Anim a = model.anims.get(name);
        return a != null ? a : model.anims.get("idle");
    }

    // ---------------------------------------------------------------- 骨骼绘制

    private static final float[] SAMPLE = new float[3];

    private static void drawBone(FrostwolfModelData.Model model, int index,
                                 FrostwolfModelData.Anim anim, float time,
                                 PoseStack pose, MultiBufferSource buffers, int light,
                                 FrostwolfModelData.Bone unused) {
        FrostwolfModelData.Bone bone = model.bones[index];
        float rx = bone.rx, ry = bone.ry, rz = bone.rz;
        float ox = 0F, oy = 0F, oz = 0F;
        float sx = 1F, sy = 1F, sz = 1F;
        if (anim != null) {
            FrostwolfModelData.Chan c = anim.rotation.get(bone.name);
            if (c != null) {
                FrostwolfModelData.sample(c, time, SAMPLE);
                rx += SAMPLE[0];
                ry += SAMPLE[1];
                rz += SAMPLE[2];
            }
            c = anim.position.get(bone.name);
            if (c != null) {
                FrostwolfModelData.sample(c, time, SAMPLE);
                ox += SAMPLE[0];
                oy += SAMPLE[1];
                oz += SAMPLE[2];
            }
            c = anim.scale.get(bone.name);
            if (c != null) {
                FrostwolfModelData.sample(c, time, SAMPLE);
                sx += SAMPLE[0];
                sy += SAMPLE[1];
                sz += SAMPLE[2];
            }
        }

        pose.pushPose();
        if (!LOGGED_BONE) {
            com.ziyete.jiuwei.client.FrostwolfModelData.LOG.info(
                    "[霜风狼骨骼] {} 旋转({},{},{}) 位移({},{},{}) 缩放({},{},{}) pivot({},{},{})",
                    bone.name, rx, ry, rz, ox, oy, oz, sx, sy, sz, bone.px, bone.py, bone.pz);
        }
        pose.translate(bone.px + ox, bone.py + oy, bone.pz + oz);
        if (rz != 0F) {
            pose.mulPose(Axis.ZP.rotationDegrees(rz));
        }
        if (ry != 0F) {
            pose.mulPose(Axis.YP.rotationDegrees(-ry));
        }
        if (rx != 0F) {
            pose.mulPose(Axis.XP.rotationDegrees(-rx));
        }
        if (sx != 1F || sy != 1F || sz != 1F) {
            pose.scale(sx, sy, sz);
        }
        pose.translate(-bone.px, -bone.py, -bone.pz);

        emit(model, bone, pose, buffers, light);

        for (int i = 0; i < model.bones.length; i++) {
            if (model.bones[i].parent == index) {
                drawBone(model, i, anim, time, pose, buffers, light, unused);
            }
        }
        pose.popPose();
    }

    private static void emit(FrostwolfModelData.Model model, FrostwolfModelData.Bone bone,
                             PoseStack pose, MultiBufferSource buffers, int light) {
        Matrix4f mat = pose.last().pose();
        for (int t = 0; t < FrostwolfModelData.TEXTURES.length; t++) {
            float[] tris = bone.tris[t];
            if (tris == null || tris.length < 15) {
                continue;
            }
            int[] size = model.texSize[t];
            float tw = size == null || size[0] <= 0 ? 1024F : size[0];
            float th = size == null || size[1] <= 0 ? 1024F : size[1];
            VertexConsumer vc = buffers.getBuffer(typeFor(FrostwolfModelData.TEXTURES[t]));
            for (int i = 0; i + 14 < tris.length; i += 15) {
                // 先算面法线（模型空间叉积）：顶点布局 [x,y,z,u,v]×3，第二个顶点在 +5、第三个在 +10
                float ax = tris[i + 5] - tris[i], ay = tris[i + 6] - tris[i + 1], az = tris[i + 7] - tris[i + 2];
                float bx = tris[i + 10] - tris[i], by = tris[i + 11] - tris[i + 1], bz = tris[i + 12] - tris[i + 2];
                float nx = ay * bz - az * by;
                float ny = az * bx - ax * bz;
                float nz = ax * by - ay * bx;
                float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
                if (len < 1.0E-6F) {
                    nx = 0F;
                    ny = 1F;
                    nz = 0F;
                } else {
                    nx /= len;
                    ny /= len;
                    nz /= len;
                }
                Matrix3f nm = pose.last().normal();
                Vector3f n = new Vector3f(nx, ny, nz).mul(nm);
                n.normalize();
                // 关键：实体 RenderType 是 VertexFormat.Mode.QUADS，
                // 每 4 个顶点解释成一个矩形。只写 3 个顶点会让后面的顶点全部错位，
                // 表现为"颜色串到别的三角、整体压暗、细节糊掉"。
                // 所以第 4 个顶点复制第 3 个（退化四边形，只多一个零面积三角）。
                for (int v = 0; v < 4; v++) {
                    int k = v > 2 ? 2 : v;
                    int o = i + k * 5;
                    if (FLAT) {
                        // 固定采样 tex0 的 (21,0) 那颗不透明粉象素：纹理固定、光照照常走，就能判出"变暗是光照还是采样"
                        vc.vertex(mat, tris[o], tris[o + 1], tris[o + 2])
                                .color(255, 255, 255, 255)
                                .uv(0.021F, 0.0005F)
                                .overlayCoords(OverlayTexture.NO_OVERLAY)
                                .uv2(0xF000F0)
                                .normal(n.x, n.y, n.z)
                                .endVertex();
                        continue;
                    }
                    // 贴图已做过透明像素 RGB 外扩，UV 落在 texel 边界也不会混进黑边，
                    // 所以不做 UV 内缩（内缩会把小毛片压成纯色块，正是"细节全没了"的元凶）
                    vc.vertex(mat, tris[o], tris[o + 1], tris[o + 2])
                            .color(255, 255, 255, 255)
                            .uv(tris[o + 3] / tw, tris[o + 4] / th)
                            .overlayCoords(OverlayTexture.NO_OVERLAY)
                            .uv2(light)
                            .normal(n.x, n.y, n.z)
                            .endVertex();
                }
            }
        }
    }
}
