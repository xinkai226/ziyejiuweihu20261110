package com.ziyete.jiuwei.item;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * 枪械打"机制怪"：tacz 子弹的伤害走自己的通道，很多恐怖模组怪会把 hurt 直接挡掉，
 * 所以以前拿枪打它们一点血都不掉。
 *
 * 现在：枪械强化等级 ≥ 1 之后，如果这一发打上去目标血量纹丝不动，就在命中点补一次真伤。
 * 没升级的枪照旧打不动（保持"这玩意儿得升级才好使"的手感）。
 *
 * 全程反射接 tacz 的 EntityHurtByGunEvent（Pre 记血量，Post 对账），没装 tacz 直接跳过。
 */
public final class GunSpecialDamage {

    private static boolean tried;
    private static boolean ok;

    private static Method mGetHurtEntity;
    private static Method mGetAttacker;
    private static Method mGetAmount;
    private static Method mGetBaseAmount;

    /** 命中前快照：子弹实体 UUID -> 目标当时的血 */
    private static final class Snap {
        final LivingEntity target;
        final float healthBefore;
        final float absorptionBefore;
        final ServerLevel level;
        final long tick;

        Snap(LivingEntity target) {
            this.target = target;
            this.healthBefore = target.getHealth();
            this.absorptionBefore = target.getAbsorptionAmount();
            this.level = target.level() instanceof ServerLevel sl ? sl : null;
            this.tick = target.level().getGameTime();
        }

        float total() {
            return target.getHealth() + target.getAbsorptionAmount();
        }

        float totalBefore() {
            return healthBefore + absorptionBefore;
        }
    }

    private static final Map<String, Snap> SNAPS = new ConcurrentHashMap<>();

    private GunSpecialDamage() {}

    public static void init() {
        if (tried) {
            return;
        }
        tried = true;
        try {
            Class<?> pre = Class.forName("com.tacz.guns.api.event.common.EntityHurtByGunEvent$Pre");
            Class<?> post = Class.forName("com.tacz.guns.api.event.common.EntityHurtByGunEvent$Post");
            Class<?> base = Class.forName("com.tacz.guns.api.event.common.EntityHurtByGunEvent");
            mGetHurtEntity = base.getMethod("getHurtEntity");
            mGetAttacker = base.getMethod("getAttacker");
            mGetAmount = base.getMethod("getAmount");
            mGetBaseAmount = base.getMethod("getBaseAmount");
            MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, (Class) pre,
                    (Consumer) GunSpecialDamage::onPre);
            MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, (Class) post,
                    (Consumer) GunSpecialDamage::onPost);
            ok = true;
            com.mojang.logging.LogUtils.getLogger().info("[枪械真伤] 已接上 tacz 命中事件");
        } catch (Throwable t) {
            ok = false;
            com.mojang.logging.LogUtils.getLogger().info("[枪械真伤] 没接上 tacz（{}），跳过", t.toString());
        }
    }

    private static void onPre(Object event) {
        if (!ok) {
            return;
        }
        try {
            Object hurt = mGetHurtEntity.invoke(event);
            Object attacker = mGetAttacker.invoke(event);
            if (!(hurt instanceof LivingEntity target) || target.level().isClientSide()) {
                return;
            }
            if (!(attacker instanceof ServerPlayer player)) {
                return;
            }
            if (WeaponUpgrade.getLevel(player.getMainHandItem()) < 1) {
                return;
            }
            if (SNAPS.size() > 128) {
                SNAPS.clear();
            }
            SNAPS.put(key(target), new Snap(target));
        } catch (Throwable ignored) {
        }
    }

    private static void onPost(Object event) {
        if (!ok) {
            return;
        }
        try {
            Object hurt = mGetHurtEntity.invoke(event);
            if (!(hurt instanceof LivingEntity target)) {
                return;
            }
            Snap snap = SNAPS.remove(key(target));
            if (snap == null || snap.level == null) {
                return;
            }
            if (target.level().getGameTime() - snap.tick > 2) {
                return;
            }
            if (target.isRemoved() || !target.isAlive()) {
                return;
            }
            // 正常掉血了 -> 说明这怪本来就能被打，不用管
            if (snap.total() < snap.totalBefore() - 0.01F) {
                return;
            }
            float amount = 2.0F;
            Object baseAmount = mGetBaseAmount.invoke(event);
            if (baseAmount instanceof Float f && f > 0.0F) {
                amount = f;
            }
            Object attacker = mGetAttacker.invoke(event);
            if (!(attacker instanceof ServerPlayer player)) {
                return;
            }
            // 二次确认：打的人手上还是把升级过的枪（避免中途换枪/掉线）
            if (WeaponUpgrade.getLevel(player.getMainHandItem()) < 1) {
                return;
            }
            net.minecraft.world.damagesource.DamageSource source = null;
            try {
                Method mDs = Class.forName("com.tacz.guns.api.event.common.EntityHurtByGunEvent")
                        .getMethod("getDamageSource",
                                Class.forName("com.tacz.guns.api.event.common.GunDamageSourcePart"));
                Object part = Enum.valueOf((Class<Enum>) Class.forName(
                        "com.tacz.guns.api.event.common.GunDamageSourcePart"), "ARMOR_PIERCING");
                source = (net.minecraft.world.damagesource.DamageSource) mDs.invoke(event, part);
            } catch (Throwable ignored) {
            }
            if (source == null) {
                source = player.damageSources().playerAttack(player);
            }
            // 0.6.55：友方（自己、队友、自家九尾与霜风狼）不给补这一发
            if (com.ziyete.jiuwei.link.Squad.isFriendly(player, target)) {
                return;
            }
            com.ziyete.jiuwei.link.TrueDamage.force(target, amount, source);
            snap.level.sendParticles(net.minecraft.core.particles.ParticleTypes.CRIT,
                    target.getX(), target.getY() + target.getBbHeight() * 0.5D, target.getZ(),
                    10, 0.3D, 0.3D, 0.3D, 0.1D);
            player.displayClientMessage(net.minecraft.network.chat.Component
                    .literal("枪械强化生效 · 打穿了它的免疫")
                    .withStyle(net.minecraft.ChatFormatting.AQUA), true);
        } catch (Throwable ignored) {
        }
    }

    private static String key(Entity target) {
        return target.getUUID().toString();
    }
}
