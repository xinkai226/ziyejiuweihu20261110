package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.network.JiuweiNetwork;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 背包任务面板的交互：
 * - 打开背包时问一次服务端："我现在有任务吗"（服务端回 QuestSyncPacket）
 * - 点在"取消任务"上就把任务退掉
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class JiuweiQuestPanelEvents {

    private JiuweiQuestPanelEvents() {}

    @SubscribeEvent
    public static void onScreenInit(ScreenEvent.Init.Post event) {
        if (!JiuweiQuestPanel.onInventoryScreen()) {
            return;
        }
        // 每次打开背包都同步一次，避免面板显示的是"上次那份旧进度"
        JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.QuestQueryPacket());
    }

    @SubscribeEvent
    public static void onMousePressed(ScreenEvent.MouseButtonPressed.Pre event) {
        if (event.getButton() != 0 || !QuestClientState.isActive() || !QuestClientState.canCancel()) {
            return;
        }
        if (!JiuweiQuestPanel.onInventoryScreen()) {
            return;
        }
        if (!JiuweiQuestPanel.hitCancel(event.getMouseX(), event.getMouseY())) {
            return;
        }
        JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.QuestCancelPacket());
        event.setCanceled(true);
    }
}
