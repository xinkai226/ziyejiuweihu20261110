package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.network.ClientUiBridge;

/**
 * 真正开界面的那一半，只在客户端加载（服务端 classpath 里根本没有 Screen）。
 * {@link com.ziyete.jiuwei.network.JiuweiNetwork} 里只出现 {@link ClientUiBridge}，
 * 不出现任何 {@code net.minecraft.client.*} 类型，专用服务器才能正常启动。
 */
public final class ForgeClientBridge implements ClientUiBridge {

    @Override
    public void openStreakLoadout() {
        if (!com.ziyete.jiuwei.compat.KillstreakCompat.installed()) {
            return;
        }
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        String[] slots = com.ziyete.jiuwei.client.ui.StreakLoadoutScreen.cachedSlots();
        mc.setScreen(new com.ziyete.jiuwei.client.ui.StreakLoadoutScreen(slots[0], slots[1], slots[2]));
    }

    @Override
    public void openSpawnChoice() {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        com.ziyete.jiuwei.client.JiuweiClientState.setSpawnChoicePending(true);
        mc.setScreen(new com.ziyete.jiuwei.client.ui.SpawnChoiceScreen());
    }

    @Override
    public void openForge(net.minecraft.core.BlockPos anvilPos) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        mc.setScreen(new com.ziyete.jiuwei.client.ui.JiuweiPanelScreen(
                com.ziyete.jiuwei.client.ui.JiuweiPanelScreen.Tab.WEAPON, true, anvilPos));
    }

    @Override
    public void openEggTalk(java.util.List<String> lines, int stage) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        if (stage < 0) {
            if (mc.screen instanceof com.ziyete.jiuwei.client.ui.JiuweiEggTalkScreen) {
                mc.setScreen(null);
            }
            return;
        }
        mc.setScreen(new com.ziyete.jiuwei.client.ui.JiuweiEggTalkScreen(lines, stage));
    }

    @Override
    public void openShop(boolean eggRestock) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        com.ziyete.jiuwei.client.JiuweiClientState.setEggRestock(eggRestock);
        mc.setScreen(new com.ziyete.jiuwei.client.ui.JiuweiPanelScreen(
                com.ziyete.jiuwei.client.ui.JiuweiPanelScreen.Tab.SHOP, true));
    }

    @Override
    public void quickBookResult(String title, String target, String detail, boolean ok) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        mc.setScreen(new com.ziyete.jiuwei.client.ui.QuickBookResultScreen(title, target, detail, ok));
    }

    @Override
    public void ysmEvicted(String modelId) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        if (mc.player != null) {
            mc.player.displayClientMessage(net.minecraft.network.chat.Component.literal(
                    "[YSM] 临时模型 " + modelId + " 已从服务端撤下"), false);
        }
    }
}
