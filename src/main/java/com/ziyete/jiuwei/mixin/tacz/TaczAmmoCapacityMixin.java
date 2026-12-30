package com.ziyete.jiuwei.mixin.tacz;

import com.tacz.guns.resource.pojo.data.gun.GunData;
import com.ziyete.jiuwei.item.WeaponUpgrade;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 让"强化扩容"按物品生效，而不是改写全局 GunData。
 *
 * <p>TACZ 的弹匣容量放在 GunData 里，而 GunData 是按枪械型号共享的一份配置：
 * 直接改它，同型号不同等级的枪会互相覆盖（30 级的人换弹，20 级的人也变成 30 级的容量）。
 *
 * <p>这里在 tacz 自己的容量计算出口 —— {@code AttachmentDataUtils#getAmmoCountWithAttachment}
 * （它已经把裸枪 ammoAmount 和扩容弹匣 extendedMagAmmoAmount 合成好了）—— 再乘一次
 * "这把枪自己的等级倍率"。GunData 保持原值，于是每把枪各算各的，互不影响。
 *
 * <p>目标类属于 TACZ，不在我们的映射范围，所以 {@code remap = false}；
 * 配置放在 jiuwei.tacz.mixins.json（required=false），没装 tacz 时整份配置跳过。
 */
@Mixin(targets = "com.tacz.guns.util.AttachmentDataUtils")
public class TaczAmmoCapacityMixin {

    @Inject(method = "getAmmoCountWithAttachment", at = @At("RETURN"), cancellable = true, remap = false)
    private static void jiuwei$scaleByLevel(ItemStack stack, GunData gunData,
                                           CallbackInfoReturnable<Integer> cir) {
        try {
            if (stack == null || stack.isEmpty()) {
                return;
            }
            int lv = WeaponUpgrade.getLevel(stack);
            if (lv <= 0) {
                return;
            }
            Integer base = cir.getReturnValue();
            if (base == null || base <= 0) {
                return;
            }
            // GunData 已经被写过（例如加特林固定 300）就不重复放大，避免双倍
            int origBase = com.ziyete.jiuwei.item.TaczLink.baseAmmo(stack);
            int live = com.ziyete.jiuwei.item.TaczLink.liveAmmo(stack);
            if (origBase > 0 && live > origBase) {
                return;
            }
            int scaled = (int) Math.round(base * WeaponUpgrade.magMultiplier(lv));
            if (scaled > base) {
                cir.setReturnValue(scaled);
            }
        } catch (Throwable ignored) {
            // 任何异常都不影响 tacz 原本的结果
        }
    }
}
