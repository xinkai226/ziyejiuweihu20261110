package com.ziyete.jiuwei.effect;

import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

import java.util.UUID;

/**
 * 麻痹：冰块爆炸命中后施加，移动速度大幅下降、攻击削弱。
 * 施法者自身不吃麻痹，改为加速回血（在技能代码里处理）。
 */
public class ParalysisEffect extends MobEffect {

    private static final UUID SPEED_UUID = UUID.fromString("a1c4f0d2-6b3e-4a77-9d18-3f2b5c7e9a40");
    private static final UUID ATK_UUID = UUID.fromString("c9e1b3a4-77d0-4f26-8b51-6d2e4a0c1f83");

    public ParalysisEffect() {
        super(MobEffectCategory.HARMFUL, 0x6FD3FF);
        this.addAttributeModifier(Attributes.MOVEMENT_SPEED, SPEED_UUID.toString(),
                -0.85D, AttributeModifier.Operation.MULTIPLY_TOTAL);
        this.addAttributeModifier(Attributes.ATTACK_DAMAGE, ATK_UUID.toString(),
                -0.6D, AttributeModifier.Operation.MULTIPLY_TOTAL);
    }
}
