package com.ziyete.jiuwei.item;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;

import java.lang.reflect.Method;
import java.util.function.Consumer;

/**
 * 齐射（RPG 附魔）：玩家用带"齐射"的发射器打出第一发后，由服务端把后面几发补上。
 * tacz 是软依赖 —— 全程反射，没装 tacz 时 init() 直接失败退出，不影响别的功能。
 *
 * 关掉"消耗弹药"的做法：补射前把弹匣补到 1 发、枪膛置 true，等于附魔自带额外火箭，不从背包扣弹。
 * 补射会被 tacz 的冷却 / 上弹挡下（RPG 每发都要重装），所以补射失败不放弃：取消上弹、继续补，
 * 直到几发打满或重试次数用完 —— 以前一旦被挡就静默结束，等于只剩第一发。
 */
public final class RpgSalvo {

    private static boolean tried;
    private static boolean ok;

    private static Method mGetShooter;
    private static Method mGetGunStack;
    private static Method mGunOrNull;
    private static Method mFromLiving;
    private static Method mShoot;
    private static Method mSetAmmo;
    private static Method mSetBarrel;
    private static Method mCancelReload;

    /** 补射进行中：谁、还剩几发、下次尝试的 tick */
    private static ServerPlayer pending;
    private static int pendingShots;
    private static int nextTick;
    private static int retries;
    /** 自己补射触发的开火事件不要再排队，否则无限齐射 */
    private static boolean selfFiring;

    private RpgSalvo() {}

    /** 在 mod 加载阶段调一次；tacz 不在就静默失败 */
    public static void init() {
        if (tried) {
            return;
        }
        tried = true;
        try {
            Class<?> evt = Class.forName("com.tacz.guns.api.event.common.GunFireEvent");
            mGetShooter = evt.getMethod("getShooter");
            mGetGunStack = evt.getMethod("getGunItemStack");
            Class<?> igun = Class.forName("com.tacz.guns.api.item.IGun");
            mGunOrNull = igun.getMethod("getIGunOrNull", ItemStack.class);
            mSetAmmo = igun.getMethod("setCurrentAmmoCount", ItemStack.class, int.class);
            mSetBarrel = igun.getMethod("setBulletInBarrel", ItemStack.class, boolean.class);
            Class<?> op = Class.forName("com.tacz.guns.api.entity.IGunOperator");
            mFromLiving = op.getMethod("fromLivingEntity", net.minecraft.world.entity.LivingEntity.class);
            mShoot = op.getMethod("shoot", java.util.function.Supplier.class,
                    java.util.function.Supplier.class);
            mCancelReload = op.getMethod("cancelReload");
            // 动态注册：Class 是反射拿到的，用 4 参重载把监听绑到 GunFireEvent 上
            MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, (Class) evt,
                    (Consumer) RpgSalvo::onFire);
            ok = true;
            com.mojang.logging.LogUtils.getLogger().info("[齐射] 已接管 tacz 开火事件");
        } catch (Throwable t) {
            ok = false;
            com.mojang.logging.LogUtils.getLogger().info("[齐射] 没接上 tacz（{}），附魔只会是摆设", t.toString());
        }
    }

    public static boolean ready() {
        return ok;
    }

    private static void onFire(Object event) {
        if (!ok || selfFiring) {
            return;
        }
        try {
            Object shooter = mGetShooter.invoke(event);
            if (!(shooter instanceof ServerPlayer player)) {
                return;
            }
            ItemStack gun = (ItemStack) mGetGunStack.invoke(event);
            int level = enchantLevel(gun);
            int extra = com.ziyete.jiuwei.enchant.SalvoEnchantment.shots(level) - 1;
            if (extra <= 0) {
                return;
            }
            pending = player;
            pendingShots = extra;
            retries = 0;
            nextTick = player.tickCount + 1;
        } catch (Throwable ignored) {
        }
    }

    private static int enchantLevel(ItemStack gun) {
        return net.minecraft.world.item.enchantment.EnchantmentHelper.getItemEnchantmentLevel(
                com.ziyete.jiuwei.JiuweiMod.SALVO.get(), gun);
    }

    /** 每 tick 由玩家 tick 事件驱动 */
    public static void tick(ServerPlayer player) {
        if (!ok || pending == null || pending != player || pendingShots <= 0) {
            return;
        }
        if (player.tickCount < nextTick) {
            return;
        }
        if (player.isDeadOrDying() || !player.isAlive()) {
            clear();
            return;
        }
        ItemStack gun = player.getMainHandItem();
        if (enchantLevel(gun) <= 0) {
            gun = player.getOffhandItem();
        }
        if (enchantLevel(gun) <= 0) {
            clear();
            return;
        }
        try {
            Object igun = mGunOrNull.invoke(null, gun);
            if (igun == null) {
                clear();
                return;
            }
            // 白送一发：弹匣补 1、枪膛置有弹，补射不吃玩家背包里的火箭
            mSetAmmo.invoke(igun, gun, Math.max(1, 1));
            mSetBarrel.invoke(igun, gun, true);
            // RPG 打完一发会进入上弹；不取消的话后面几发永远打不出来
            try {
                mCancelReload.invoke(mFromLiving.invoke(null, player));
            } catch (Throwable ignored) {
            }
            Object operator = mFromLiving.invoke(null, player);
            Object result;
            selfFiring = true;
            try {
                result = mShoot.invoke(operator,
                        (java.util.function.Supplier<Float>) () -> 0.0F,
                        (java.util.function.Supplier<Float>) () -> 1.0F);
            } finally {
                selfFiring = false;
            }
            boolean fired = result != null && "SUCCESS".equals(result.toString());
            if (fired) {
                pendingShots--;
                retries = 0;
                nextTick = player.tickCount + 3;
                if (pendingShots <= 0) {
                    clear();
                }
            } else {
                // 冷却 / 还在上弹：再等几 tick 重来，最多 30 次，别死循环
                retries++;
                if (retries == 1) {
                    com.mojang.logging.LogUtils.getLogger().info("[齐射] 补射被挡（{}），改为等冷却再补", result);
                }
                if (retries > 30) {
                    clear();
                } else {
                    nextTick = player.tickCount + 3;
                }
            }
        } catch (Throwable t) {
            clear();
        }
    }

    private static void clear() {
        pending = null;
        pendingShots = 0;
        retries = 0;
    }
}
