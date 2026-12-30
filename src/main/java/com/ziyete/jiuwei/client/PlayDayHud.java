package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;

/**
 * 左上角「游玩天数：N」。
 *
 * <p>原来这行是 mistsubtitles（自定义包）画的：位置 4,4、纯白、带阴影、
 * 天数 = 客户端 level 的 getDayTime() / 24000 + 1。这里按原样接管，
 * 换成我们自己的实现，行为保持一致，存档里的天数不会跳。
 *
 * <p>如果 mistsubtitles 还在 mods 里，就先让它画，避免左上角出现两行一模一样的字；
 * 等它被移出 mods，这里自动接管。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class PlayDayHud {

    /** 原版那行字用的颜色（纯白）与内边距，和 mistsubtitles 对齐 */
    private static final int WHITE = 0xFFFFFFFF;
    private static final int PAD = 4;
    /** 模组名占左上角第一行，这行下移一行，免得两行字压在一起 */
    private static final int PAD_Y = PAD + 13;

    private PlayDayHud() {}

    @SubscribeEvent
    public static void register(RegisterGuiOverlaysEvent event) {
        event.registerAboveAll("jiuwei_play_day", PlayDayHud::render);
    }

    private static void render(ForgeGui gui, GuiGraphics g, float partialTick, int width, int height) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.player == null || mc.level == null) {
            return;
        }
        if (mistsubtitlesLoaded()) {
            return;
        }
        long day = mc.level.getDayTime() / 24000L + 1L;
        g.drawString(mc.font, "游玩天数：" + day, PAD, PAD_Y, WHITE, true);
    }

    private static boolean mistsubtitlesLoaded() {
        try {
            ModList mods = ModList.get();
            return mods != null && mods.isLoaded("mistsubtitles");
        } catch (Throwable ignored) {
            return false;
        }
    }
}
