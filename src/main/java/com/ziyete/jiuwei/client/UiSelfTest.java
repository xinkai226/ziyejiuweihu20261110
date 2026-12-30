package com.ziyete.jiuwei.client;

import com.mojang.logging.LogUtils;
import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;

/**
 * 只在启动环境变量 JIUWEI_UITEST=1 时才干活：任务在手时反复把背包打开，
 * 用来截图确认背包里的任务面板（含"取消任务"按钮）真的画出来了。
 * 正式游玩时没有这个环境变量，什么都不做。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class UiSelfTest {

    private static final Logger LOG = LogUtils.getLogger();
    private static int wait;

    private UiSelfTest() {}

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || System.getenv("JIUWEI_UITEST") == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null) {
            return;
        }
        if (!QuestClientState.isActive()) {
            wait = 0;
            return;
        }
        if (++wait >= 20) {
            wait = 0;
            mc.setScreen(new InventoryScreen(mc.player));
            LOG.info("[uitest] 已打开背包（验证任务面板与取消按钮）");
        }
    }
}
