package com.ziyete.jiuwei.mixin.god;

import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * 拦掉 The God（modid {@code god}）Boss 的"血量 ≤950 自动回满"。
 *
 * <p>原逻辑在 {@code net.mcreator.god.procedures.KickProcedure#execute}：
 * 先判断 {@code getHealth() <= 950}，成立就 {@code setHealth(1000.0f)} 把自己补满，
 * 再执行 {@code kick @a ...} 把全服踢下线（那一句已由 {@link GodKickProcedureMixin} 拦掉）。
 * 结果是任何武器打到 950 就回满，枪械、近战永远磨不掉 1000 血。
 *
 * <p>这里只吞掉那一次 {@code setHealth}：血量照常往下掉，其它行为（放方块、效果、台词）不受影响。
 * 配合九尾强化后的伤害，枪械可以正常把 Boss 打死了；九尾三击抹除仍然有效。
 *
 * <p>目标类在对方模组里，方法名不在映射范围，本工程也没开 refmap，所以 {@code remap = false}
 * 直接用 SRG 名 {@code m_21153_} = {@code setHealth(float)}；{@code require = 0}
 * ＋独立可选配置，没装 The God 时静默跳过。
 */
@Mixin(targets = "net.mcreator.god.procedures.KickProcedure")
public class GodNoRefillMixin {

    @Redirect(
            method = "execute",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/LivingEntity;m_21153_(F)V"
            ),
            remap = false,
            require = 0
    )
    private static void jiuwei$noRefill(LivingEntity entity, float amount) {
        // 什么都不做：不再把血补回 1000
    }
}
