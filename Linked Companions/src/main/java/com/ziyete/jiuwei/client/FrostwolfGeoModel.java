package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.entity.FrostwolfEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.model.GeoModel;

/**
 * 霜风狼（虹光 044 · 六尾衔刃）GeckoLib 模型绑定。
 *
 * 0.6.30：换成作者给的新资源包（bedrock 几何 1.12 + 32 根骨骼，全部是 cube），
 * GeckoLib 4.8.6 能直接烘焙；之前那套 bbmodel 走 poly_mesh，GeckoLib 只解析不画，
 * 才退回自研三角面渲染（client/FrostwolfRenderer，现在留作对照、不再注册）。
 */
public class FrostwolfGeoModel extends GeoModel<FrostwolfEntity> {

    private static final ResourceLocation MODEL =
            new ResourceLocation(JiuweiMod.MODID, "geo/prism044.geo.json");
    private static final ResourceLocation TEXTURE =
            new ResourceLocation(JiuweiMod.MODID, "textures/entity/prism044.png");
    private static final ResourceLocation ANIM =
            new ResourceLocation(JiuweiMod.MODID, "animations/prism044.animation.json");

    @Override
    public ResourceLocation getModelResource(FrostwolfEntity animatable) {
        return MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(FrostwolfEntity animatable) {
        return TEXTURE;
    }

    @Override
    public ResourceLocation getAnimationResource(FrostwolfEntity animatable) {
        return ANIM;
    }

    /**
     * 冰刃（prism 骨骼）是"六尾衔刃"的招牌形象：宠物态和合体态都常驻衔在嘴里，
     * 所以整条常显（0.6.41 用户要求非链接时嘴里也要有兵器），不再只在甩头动作里冒出来。
     * <p>
     * 另外放 root 的那一段是究极态天降巨狼的俯冲姿态：tilt = -85° 时整只头朝下、
     * 后腿与髋部朝上砸下来（0.6.41 用户按 Blender 截图确认的方向）。正常狼 tilt 恒 0，
     * 只有天降临时巨狼（isUltWolf）才动 root，不会影响普通狼的动画。
     */
    @Override
    public void applyMolangQueries(FrostwolfEntity animatable, double animTime) {
        super.applyMolangQueries(animatable, animTime);
        GeoBone prism = this.getBone("prism").orElse(null);
        if (prism != null) {
            prism.setHidden(false);
        }
        if (animatable.isUltWolf()) {
            GeoBone root = this.getBone("root").orElse(null);
            if (root != null) {
                root.setRotX((float) Math.toRadians(animatable.getTilt()));
            }
        }
    }
}
