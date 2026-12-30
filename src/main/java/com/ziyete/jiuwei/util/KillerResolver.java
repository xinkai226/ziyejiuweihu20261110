package com.ziyete.jiuwei.util;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.projectile.Projectile;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 从一次伤害里挖出"真正扣扳机的那个人"。
 *
 * 原版判定 {@code source.getEntity() instanceof Player} 只对近战成立：
 * 枪械（tacz 的子弹）、弓弩（箭）、投掷物都会把伤害挂在弹道实体上，
 * 死亡事件里 getEntity() 拿到的是那颗子弹，不是玩家 —— 于是任务计数、
 * 击杀赏金、命中经济这些全部漏掉。这里顺着 owner 往上爬：
 *
 * 1. 直接就是玩家
 * 2. Projectile#getOwner（箭、冰锥、多数模组弹道）
 * 3. OwnableEntity#getOwner（可驯服生物之类）
 * 4. 反射 getOwner / getShooter / getOwnerPlayer / getThrower / getGunner
 *    —— tacz 的 EntityKineticBullet 及各种枪械模组的弹道都在这条兜底路径上
 *
 * 每一层都防了环（最多爬 8 层），方法按 Class 缓存，热路径不重复查找。
 */
public final class KillerResolver {

    private KillerResolver() {}

    private static final int MAX_DEPTH = 8;

    /** 弹道实体上常见的"谁发射的"方法名，按顺序试 */
    private static final String[] OWNER_METHODS = {
            "getOwner", "getShooter", "getOwnerPlayer", "getThrower", "getGunner", "getSourceEntity"
    };

    /** Class -> 可用的取主人方法（没有就是 NONE 占位） */
    private static final Map<Class<?>, Object> METHOD_CACHE = new ConcurrentHashMap<>();
    private static final Object NONE = new Object();

    /** 伤害源里找出玩家射手；找不到返回 null（环境伤害、怪物近战、无主爆炸等） */
    public static ServerPlayer playerOf(DamageSource source) {
        if (source == null) {
            return null;
        }
        ServerPlayer first = unwrap(source.getEntity(), 0);
        if (first != null) {
            return first;
        }
        // 子弹已经消失 / 伤害只记了 directEntity 的情况
        return unwrap(source.getDirectEntity(), 0);
    }

    private static ServerPlayer unwrap(Entity entity, int depth) {
        if (entity == null || depth > MAX_DEPTH) {
            return null;
        }
        if (entity instanceof ServerPlayer player) {
            return player;
        }
        if (entity instanceof Projectile projectile) {
            ServerPlayer viaProjectile = unwrap(projectile.getOwner(), depth + 1);
            if (viaProjectile != null) {
                return viaProjectile;
            }
        }
        if (entity instanceof OwnableEntity ownable) {
            ServerPlayer viaOwnable = unwrap(ownable.getOwner(), depth + 1);
            if (viaOwnable != null) {
                return viaOwnable;
            }
        }
        ServerPlayer viaReflect = unwrap(reflectOwner(entity), depth + 1);
        if (viaReflect != null) {
            return viaReflect;
        }
        // 多重包装（子弹外面再套一个"伤害载体"实体）
        Entity inner = entity.getVehicle();
        if (inner != null && inner != entity) {
            return unwrap(inner, depth + 1);
        }
        return null;
    }

    /** 反射取弹道实体的主人；拿不到返回 null */
    private static Entity reflectOwner(Entity entity) {
        Object cached = METHOD_CACHE.computeIfAbsent(entity.getClass(), KillerResolver::findOwnerMethod);
        if (cached == NONE) {
            return null;
        }
        try {
            Object owner = ((Method) cached).invoke(entity);
            return owner instanceof Entity e ? e : null;
        } catch (Throwable t) {
            // 方法签名对不上 / 模组换了实现：记下来别再试
            METHOD_CACHE.put(entity.getClass(), NONE);
            return null;
        }
    }

    private static Object findOwnerMethod(Class<?> type) {
        for (String name : OWNER_METHODS) {
            try {
                Method m = type.getMethod(name);
                if (Entity.class.isAssignableFrom(m.getReturnType())) {
                    m.setAccessible(true);
                    return m;
                }
            } catch (Throwable ignored) {
                // 试下一个
            }
        }
        return NONE;
    }

    /** 自检用：这个类有没有可用的取主人方法 */
    public static String describe(Entity entity) {
        if (entity == null) {
            return "null";
        }
        Object m = METHOD_CACHE.computeIfAbsent(entity.getClass(), KillerResolver::findOwnerMethod);
        return entity.getClass().getSimpleName() + (m == NONE ? "（无 getOwner）" : ("#" + ((Method) m).getName()));
    }

    /** 自检用：清掉方法缓存（换模组版本后重查） */
    public static void resetCache() {
        METHOD_CACHE.clear();
    }
}
