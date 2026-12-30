package com.ziyete.jiuwei.mixin.god;

import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 挡掉 The God 模组（modid god）给玩家的"超长/超强"拖人效果。
 *
 * <p>触发点是 {@code net.mcreator.god.procedures.HelpeventProcedure}（玩家进入 {@code god:help} 维度时由
 * {@code HelpDimension} 的 PlayerChangedDimensionEvent 调起）：它把玩家拽到 (0, 3, 1)、摆上 {@code god:help} 结构，
 * 再挂三个 99999 tick（约 69 分钟）的效果：
 * <ul>
 *   <li>{@code SLOWNESS} 等级 IV —— 走不动路</li>
 *   <li>{@code MINING_FATIGUE} 等级 101 —— 挖不动方块，困在小屋里出不来</li>
 *   <li>{@code BLINDNESS} 等级 IV —— 看不见</li>
 * </ul>
 * 同类长效果还有 {@code SacrificeStructProcedure}（慢速 IV + 挖掘疲劳 IV，9999 tick）、
 * {@code Iftimer0Procedure}（慢速 III，6000 tick）、{@code PlayerlookProcedure}（慢速 255 级，300 tick）、
 * {@code KnifePriShchielchkiePKMProcedure}（慢速 IV，1200 tick）。
 *
 * <p>这里只拦"玩家身上的慢速 / 挖掘疲劳 / 失明"，并且只拦明显是机关的那一档：等级 ≥200（255 级那种等于定身），
 * 时长 ≥5000 tick，或（等级 ≥IV 且时长 ≥1200 tick）。正常药水（慢速 I/II、几十秒）不受影响，
 * 其它模组的正常效果也不受影响。返回 {@code false} 等于这次施加上失败。
 *
 * <p>本工程没开 mixin refmap，所以 {@code remap = false} 直接用 SRG 名 {@code m_7292_} =
 * {@code addEffect(MobEffectInstance)}；{@code require = 0}＋可选配置，目标不存在时静默跳过。
 */
@Mixin(targets = "net.minecraft.world.entity.LivingEntity")
public class GodTrapEffectMixin {

    private static final Set<String> LOGGED = new LinkedHashSet<>();

    @Inject(method = "m_7292_", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void jiuwei$blockTrapDebuff(MobEffectInstance instance, CallbackInfoReturnable<Boolean> cir) {
        if (instance == null || !((Object) this instanceof Player)) {
            return;
        }
        if (!isTrapEffect(instance.getEffect())) {
            return;
        }
        int duration = instance.getDuration();
        int amplifier = instance.getAmplifier();
        // 等级 ≥200：PlayerlookProcedure 那种 255 级慢速（300 tick 但每 tick 刷一次，效果等于永久定身）
        boolean absurdLevel = amplifier >= 200;
        boolean longEnough = duration >= 5000;
        boolean strongAndLong = amplifier >= 3 && duration >= 1200;
        if (!absurdLevel && !longEnough && !strongAndLong) {
            return;
        }
        String key = instance.getEffect().getDescriptionId() + "/" + amplifier + "/" + duration;
        if (LOGGED.add(key)) {
            com.mojang.logging.LogUtils.getLogger().info(
                    "[九尾] 已挡掉拖人效果 {}（等级 {}，{} tick）", instance.getEffect().getDescriptionId(),
                    amplifier + 1, duration);
        }
        cir.setReturnValue(false);
    }

    private static boolean isTrapEffect(net.minecraft.world.effect.MobEffect effect) {
        return effect == MobEffects.MOVEMENT_SLOWDOWN
                || effect == MobEffects.DIG_SLOWDOWN
                || effect == MobEffects.BLINDNESS;
    }
}
