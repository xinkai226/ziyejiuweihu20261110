package com.ziyete.jiuwei.event;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.link.Squad;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 队伍白名单：自己人打自己人一律没有伤害。
 *
 * 认"主人"这一层：玩家打玩家、玩家宠物打玩家、九尾打人、爆炸/子弹擦到，
 * 都算；怪物打玩家（攻击方没有主人）不受影响。
 *
 * 拦两道：
 * - LivingAttackEvent：最早的一道，命中判定阶段就取消，连挨打的动画/音效/击退都没有；
 * - LivingHurtEvent：兜底，防止有模组绕过 attack 直接 hurt（比如自定义枪械/爆炸）。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class SquadEvents {

    private SquadEvents() {}

    private static final org.slf4j.Logger LOG = com.mojang.logging.LogUtils.getLogger();

    /** 自检日志节流（2 秒最多一条，别把日志刷爆） */
    private static long lastAudit;
    /** 枪械自检日志节流 */
    private static long lastGunLog;

    // ===== tacz 枪械：命中前的最后一道 =====
    private static boolean gunHookTried;
    private static boolean gunHookReady;
    private static java.lang.reflect.Method mGetHurtEntity;
    private static java.lang.reflect.Method mGetAttacker;
    private static java.lang.reflect.Method mSetBaseAmount;
    private static java.lang.reflect.Method mGetBaseAmount;
    /** Event#setCanceled：tacz 的 Pre 是 Cancelable，post() 返回 true 时子弹直接 return */
    private static java.lang.reflect.Method mSetCanceled;

    /**
     * 接 tacz 的 {@code EntityHurtByGunEvent.Pre}：这一发在真正 hurt 之前就把"基础伤害"归零。
     *
     * 光靠 LivingAttackEvent / LivingHurtEvent 拦，在有些情况下会漏（子弹的伤害分
     * 穿甲 / 非穿甲两段，还有枪械模组自己的增伤）；这里直接把 tacz 自己的基础伤害
     * 设成 0，后面两段伤害都变 0，队友和队友的九尾都不会掉血。
     */
    public static void initGunHook() {
        if (gunHookTried) {
            return;
        }
        gunHookTried = true;
        try {
            Class<?> pre = Class.forName("com.tacz.guns.api.event.common.EntityHurtByGunEvent$Pre");
            Class<?> base = Class.forName("com.tacz.guns.api.event.common.EntityHurtByGunEvent");
            mGetHurtEntity = base.getMethod("getHurtEntity");
            mGetAttacker = base.getMethod("getAttacker");
            mSetBaseAmount = pre.getMethod("setBaseAmount", float.class);
            mGetBaseAmount = pre.getMethod("getBaseAmount");
            mSetCanceled = Class.forName("net.minecraftforge.eventbus.api.Event")
                    .getMethod("setCanceled", boolean.class);
            net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(
                    net.minecraftforge.eventbus.api.EventPriority.HIGHEST, false,
                    (Class) pre, (java.util.function.Consumer) SquadEvents::onGunPre);
            gunHookReady = true;
            com.mojang.logging.LogUtils.getLogger().info("[队伍] 已接上 tacz 枪械命中事件（打自己人伤害归零）");
        } catch (Throwable t) {
            gunHookReady = false;
            com.mojang.logging.LogUtils.getLogger().info("[队伍] 没接上 tacz 枪械事件（{}），只靠 hurt 事件兜底", t.toString());
        }
    }

    private static void onGunPre(Object event) {
        if (!gunHookReady) {
            return;
        }
        try {
            Object hurt = mGetHurtEntity.invoke(event);
            Object shooter = mGetAttacker.invoke(event);
            if (!(hurt instanceof Entity victim) || !(shooter instanceof Entity attacker)) {
                return;
            }
            if (victim.level().isClientSide()) {
                return;
            }
            float base = 0.0F;
            try {
                base = ((Number) mGetBaseAmount.invoke(event)).floatValue();
            } catch (Throwable ignored) {
            }
            boolean blocked = friendly(victim, attacker);
            if (blocked) {
                // 光把基础伤害设 0 不够：tacz 命中后还会补"点燃 + 爆炸 + 击退"，
                // 而且两段伤害（穿甲/非穿甲）分开 hurt，0 值仍可能触发别的加成。
                // 正确做法：Pre 是可取消事件，取消了子弹当场 return，什么都不发生。
                mSetBaseAmount.invoke(event, 0.0F);
                mSetCanceled.invoke(event, true);
                // 之前打中的子弹留下的火也算自己人打的：顺手灭掉，不然还会掉几滴血
                if (victim instanceof net.minecraft.world.entity.LivingEntity le) {
                    le.clearFire();
                }
            }
            gunAudit(victim, attacker, base, blocked);
        } catch (Throwable ignored) {
        }
    }

    /**
     * 枪械自检：同队/主人的枪打到自己人时记一条，能看到"归零了没有、基础伤害多少、谁开的枪"。
     * 只要受害者是玩家或九尾就记，0.6 秒最多一条，正常打怪不会进这条。
     */
    private static void gunAudit(Entity victim, Entity attacker, float base, boolean blocked) {
        try {
            if (!(victim instanceof Player) && !(victim instanceof com.ziyete.jiuwei.entity.JiuweiFoxEntity)) {
                return;
            }
            long now = System.currentTimeMillis();
            if (now - lastGunLog < 600L) {
                return;
            }
            Player shooter = Squad.owningPlayer(attacker);
            lastGunLog = now;
            if (shooter == null) {
                // 连开枪的人都追不到（自定义枪械 / 子弹 owner 是空的）：也记，别静默
                LOG.info("[枪械自检] 受害={}({}) 开枪=null 攻击实体={} 基础伤害={} 自己人={}",
                        victim.getClass().getSimpleName(), victim.getName().getString(),
                        attacker.getClass().getSimpleName(), base, blocked);
                return;
            }
            Player victimOwner = Squad.owningPlayer(victim);
            boolean same = victimOwner != null && Squad.sameSquad(victimOwner, shooter);
            LOG.info("[枪械自检] 受害={}({}) 开枪={} 基础伤害={} 自己人={} → {}",
                    victim.getClass().getSimpleName(), victim.getName().getString(),
                    shooter.getName().getString(), base, same,
                    blocked ? "已归零" : "没拦（不同队）");
        } catch (Throwable ignored) {
        }
    }

    /** 登录瞬间补一条队伍状态，别等下一轮定时同步，避免刚进来左下角是空的 */
    @SubscribeEvent
    public static void onLogin(net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof net.minecraft.server.level.ServerPlayer sp && sp.getServer() != null) {
            com.ziyete.jiuwei.link.SquadTeams.sync(sp);
            com.ziyete.jiuwei.link.SquadTeams.syncAll(sp.getServer());
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onLivingAttack(LivingAttackEvent event) {
        if (event.getEntity().level().isClientSide()) {
            return;
        }
        Entity attacker = resolve(event.getSource().getEntity(), event.getSource().getDirectEntity());
        if (friendly(event.getEntity(), attacker)) {
            event.setCanceled(true);
            return;
        }
        audit(event.getEntity(), attacker, event.getSource(), false);
    }

    /**
     * 第一道，比护甲板更早：护甲板（JiuweiCombatEvents.onPlayerHurtEarly）在 LivingHurtEvent
     * 的默认优先级就开始扣点，而我们原来的拦法排在 LOWEST —— 结果是友军伤害虽然"血量没掉"，
     * 护甲板却先被啃掉一截。这条放在 HIGHEST，保证友军那一发连护甲板都碰不到。
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLivingHurtFirst(LivingHurtEvent event) {
        if (event.getEntity().level().isClientSide()) {
            return;
        }
        Entity attacker = resolve(event.getSource().getEntity(), event.getSource().getDirectEntity());
        if (friendly(event.getEntity(), attacker)) {
            event.setAmount(0.0F);
            event.setCanceled(true);
            return;
        }
        audit(event.getEntity(), attacker, event.getSource(), false);
    }

    /**
     * 自检：队内没拦下来的一发记进日志（现在不再过滤来源，宁可多记也别漏记）。
     * 只对"人在队里"的受害者和"主人是玩家的九尾"记，免得普通怪打人把日志刷满。
     */
    private static void audit(Entity victim, Entity attacker, net.minecraft.world.damagesource.DamageSource source,
                              boolean blocked) {
        try {
            if (blocked) {
                return;
            }
            Player victimOwner = Squad.owningPlayer(victim);
            if (victimOwner == null) {
                return;
            }
            boolean isFox = victim instanceof com.ziyete.jiuwei.entity.JiuweiFoxEntity;
            if (!isFox && !(victim instanceof Player)) {
                return;
            }
            if (!isFox && victim.getTeam() == null) {
                return;
            }
            net.minecraft.world.scores.Team vt = victimOwner.getTeam();
            if (vt == null || !vt.getName().startsWith("jw_")) {
                return;
            }
            Player srcOwner = attacker == null ? null : Squad.owningPlayer(attacker);
            boolean same = srcOwner != null && Squad.sameSquad(victimOwner, srcOwner);
            // 只有"普通怪的物理伤害"算正常挨打，不记；其余（追不到主人的子弹、模组自定义伤害）一律记
            boolean plainMob = attacker instanceof net.minecraft.world.entity.Mob && srcOwner == null;
            if (plainMob && !same) {
                return;
            }
            long now = System.currentTimeMillis();
            if (now - lastAudit < 1200L) {
                return;
            }
            lastAudit = now;
            LOG.info(
                    "[队伍自检] 没拦住：受害={}({}) 队={} 受害主={} 类型={} 主源={} 直接源={} 攻击主={} 同一队={} 怪物={}",
                    victim.getClass().getSimpleName(),
                    isFox ? "九尾" : victim.getName().getString(),
                    vt.getName(),
                    victimOwner.getName().getString(),
                    source.getMsgId(),
                    attacker == null ? "null" : attacker.getClass().getSimpleName(),
                    source.getDirectEntity() == null ? "null" : source.getDirectEntity().getClass().getSimpleName(),
                    srcOwner == null ? "null" : srcOwner.getName().getString(),
                    same, plainMob);
        } catch (Throwable ignored) {
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onLivingHurt(LivingHurtEvent event) {
        if (event.getEntity().level().isClientSide()) {
            return;
        }
        if (friendly(event.getEntity(), resolve(event.getSource().getEntity(),
                event.getSource().getDirectEntity()))) {
            event.setAmount(0.0F);
            event.setCanceled(true);
        }
    }

    /**
     * 第三道兜底：LivingDamageEvent 是护甲结算完之后、真正扣血之前的最后一步。
     * 有些模组（枪械/爆炸/自研技能）绕到这一步才给伤害，只在 attack/hurt 拦会漏。
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onLivingDamage(net.minecraftforge.event.entity.living.LivingDamageEvent event) {
        if (event.getEntity().level().isClientSide()) {
            return;
        }
        if (friendly(event.getEntity(), resolve(event.getSource().getEntity(),
                event.getSource().getDirectEntity()))) {
            event.setAmount(0.0F);
            event.setCanceled(true);
        }
    }

    private static Entity resolve(Entity main, Entity direct) {
        return main != null ? main : direct;
    }

    /** 挨打的和打人的是不是一伙的 */
    private static boolean friendly(Entity victim, Entity attacker) {
        if (victim == null || attacker == null) {
            return false;
        }
        Player victimOwner = Squad.owningPlayer(victim);
        Player srcOwner = Squad.owningPlayer(attacker);
        if (victimOwner == null || srcOwner == null) {
            return false;
        }
        boolean same = victimOwner == srcOwner || Squad.sameSquad(victimOwner, srcOwner);
        if (!same) {
            return false;
        }
        // 玩家身上的"自己打自己"照旧放行（那是自己作死，跟队伍无关）；
        // 九尾不管是谁打的都要挡：未链接无敌，链接态也不该被队友/自己的枪打掉血
        if (victim instanceof Player && victimOwner == srcOwner) {
            return false;
        }
        return true;
    }
}
