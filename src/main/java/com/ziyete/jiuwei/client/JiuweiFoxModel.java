package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

/**
 * 九尾狐模型绑定：按实体的 variant 在冰狐 / 狐狐两套模型之间切换。
 */
public class JiuweiFoxModel extends GeoModel<JiuweiFoxEntity> {

    private static final ResourceLocation MODEL_ICE =
            new ResourceLocation(JiuweiMod.MODID, "geo/jiuwei_fox.geo.json");
    private static final ResourceLocation TEXTURE_ICE =
            new ResourceLocation(JiuweiMod.MODID, "textures/entity/jiuwei_fox.png");
    private static final ResourceLocation ANIM_ICE =
            new ResourceLocation(JiuweiMod.MODID, "animations/jiuwei_fox.animation.json");

    private static final ResourceLocation MODEL_PURPLE =
            new ResourceLocation(JiuweiMod.MODID, "geo/jiuwei_fox_purple.geo.json");
    private static final ResourceLocation TEXTURE_PURPLE =
            new ResourceLocation(JiuweiMod.MODID, "textures/entity/jiuwei_fox_purple.png");
    private static final ResourceLocation ANIM_PURPLE =
            new ResourceLocation(JiuweiMod.MODID, "animations/jiuwei_fox_purple.animation.json");

    @Override
    public ResourceLocation getModelResource(JiuweiFoxEntity animatable) {
        return animatable.getVariant() == 0 ? MODEL_ICE : MODEL_PURPLE;
    }

    @Override
    public ResourceLocation getTextureResource(JiuweiFoxEntity animatable) {
        return animatable.getVariant() == 0 ? TEXTURE_ICE : TEXTURE_PURPLE;
    }

    @Override
    public ResourceLocation getAnimationResource(JiuweiFoxEntity animatable) {
        return animatable.getVariant() == 0 ? ANIM_ICE : ANIM_PURPLE;
    }
}
