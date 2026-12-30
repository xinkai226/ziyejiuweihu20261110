package com.ziyete.jiuwei.effect;

import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;

/**
 * 不死图腾效果：携带时抵挡一次致命伤害，触发后消耗。
 * 真正的判定在 JiuweiForgeEvents 的 LivingDamageEvent 里做。
 */
public class UndyingGraceEffect extends MobEffect {

    public UndyingGraceEffect() {
        super(MobEffectCategory.BENEFICIAL, 0xFFD166);
    }
}
