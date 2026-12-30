package com.ziyete.jiuwei.compat;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 把连杀模组的伤害按"目标是谁"分两个池子结算。
 *
 * <p>它的伤害源结构是固定的：{@code DamageSource(holder, DirectEntity = 连杀载具/弹体, Entity = 发起连杀的玩家)}，
 * 所以判断"这一下是不是连杀打的"只看 DirectEntity 的类包名（{@code net.killstreakcod.*}），
 * 不依赖任何具体类名，它换版本改了类名也照样命中。
 *
 * <ul>
 *   <li>目标是自己/别的玩家 → 玩家池：乘 {@code playerDamage}（默认 1.0，等于不放宽也不收紧）；</li>
 *   <li>目标是怪物/动物/其它生物 → 怪物池：乘 {@code mobDamage}，开关 {@code mobKill=true} 时按当前血量
 *       加护甲余量直接给到必死数值（应付后期超标血的怪）。</li>
 * </ul>
 *
 * <p>两个倍数都在 {@code config/jiuwei-ks-power.txt}，改完重进世界生效；
 * 连杀没装时这里什么都不做（类名匹配不上）。
 */
@Mod.EventBusSubscriber(modid = com.ziyete.jiuwei.JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class KillstreakPoolRouting {

    private static final String KS_PACKAGE = "net.killstreakcod.";

    /** 护甲 + 附魔最多吃掉八成，留 20 倍余量足够必杀；上限防止写坏。 */
    private static final float KILL_HEAD_ROOM = 20.0F;
    private static final float MAX_AMOUNT = 1.0E6F;

    /** 诊断日志节流：同一时刻 500ms 内只打一条，避免一堆爆炸刷屏。 */
    private static long lastLog;

    private KillstreakPoolRouting() {}

    /** 必须跑在所有"吃伤害"的逻辑之前：九尾的护甲板在 JiuweiCombatEvents.onPlayerHurtEarly
     *  （NORMAL）里就 absorb 掉了，如果这里用 LOWEST，板子已经被扣完才轮到我们取消，
     *  结果是血不掉、护甲照掉。改成 HIGHEST 先取消，后面的护甲板/盔甲耐久都不会执行。 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLivingHurt(LivingHurtEvent event) {
        try {
            LivingEntity target = event.getEntity();
            if (target == null || target.level().isClientSide()) {
                return;
            }
            float amount = event.getAmount();
            if (amount <= 0.0F) {
                return;
            }
            if (!fromKillstreak(event.getSource())) {
                return;
            }
            // 己方免伤：连杀不能伤到发起者自己、同队玩家，以及归属他的宠物/九尾。
            // 默认关闭自伤；config/jiuwei-ks-power.txt 里 selfDamage=true 可恢复原样。
            if (!KillstreakPowerKnobs.selfDamageAllowed() && friendly(target, event.getSource())) {
                logHit(target, event.getSource(), true);
                event.setAmount(0.0F);
                if (event.isCancelable()) {
                    event.setCanceled(true);
                }
                return;
            }
            logHit(target, event.getSource(), false);
            if (target instanceof Player) {
                float factor = KillstreakPowerKnobs.playerPoolFactor();
                if (factor == 1.0F) {
                    return;
                }
                event.setAmount(cap(amount * factor));
                return;
            }
            float scaled = amount * KillstreakPowerKnobs.mobPoolFactor();
            if (KillstreakPowerKnobs.mobInstakill()) {
                float need = (target.getHealth() + target.getAbsorptionAmount() + 1.0F) * KILL_HEAD_ROOM;
                if (scaled < need) {
                    scaled = need;
                }
            }
            if (scaled != amount) {
                event.setAmount(cap(scaled));
            }
        } catch (Throwable ignored) {
        }
    }

    /** 这一下是不是打在"自己人"身上：自己、同队玩家、归属发起者的宠物/召唤物（含九尾）。
     *  连杀的载具/无人机常借 TACZ 弹体开火，所以先把弹体解到它的 owner 再判。 */
    private static boolean friendly(LivingEntity target, DamageSource source) {
        Entity attacker = resolveAttacker(source);
        if (attacker instanceof Player p) {
            if (target == p) {
                return true;
            }
            if (target instanceof Player tp) {
                return tp.isAlliedTo(p);
            }
            return target instanceof OwnableEntity own && own.getOwner() == p;
        }
        // 攻击者不是玩家（连杀载具/无人机/弹体，或根本取不到归属）：
        // 玩家这一侧一律免伤——自己、队友、以及任何玩家的宠物都不吃连杀伤害。
        return target instanceof Player
                || (target instanceof OwnableEntity own && own.getOwner() instanceof Player);
    }

    /** 记录一次连杀伤害的归因，方便排查"为什么还能打到玩家"。 */
    private static void logHit(LivingEntity target, DamageSource s, boolean immune) {
        long now = System.currentTimeMillis();
        if (now - lastLog < 500L) {
            return;
        }
        lastLog = now;
        Entity direct = s.getDirectEntity();
        Entity holder = s.getEntity();
        com.mojang.logging.LogUtils.getLogger().info(
                "[连杀伤害] 目标={}({}) 类型={} 直接={} 持有={} 结果={}",
                target.getName().getString(), target.getClass().getSimpleName(), s.getMsgId(),
                direct == null ? "null" : direct.getClass().getName(),
                holder == null ? "null" : holder.getClass().getName(),
                immune ? "免疫" : "放行");
    }

    /** 把伤害源解成"真正的发起者"：弹体取 owner，取不到就按原实体。 */
    private static Entity resolveAttacker(DamageSource source) {
        Entity e = source.getEntity();
        Entity projectileOwner = projectileOwner(e);
        if (projectileOwner != null) {
            return projectileOwner;
        }
        if (e != null) {
            return e;
        }
        return projectileOwner(source.getDirectEntity());
    }

    private static Entity projectileOwner(Entity e) {
        if (e instanceof Projectile pr) {
            Entity o = pr.getOwner();
            if (o != null) {
                return o;
            }
        }
        return null;
    }

    private static boolean fromKillstreak(DamageSource source) {
        if (source == null) {
            return false;
        }
        Entity direct = source.getDirectEntity();
        Entity holder = source.getEntity();
        if (isKillstreak(direct) || isKillstreak(holder)) {
            return true;
        }
        // 连杀载具借 TACZ 弹体开枪：弹体的 owner 是 killstreakcod 的直升机/战术单位
        return isKillstreak(projectileOwner(direct)) || isKillstreak(projectileOwner(holder));
    }

    private static boolean isKillstreak(Entity e) {
        if (e == null) {
            return false;
        }
        String n = e.getClass().getName();
        return n.startsWith(KS_PACKAGE);
    }

    private static float cap(float f) {
        if (Float.isNaN(f) || f <= 0.0F) {
            return 0.0F;
        }
        return f > MAX_AMOUNT ? MAX_AMOUNT : f;
    }
}