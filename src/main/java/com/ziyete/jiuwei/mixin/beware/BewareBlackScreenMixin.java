package com.ziyete.jiuwei.mixin.beware;

import net.minecraftforge.client.event.RenderGuiEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 屏蔽 Beware The Rain（modid {@code bwrtherain}，包 {@code net.mcreator.vapor}）的全屏黑幕。
 *
 * <p>这个模组的"黑暗"不是 {@code MobEffects.DARKNESS}，也不是雾，而是
 * {@code net.mcreator.vapor.client.screens.BlackScreenOverlay}：
 * 它挂在 {@code RenderGuiEvent.Pre} 上，直接往 HUD 层拍一整块不透明黑色四边形，
 * 玩家视角全黑、只剩准星。因为走的是 GUI 绘制，雾效复原（FogGuard）和驱散黑暗效果都拦不住。
 *
 * <p>这里只掐这一块黑幕的绘制入口：{@code eventHandler} 一进来就 cancel，
 * 其它惊吓 overlay（RoseScare / VaporScare / ValemStare 等）保持原样 —— 恐怖桥段照旧，
 * 只是不再把整屏刷黑。
 *
 * <p>目标类在对方模组里、名字不在映射范围，本工程也没开 refmap，所以 {@code remap = false}；
 * 配合 {@code require = 0} 与独立的 {@code jiuwei.beware.mixins.json}（required=false），
 * 没装这个模组时整份配置静默跳过，不会崩游戏。
 */
@Mixin(targets = "net.mcreator.vapor.client.screens.BlackScreenOverlay")
public class BewareBlackScreenMixin {

    @Inject(method = "eventHandler", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void jiuwei$skipFullBlack(RenderGuiEvent.Pre event, CallbackInfo ci) {
        ci.cancel();
    }
}
