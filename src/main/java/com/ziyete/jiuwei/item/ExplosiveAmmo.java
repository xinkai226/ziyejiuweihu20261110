package com.ziyete.jiuwei.item;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;

import java.lang.reflect.Method;
import java.util.function.Consumer;

/**
 * 「爆炸弹药」的实弹效果：狙击枪 / 手枪 / 弓 / 弩 带这本附魔时，弹着点会炸开一发大范围榴弹。
 * 0.3.66 起两把枪数值完全统一：半径 6.0 格、满伤圈 3.5 格、外圈保底 70%、固定伤害基数 12。
 *
 * 两条命中路径都接管：
 * 1) 打中生物 —— tacz 的 EntityHurtByGunEvent.Post
 * 2) 打中地面 / 方块 / 墙 —— tacz 的 server 端 AmmoHitBlockEvent（以前只有打中生物才炸，打地面没反应）
 *
 * 弹药还是那颗狙击枪子弹（tacz 自己扣，这里不碰）。
 * 爆炸不破坏地形，只对周围活体造成 AOE 真伤，不打射手自己和射手的九尾。
 */
public final class ExplosiveAmmo {

    private static boolean tried;
    private static boolean ok;

    private static Method mGetHurtEntity;
    private static Method mGetAttacker;
    private static Method mGetBullet;

    private static Method mGetBlockLevel;
    private static Method mGetHitResult;
    private static Method mGetAmmo;

    private ExplosiveAmmo() {}

    /** tacz 命中事件是否接上了（自检用） */
    public static boolean eventReady() {
        return ok;
    }

    public static void init() {
        if (tried) {
            return;
        }
        tried = true;
        // 弓 / 弩：原版箭的命中事件（不依赖 tacz，tacz 没装也照炸）
        try {
            MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false,
                    net.minecraftforge.event.entity.ProjectileImpactEvent.class,
                    (net.minecraftforge.event.entity.ProjectileImpactEvent e) -> onArrowHit(
                            e.getProjectile(), e.getRayTraceResult().getLocation()));
            com.mojang.logging.LogUtils.getLogger().info("[爆炸弹药] 已接上原版箭弩命中事件（弓 / 弩）");
        } catch (Throwable t) {
            com.mojang.logging.LogUtils.getLogger().info("[爆炸弹药] 弓弩命中事件没接上（{}）", t.toString());
        }
        try {
            Class<?> post = Class.forName("com.tacz.guns.api.event.common.EntityHurtByGunEvent$Post");
            Class<?> base = Class.forName("com.tacz.guns.api.event.common.EntityHurtByGunEvent");
            mGetHurtEntity = base.getMethod("getHurtEntity");
            mGetAttacker = base.getMethod("getAttacker");
            mGetBullet = base.getMethod("getBullet");
            MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, (Class) post,
                    (Consumer) ExplosiveAmmo::onPost);

            Class<?> blockEvt = Class.forName("com.tacz.guns.api.event.server.AmmoHitBlockEvent");
            mGetBlockLevel = blockEvt.getMethod("getLevel");
            mGetHitResult = blockEvt.getMethod("getHitResult");
            mGetAmmo = blockEvt.getMethod("getAmmo");
            MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, (Class) blockEvt,
                    (Consumer) ExplosiveAmmo::onHitBlock);

            ok = true;
            com.mojang.logging.LogUtils.getLogger().info("[爆炸弹药] 已接上 tacz 命中事件（生物 + 方块）");
        } catch (Throwable t) {
            ok = false;
            com.mojang.logging.LogUtils.getLogger().info("[爆炸弹药] 没接上 tacz（{}），附魔只会是摆设", t.toString());
        }
    }

    /** 玩家手上（主手优先、再副手）那把枪是不是带爆炸弹药的狙击枪 / 手枪 */
    public static boolean hasExplosive(Player player) {
        ItemStack gun = gunOf(player);
        return !gun.isEmpty()
                && EnchantmentHelper.getItemEnchantmentLevel(
                com.ziyete.jiuwei.JiuweiMod.EXPLOSIVE_AMMO.get(), gun) > 0
                && com.ziyete.jiuwei.enchant.ExplosiveAmmoEnchantment.isExplosiveGun(gun);
    }

    /** 手上这把带爆炸弹药的枪；没有就返回 EMPTY */
    private static ItemStack explosiveGunOf(Player player) {
        ItemStack gun = gunOf(player);
        if (gun.isEmpty()) {
            return ItemStack.EMPTY;
        }
        if (EnchantmentHelper.getItemEnchantmentLevel(
                com.ziyete.jiuwei.JiuweiMod.EXPLOSIVE_AMMO.get(), gun) <= 0) {
            return ItemStack.EMPTY;
        }
        return com.ziyete.jiuwei.enchant.ExplosiveAmmoEnchantment.isExplosiveGun(gun)
                ? gun : ItemStack.EMPTY;
    }

    /** 爆炸半径：狙击枪和手枪统一 6.0 格（直径 12 格；原狙击 3.5、手枪 2.5） */
    public static final float RADIUS = 6.0F;

    /** 满伤圈：落点 3.5 格以内都吃 100% 伤害（原来是正中就开始衰减） */
    public static final float FULL_RADIUS = 3.5F;

    /** 外圈保底：最边缘仍有 70% 伤害（原来是 50%） */
    public static final float EDGE_FALLOFF = 0.70F;

    /** 伤害基数：不分枪、不分打人还是打地面，统一 12 */
    public static final float BASE_DAMAGE = 12.0F;

    /** 衰减曲线：满伤圈内 100%，满伤圈→半径边缘线性降到 70% */
    private static float falloffAt(double distance) {
        if (distance <= FULL_RADIUS) {
            return 1.0F;
        }
        float span = RADIUS - FULL_RADIUS;
        float t = (float) ((distance - FULL_RADIUS) / span);
        if (t >= 1.0F) {
            return EDGE_FALLOFF;
        }
        return 1.0F - (1.0F - EDGE_FALLOFF) * t;
    }

    private static ItemStack gunOf(Player player) {
        ItemStack main = player.getMainHandItem();
        if (com.ziyete.jiuwei.item.TaczShop.gunIdOf(main) != null) {
            return main;
        }
        ItemStack off = player.getOffhandItem();
        if (com.ziyete.jiuwei.item.TaczShop.gunIdOf(off) != null) {
            return off;
        }
        return ItemStack.EMPTY;
    }

    /** 玩家手上（主手优先、再副手）那把带爆炸弹药的弓 / 弩 */
    private static ItemStack explosiveBowOf(Player player) {
        if (isExplosiveBow(player.getMainHandItem())) {
            return player.getMainHandItem();
        }
        if (isExplosiveBow(player.getOffhandItem())) {
            return player.getOffhandItem();
        }
        return ItemStack.EMPTY;
    }

    private static boolean isExplosiveBow(ItemStack stack) {
        return com.ziyete.jiuwei.enchant.ExplosiveAmmoEnchantment.isBow(stack)
                && EnchantmentHelper.getItemEnchantmentLevel(
                com.ziyete.jiuwei.JiuweiMod.EXPLOSIVE_AMMO.get(), stack) > 0;
    }

    /** 同一发箭只炸一次（Forge 的命中事件可能对同一支箭触发多次） */
    private static final java.util.Set<java.util.UUID> ARROW_BOOMED =
            java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<>());

    /** 箭 / 弩箭命中落点：射手手上拿着带爆炸弹药的弓或弩才炸 */
    public static void onArrowHit(Projectile projectile, Vec3 pos) {
        try {
            if (projectile == null || pos == null) {
                return;
            }
            if (!(projectile.getOwner() instanceof ServerPlayer player)) {
                return;
            }
            if (!(player.level() instanceof ServerLevel level)) {
                return;
            }
            if (explosiveBowOf(player).isEmpty()) {
                return;
            }
            if (!ARROW_BOOMED.add(projectile.getUUID())) {
                return;
            }
            if (ARROW_BOOMED.size() > 512) {
                ARROW_BOOMED.clear();
            }
            boomAt(level, player, pos.x, pos.y, pos.z);
        } catch (Throwable ignored) {
        }
    }

    private static ServerPlayer shooterOf(Object event) {
        // 优先从子弹实体拿主人（tacz 的子弹是弹道实体，主人一定在）
        try {
            Object bullet = mGetBullet.invoke(event);
            if (bullet instanceof Projectile projectile && projectile.getOwner() instanceof ServerPlayer owner) {
                return owner;
            }
        } catch (Throwable ignored) {
        }
        try {
            Object attacker = mGetAttacker.invoke(event);
            if (attacker instanceof ServerPlayer player) {
                return player;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** 打中生物：在被打的那只身上炸 */
    private static void onPost(Object event) {
        if (!ok) {
            return;
        }
        try {
            Object hurt = mGetHurtEntity.invoke(event);
            if (!(hurt instanceof LivingEntity victim) || victim.level().isClientSide()) {
                return;
            }
            if (!(victim.level() instanceof ServerLevel serverLevel)) {
                return;
            }
            ServerPlayer player = shooterOf(event);
            ItemStack gun = player == null ? ItemStack.EMPTY : explosiveGunOf(player);
            if (gun.isEmpty() || !minigunBoomAllowed(player, gun)) {
                return;
            }
            boomAt(serverLevel, player,
                    victim.getX(), victim.getY() + victim.getBbHeight() * 0.5D, victim.getZ());
        } catch (Throwable ignored) {
        }
    }

    /** 打中地面 / 方块：在弹着点炸 */
    private static void onHitBlock(Object event) {
        if (!ok) {
            return;
        }
        try {
            Object levelObj = mGetBlockLevel.invoke(event);
            if (!(levelObj instanceof ServerLevel serverLevel)) {
                return;
            }
            Object ammoObj = mGetAmmo.invoke(event);
            if (!(ammoObj instanceof Projectile projectile)
                    || !(projectile.getOwner() instanceof ServerPlayer player)) {
                return;
            }
            ItemStack gun = explosiveGunOf(player);
            if (gun.isEmpty() || !minigunBoomAllowed(player, gun)) {
                return;
            }
            Object hitObj = mGetHitResult.invoke(event);
            if (!(hitObj instanceof BlockHitResult hit)) {
                return;
            }
            Vec3 p = hit.getLocation();
            boomAt(serverLevel, player, p.x, p.y, p.z);
        } catch (Throwable ignored) {
        }
    }

    /**
     * 弹着点炸一发：不破坏方块，AOE 真伤，射手和其九尾免疫。
     * 半径 6.0 的球形判定，垂直下探 5 格、上挑 6 格；伤害固定 12 起，外圈保底 70%。
     */
    /** 加特林爆点冷却：1200 发/分（每秒 20 发）不能一发一炸，压到每 5 tick 最多一炸 */
    private static final int MG_BOOM_INTERVAL = 5;

    private static final java.util.Map<java.util.UUID, Long> MG_LAST_BOOM =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** 加特林限流；别的枪直接放行 */
    private static boolean minigunBoomAllowed(ServerPlayer shooter, ItemStack gun) {
        if (!com.ziyete.jiuwei.enchant.ExplosiveAmmoEnchantment.isMinigun(gun)) {
            return true;
        }
        long now = shooter.level().getGameTime();
        Long last = MG_LAST_BOOM.get(shooter.getUUID());
        if (last != null && now - last < MG_BOOM_INTERVAL) {
            return false;
        }
        MG_LAST_BOOM.put(shooter.getUUID(), now);
        return true;
    }

    /** 落点炸一发 */
    private static void boomAt(ServerLevel level, ServerPlayer shooter, double x, double y, double z) {
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, x, y, z, 1, 0.0D, 0.0D, 0.0D, 0.0D);
        level.sendParticles(ParticleTypes.EXPLOSION, x, y, z, 3, 0.6D, 0.4D, 0.6D, 0.0D);
        level.sendParticles(ParticleTypes.LAVA, x, y, z, 8, 0.5D, 0.5D, 0.5D, 0.2D);
        level.playSound(null, net.minecraft.core.BlockPos.containing(x, y, z), SoundEvents.GENERIC_EXPLODE,
                SoundSource.PLAYERS, 1.1F, 0.75F);

        DamageSource source = shooter.damageSources().explosion(null, shooter);
        AABB box = new AABB(x - RADIUS, y - (RADIUS - 1.0D), z - RADIUS,
                x + RADIUS, y + RADIUS, z + RADIUS);
        for (LivingEntity nearby : level.getEntitiesOfClass(LivingEntity.class, box)) {
            if (nearby == shooter || nearby.isDeadOrDying()) {
                continue;
            }
            if (com.ziyete.jiuwei.link.Squad.isFriendly(shooter, nearby)) {
                continue;   // 0.6.55：自己、队友、自家的九尾与霜风狼都不吃自家榴弹
            }
            double d = nearby.distanceToSqr(x, y, z);
            if (d > (double) RADIUS * RADIUS) {
                continue;
            }
            com.ziyete.jiuwei.link.TrueDamage.force(nearby,
                    BASE_DAMAGE * falloffAt(Math.sqrt(d)), source);
        }
        shooter.displayClientMessage(net.minecraft.network.chat.Component
                .literal("爆炸弹药 · 榴弹命中")
                .withStyle(net.minecraft.ChatFormatting.GOLD), true);
    }
}
