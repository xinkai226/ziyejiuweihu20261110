package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.item.TaczLink;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;

/**
 * 客户端弹匣容量对齐。
 * tacz 的 canReload 用的是客户端自己那份 CommonGunIndex（GunData.ammoAmount），
 * 强化只改了服务端那份，客户端还以为弹匣只有原始 18 发，
 * 于是 107 发也被当成"满的"，按 R 没反应；掉到 17 发才肯换弹。
 * 每 10 tick 按主手这把枪的强化等级把客户端配置重算一遍。
 */
public final class GunCapacityClient {

    private static int ticker;

    private GunCapacityClient() {}

    public static void tick() {
        if (++ticker % 10 != 0) {
            return;
        }
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        ItemStack stack = player.getMainHandItem();
        if (stack.isEmpty()) {
            return;
        }
        TaczLink.syncCapacity(stack);
        // 加特林：枪包没写 ammo_amount 时容量是 0，服务端会被 MinigunTweaks 兜成 300，
        // 客户端这份 GunData 也得同样兜一下，否则两边容量不一致，HUD / 换弹判定会打架
        if (TaczLink.isMinigun(stack) && TaczLink.baseAmmo(stack) <= 0
                && TaczLink.maxDummyAmmo(stack) <= 0) {
            TaczLink.applyCapacity(stack, 300);
        }
    }
}
