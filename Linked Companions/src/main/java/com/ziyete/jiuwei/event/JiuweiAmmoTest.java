package com.ziyete.jiuwei.event;

import com.mojang.logging.LogUtils;
import com.ziyete.jiuwei.item.TaczLink;
import com.ziyete.jiuwei.link.Supply;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/**
 * 补给自检（-Djiuwei.ammotest=true）：
 * 造一把 tacz 手枪（空弹匣 + 背包里没有弹药），跑一遍补给，打印弹匣/背包弹药的前后变化。
 * 只用于单机验证，正常游玩不会触发。
 */
public final class JiuweiAmmoTest {

    private static final org.slf4j.Logger LOG = LogUtils.getLogger();

    private JiuweiAmmoTest() {}

    public static void run(ServerPlayer player) {
        LOG.info("[弹测] ===== 背包里现成的枪（补给前） =====");
        dumpGuns(player);
        String gunId = "tacz:cz75";
        ItemStack gun = buildGun(gunId, 0);
        if (gun.isEmpty()) {
            LOG.info("[弹测] 造枪失败，tacz 可能没装");
            return;
        }
        player.getInventory().add(gun);
        ItemStack held = findGun(player, gunId);
        LOG.info("[弹测] 拿到枪 {} 弹匣={} usesDummy={} ammoId={}",
                TaczLink.gunIdOf(held), TaczLink.currentAmmo(held),
                TaczLink.usesDummyAmmo(held), TaczLink.ammoIdOf(held));
        LOG.info("[弹测] 补给前：弹匣={} 背包弹药={}",
                TaczLink.currentAmmo(held), TaczLink.inventoryAmmoCount(player, TaczLink.ammoIdOf(held)));

        String msg = Supply.run(player);
        held = findGun(player, gunId);
        LOG.info("[弹测] 补给结果：{}", msg);
        LOG.info("[弹测] 补给后：弹匣={} 背包弹药={}",
                TaczLink.currentAmmo(held), TaczLink.inventoryAmmoCount(player, TaczLink.ammoIdOf(held)));

        // 第二轮：弹匣打空再补，确认还能补上
        TaczLink.setAmmo(held, 0);
        LOG.info("[弹测] 打空后：弹匣={}", TaczLink.currentAmmo(held));
        Supply.run(player);
        held = findGun(player, gunId);
        LOG.info("[弹测] 二次补给后：弹匣={} 背包弹药={}",
                TaczLink.currentAmmo(held), TaczLink.inventoryAmmoCount(player, TaczLink.ammoIdOf(held)));

        // 把枪切到手上，方便截图看 HUD 备弹数
        for (int i = 0; i < 9; i++) {
            if (TaczLink.gunIdOf(player.getInventory().getItem(i)) != null) {
                player.getInventory().selected = i;
                LOG.info("[弹测] 已切到快捷栏第 {} 格", i + 1);
                break;
            }
        }
        LOG.info("[弹测] ===== 补给后全背包 =====");
        dumpGuns(player);
    }

    private static void dumpGuns(ServerPlayer player) {
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            String id = TaczLink.gunIdOf(stack);
            if (id == null) {
                continue;
            }
            String ammoId = TaczLink.ammoIdOf(stack);
            LOG.info("[弹测] 槽{} {} 弹匣={}/{} usesDummy={} 备弹={}/{} 弹药id={} 背包{}={}",
                    i, id, TaczLink.currentAmmo(stack), TaczLink.capacityFor(stack),
                    TaczLink.usesDummyAmmo(stack),
                    TaczLink.dummyAmmo(stack), TaczLink.maxDummyAmmo(stack),
                    ammoId, ammoId, TaczLink.inventoryAmmoCount(player, ammoId));
        }
    }

    private static ItemStack findGun(ServerPlayer player, String gunId) {
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (gunId.equals(TaczLink.gunIdOf(stack))) {
                return stack;
            }
        }
        return ItemStack.EMPTY;
    }

    /** 走 tacz 的 GunItemBuilder（反射，避免编译期依赖） */
    private static ItemStack buildGun(String gunId, int ammoInMag) {
        try {
            Class<?> b = Class.forName("com.tacz.guns.api.item.builder.GunItemBuilder");
            Object builder = b.getMethod("create").invoke(null);
            builder = b.getMethod("setId", ResourceLocation.class).invoke(builder, new ResourceLocation(gunId));
            builder = b.getMethod("setAmmoCount", int.class).invoke(builder, ammoInMag);
            Object stack = b.getMethod("build").invoke(builder);
            return stack instanceof ItemStack is ? is : ItemStack.EMPTY;
        } catch (Throwable t) {
            LOG.info("[弹测] GunItemBuilder 反射失败：{}", t.toString());
            return ItemStack.EMPTY;
        }
    }
}
