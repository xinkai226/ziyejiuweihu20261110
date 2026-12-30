package com.ziyete.jiuwei.event;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.link.CompanionGuard;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 伙伴免伤（0.6.56）：九尾 / 霜风狼 / 霜狼群只吃"对面玩家那一侧"的伤害。
 *
 * 三道一起拦（和队伍友伤同一套写法），因为枪械、爆炸、自研技能可能绕过某一道：
 *   LivingAttackEvent → LivingHurtEvent → LivingDamageEvent
 * 全排在 HIGHEST，比护甲板/伤害重写都早，挨打的动画、音效、击退也一起没有。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class CompanionGuardEvents {

    private CompanionGuardEvents() {}

    private static final org.slf4j.Logger LOG = com.mojang.logging.LogUtils.getLogger();
    /** 免伤日志节流：按"伤害类型 + 攻击实体"分桶，每桶 1 秒一条，既不被围殴刷爆也不会把不同来源挤掉 */
    private static final java.util.Map<String, Long> LOG_AT = new java.util.concurrent.ConcurrentHashMap<>();

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLivingAttack(LivingAttackEvent event) {
        if (event.getEntity().level().isClientSide()) {
            return;
        }
        if (blocked(event.getEntity(), event.getSource())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLivingHurt(LivingHurtEvent event) {
        if (event.getEntity().level().isClientSide()) {
            return;
        }
        if (blocked(event.getEntity(), event.getSource())) {
            event.setAmount(0.0F);
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLivingDamage(LivingDamageEvent event) {
        if (event.getEntity().level().isClientSide()) {
            return;
        }
        if (blocked(event.getEntity(), event.getSource())) {
            event.setAmount(0.0F);
            event.setCanceled(true);
        }
    }

    /**
     * 死亡日志：以前只记"死了/归位"，问"咋死了"查不到。
     * 现在伙伴一死就打一行死因 + 最后一击 + 造成者。
     */
    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        Player owner = CompanionGuard.companionOwner(event.getEntity());
        if (owner == null) {
            return;
        }
        DamageSource src = event.getSource();
        LOG.info("[死亡] 伙伴={} 主人={} 死因={} 造成者={} 直接源={}",
                event.getEntity().getName().getString(),
                owner.getName().getString(),
                src == null ? "null" : src.getMsgId(),
                typeOf(src == null ? null : src.getEntity()),
                typeOf(src == null ? null : src.getDirectEntity()));
    }

    private static String typeOf(Entity e) {
        return e == null ? "null" : e.getType().toShortString();
    }

    /** 是"自家/他家伙伴"且这一发不是对面玩家打的 → 拦 */
    private static boolean blocked(Entity victim, DamageSource source) {
        // 0.6.58：/kill（generic_kill）和掉虚空是管理员/系统的强制抹除，免伤不许拦，
        // 否则 op 想清掉一只伙伴都清不掉（实测 /kill 被拦成"对象免疫"）
        if (source != null && (source.is(net.minecraft.world.damagesource.DamageTypes.GENERIC_KILL)
                || source.is(net.minecraft.world.damagesource.DamageTypes.FELL_OUT_OF_WORLD))) {
            return false;
        }
        Player owner = CompanionGuard.companionOwner(victim);
        if (owner == null) {
            return false;
        }
        Entity attacker = source == null ? null : source.getEntity();
        String kind = source == null ? "null" : source.getMsgId();
        if (CompanionGuard.isPvpSource(owner, source)) {
            // 只有虚空是特意放行的（不放行伙伴会永远卡在虚空里），单独留个点方便排查
            if (source != null && source.is(net.minecraft.world.damagesource.DamageTypes.FELL_OUT_OF_WORLD)) {
                log("虚空放行", "伙伴=" + victim.getName().getString() + " 主人=" + owner.getName().getString() + " → 放行");
            }
            return false;
        }
        log(kind + "|" + typeOf(attacker),
                "伙伴=" + victim.getName().getString()
                        + " 主人=" + owner.getName().getString()
                        + " 类型=" + kind
                        + " 攻击实体=" + typeOf(attacker) + " → 已拦下");
        return true;
    }

    private static void log(String key, String line) {
        long now = System.currentTimeMillis();
        Long prev = LOG_AT.get(key);
        if (prev == null || now - prev > 1000L) {
            LOG_AT.put(key, now);
            LOG.info("[伙伴免伤] {}", line);
        }
    }
}
