package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.item.QuickReload;
import com.ziyete.jiuwei.link.ArmorPlates;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;

/**
 * 客户端侧的拉弓加速。
 * 拉弓动画、蓄力条、何时松手都看本地玩家的 useItemRemainingTicks；
 * 只让服务端把剩余 tick 扣快，玩家看到的是「还是原来那么慢」，所以这里本地也要用同一套算法同步推进。
 */
public final class QuickReloadClient {

    private QuickReloadClient() {}

    public static void tick() {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || !p.isUsingItem()) {
            QuickReload.resetAccelerateClient();
            return;
        }
        ItemStack held = p.getUseItem();
        boolean bowLike = held.getItem() instanceof BowItem || held.getItem() instanceof CrossbowItem;
        if (!bowLike) {
            QuickReload.resetAccelerateClient();
            return;
        }
        // 快手（含旧「快速换弹」附魔）：耗时直接砍 95%，客户端本地进度必须同步按 20 倍推进
        if (!QuickReload.hasQuick(held, JiuweiClientState.hasMark(ArmorPlates.BIT_QUICK_HAND))) {
            QuickReload.resetAccelerateClient();
            return;
        }
        QuickReload.accelerateUse(p, QuickReload.EXTRA_PER_TICK);
    }
}
