package com.ziyete.jiuwei.mixin;

import com.ziyete.jiuwei.compat.KillstreakPowerKnobs;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 放大连杀模组自己的爆炸半径系数。
 *
 * <p>它每次爆炸都会算 {@code radius = radius * blastScale(unit) * radiusScale(unit)}
 * （见 {@code net.killstreakcod.universal.TacticalRuntime#blast}），
 * 我们在 {@code radiusScale} 的返回值上再乘一层倍数，等于所有连杀的杀伤半径一起变大。
 *
 * <p>伤害不走这里：伤害改成直接写它官方配置里的 {@code [damage]} 表
 * （见 {@link com.ziyete.jiuwei.compat.KillstreakPreset}），
 * 这样即使换模组版本把方法名改了，伤害那部分照样生效，不会全崩。
 *
 * <p>目标类属于它模组，名字不在 SRG 映射范围内，所以 {@code remap = false}。
 */
@Mixin(targets = "net.killstreakcod.universal.ResearchCombat")
public class KillstreakResearchCombatMixin {

    @Inject(method = "radiusScale", at = @At("RETURN"), cancellable = true, remap = false)
    private static void jiuwei$radiusScale(CallbackInfoReturnable<Float> cir) {
        try {
            Float v = cir.getReturnValue();
            if (v == null) {
                return;
            }
            float f = KillstreakPowerKnobs.radiusFactor();
            if (f > 1.0E-4F && Math.abs(f - 1.0F) > 1.0E-4F) {
                cir.setReturnValue(v * f);
            }
        } catch (Throwable ignored) {
        }
    }
}
