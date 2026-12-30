package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 关掉原版的血心 / 护甲图标，交给左下角状态面板画（血条 + 护甲板条）。
 * 另外：倒地期间把所有原版 HUD 全部藏起来（准星、快捷栏、聊天、经验条、血量、Boss 条……），
 * 只留模组自己画的底部救援条；救起来之后这些原版 HUD 会自动恢复。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class JiuweiHudHider {

    private JiuweiHudHider() {}

    @SubscribeEvent
    public static void onRender(RenderGuiOverlayEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || mc.screen != null) {
            return;
        }
        String path = event.getOverlay().id().getPath();
        // 自己那条状态栏（左下角面板 / 倒地救援条）不藏
        if (path.equals("jiuwei_status")) {
            return;
        }
        if (JiuweiClientState.isDowned()) {
            event.setCanceled(true);
            return;
        }
        if (path.equals("player_health") || path.equals("armor_level")) {
            event.setCanceled(true);
        }
    }
}
