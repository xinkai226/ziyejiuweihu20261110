package com.ziyete.jiuwei.client.compat;

import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 让兼容补齐界面在主菜单之前出现一次。
 * <p>
 * 时机：Mojang logo + 进度条那条"启动加载"走完、{@link TitleScreen} 第一次初始化时，
 * 把界面顶到前面；玩家关掉后才回到主菜单。
 * <p>
 * 整个游戏进程只自动弹一次（{@link #handled}），从游戏里退回主菜单不会再弹。
 * 玩家想再看，用 {@code /jiuwei compatui} 或重新启动。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class CompatAutoOpen {

    private static boolean handled = false;

    private CompatAutoOpen() {}

    /** 界面已经出现过（或玩家已经关掉）→ 不再自动弹 */
    public static void markHandled() {
        handled = true;
    }

    @SubscribeEvent
    public static void onScreenInit(ScreenEvent.Init.Post event) {
        if (handled) {
            return;
        }
        if (!(event.getScreen() instanceof TitleScreen)) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        // 只有在"还没进世界"的主菜单阶段才弹，避免误伤某些直接连服的场景
        if (mc.level != null) {
            return;
        }
        handled = true;
        // 等 TitleScreen 这一帧初始化走完再换屏，避免在 Init 回调里直接 setScreen 造成重入
        mc.execute(() -> {
            if (mc.screen instanceof TitleScreen) {
                mc.setScreen(new CompatScreen());
            }
        });
    }
}
