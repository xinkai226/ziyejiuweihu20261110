package com.ziyete.jiuwei.link;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * 真伤通道：专门对付"机制怪"（override hurt 直接 return false / 长期无敌 / 压根不是活体实体的怪）。
 *
 * 三条路：
 * 1. 正常打：直接走原版 hurt，能打就打，不干预。
 * 2. 打不动（hurt 返回 false 且不是无敌帧）：先试"巨额伤害"，还不行就手动扣血。
 * 3. 抹除（九尾第三下 / 终极技能）：巨额伤害（原版玩家伤害 + genericKill 兜底，能穿无敌标记）
 *    → 还不死就清零 + 移除 + discard。不是活体实体的（虚假的治疗那种 Entity 子类）直接 discard。
 *
 * 自己打出去的伤害会打上 internal 标记，攻击计数不会再把它算成玩家的一下。
 */
public final class TrueDamage {

    /** 一次待确认的攻击：下一 tick 检查目标到底掉没掉血 */
    private static final class Probe {
        final LivingEntity target;
        final ServerLevel level;
        final float healthBefore;
        final float absorptionBefore;
        final float amount;
        final DamageSource source;
        final long tick;

        Probe(LivingEntity target, ServerLevel level, float amount, DamageSource source, long tick) {
            this.target = target;
            this.level = level;
            this.healthBefore = target.getHealth();
            this.absorptionBefore = target.getAbsorptionAmount();
            this.amount = amount;
            this.source = source;
            this.tick = tick;
        }

        /** 血 + 黄心（有些怪先吃吸收，血量数字不动） */
        float total() {
            return target.getHealth() + target.getAbsorptionAmount();
        }

        float totalBefore() {
            return healthBefore + absorptionBefore;
        }
    }

    private static final List<Probe> PENDING = new ArrayList<>();

    /** 我们自己在补伤害时置位，攻击计数据此跳过 */
    private static boolean internal;

    private TrueDamage() {}

    public static boolean isInternal() {
        return internal;
    }

    private static String idOf(Entity target) {
        try {
            return net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES
                    .getKey(target.getType()).toString();
        } catch (Throwable ignored) {
            return target.getType().toString();
        }
    }

    /**
     * 不该被真伤穿透的目标：玩家、自己模组的九尾。
     * 这两类本来就有"玩家打不动"的规矩，force 直接改血会绕过 isInvulnerableTo/hurt，
     * 把九尾砍成 0 血"假死"，所以入口先挡掉。
     */
    public static boolean shielded(Entity target) {
        if (target instanceof net.minecraft.world.entity.player.Player) {
            return true;
        }
        return target instanceof com.ziyete.jiuwei.entity.JiuweiFoxEntity;
    }

    /** 普攻穿透：正常 hurt；被免伤挡住就强制扣血（无敌帧不算免伤，跳过） */
    public static boolean hit(LivingEntity target, float amount, DamageSource source) {
        if (target == null || target.level().isClientSide() || target.isDeadOrDying()) {
            return false;
        }
        if (shielded(target)) {
            return false;
        }
        int invulnerable = target.invulnerableTime;
        internal = true;
        try {
            if (target.hurt(source, amount)) {
                return true;
            }
        } finally {
            internal = false;
        }
        if (invulnerable > 0) {
            // 只是无敌帧，原版本来就该挡；不补刀，避免变成"每 tick 都能打"
            return false;
        }
        force(target, amount, source);
        return true;
    }

    /**
     * 三击必杀的"抹除"：先按巨额伤害走原版流程（正常怪能正常死、照常掉落），
     * 免疫怪再强制清零并移出世界。
     */
    public static void erase(LivingEntity target, DamageSource source) {
        if (target == null || target.level().isClientSide() || !target.isAlive()) {
            return;
        }
        float huge = target.getMaxHealth() * 100.0F + 1000.0F;
        internal = true;
        boolean died;
        try {
            died = target.hurt(source, huge) && target.isDeadOrDying();
            if (!died) {
                // 玩家攻击被 isInvulnerableTo 挡住的（长期无敌怪），换 genericKill：这条自带穿无敌标记
                died = target.hurt(target.level().damageSources().genericKill(), huge)
                        && target.isDeadOrDying();
            }
        } finally {
            internal = false;
        }
        if (died) {
            return;
        }
        force(target, target.getHealth() + target.getAbsorptionAmount() + huge, source);
        if (target.isAlive()) {
            target.setHealth(0.0F);
            target.setRemoved(Entity.RemovalReason.KILLED);
            if (target.level() instanceof ServerLevel level) {
                level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME,
                        target.getX(), target.getY() + 0.8D, target.getZ(),
                        30, 0.5D, 0.7D, 0.5D, 0.1D);
            }
        }
    }

    /**
     * 终极技能用的"硬抹除"：比 erase 更狠一层。
     * 把"无敌标记"摘掉，先按巨额伤害走一遍原版掉落，还不死就清零 + 移除 + discard。
     */
    public static void hardKill(LivingEntity target, DamageSource source) {
        if (target == null || target.level().isClientSide() || !target.isAlive()) {
            return;
        }
        String id = idOf(target);
        try {
            target.setInvulnerable(false);
        } catch (Throwable ignored) {
        }
        erase(target, source);
        if (target.isAlive()) {
            internal = true;
            try {
                target.setHealth(0.0F);
                target.setRemoved(Entity.RemovalReason.KILLED);
                target.discard();
            } catch (Throwable ignored) {
            } finally {
                internal = false;
            }
        }
        if (target.level() instanceof ServerLevel level && !target.isAlive()) {
            level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME,
                    target.getX(), target.getY() + 0.8D, target.getZ(),
                    20, 0.4D, 0.6D, 0.4D, 0.08D);
        }
        com.mojang.logging.LogUtils.getLogger().info("[九尾] 硬抹除：{} · 死={}",
                id, !target.isAlive());
    }

    /**
     * 通杀入口：活体走 hardKill；不是活体实体的（虚假的治疗那种 Entity 子类，
     * 根本没有血量、玩家伤害和 /kill 之外的一切伤害都进不去）直接摘无敌标记 + discard。
     */
    public static void hardKillAny(Entity target, DamageSource source) {
        if (target == null || target.level().isClientSide() || target.isRemoved()) {
            return;
        }
        if (target instanceof LivingEntity living) {
            hardKill(living, source);
            return;
        }
        if (target instanceof net.minecraft.world.entity.player.Player) {
            return;
        }
        String id = idOf(target);
        try {
            target.setInvulnerable(false);
        } catch (Throwable ignored) {
        }
        internal = true;
        try {
            if (target instanceof net.minecraft.world.entity.decoration.HangingEntity hanging) {
                // 画/贴纸这类：走它自己的 hurt 会正常掉落
                hanging.hurt(source, 0.0F);
            }
            target.setRemoved(Entity.RemovalReason.KILLED);
            target.discard();
        } catch (Throwable ignored) {
        } finally {
            internal = false;
        }
        if (target.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME,
                    target.getX(), target.getY() + 0.8D, target.getZ(),
                    20, 0.4D, 0.6D, 0.4D, 0.08D);
        }
        com.mojang.logging.LogUtils.getLogger().info("[九尾] 硬抹除（非活体）：{}", id);
    }

    /** 强制扣血：绕过免伤、护甲、抗性，只认吸收（黄心） */
    public static void force(LivingEntity target, float amount, DamageSource source) {
        if (target == null || shielded(target)) {
            return;
        }
        float left = amount;
        float absorption = target.getAbsorptionAmount();
        if (absorption > 0.0F) {
            float used = Math.min(absorption, left);
            target.setAbsorptionAmount(absorption - used);
            left -= used;
        }
        if (left > 0.0F) {
            internal = true;
            try {
                target.setHealth(Math.max(0.0F, target.getHealth() - left));
            } finally {
                internal = false;
            }
        }
        target.invulnerableTime = 0;
        target.hurtTime = 10;
        target.hurtDuration = 10;
        target.setLastHurtByMob(source.getEntity() instanceof LivingEntity living ? living : null);
        // 血被清零就地走正常死亡：否则会停在 0 血"假死"（要等 baseTick 那 1 秒才消失，
        // 有些怪连这一步都没有，就永远 0 血站着）
        if (target.getHealth() <= 0.0F && !target.isRemoved() && target.isDeadOrDying()) {
            internal = true;
            try {
                target.setHealth(0.0F);
                target.die(source);
            } catch (Throwable ignored) {
            } finally {
                internal = false;
            }
        }
        if (target.level() instanceof ServerLevel level) {
            level.playSound(null, target.blockPosition(), SoundEvents.PLAYER_HURT,
                    SoundSource.PLAYERS, 0.5F, 1.3F);
            level.sendParticles(ParticleTypes.CRIT,
                    target.getX(), target.getY() + target.getBbHeight() * 0.5D, target.getZ(),
                    6, 0.2D, 0.2D, 0.2D, 0.1D);
        }
    }

    /** 攻击后登记一次探针：下一 tick 发现目标一点血都没掉，就说明被免伤了 */
    public static void watch(LivingEntity target, float amount, DamageSource source) {
        if (target == null || target.level().isClientSide() || amount <= 0.0F) {
            return;
        }
        // 打自己人不登记（0.6.55）：友伤已经在 SquadEvents 里被拦成 0 血，
        // 再按"一点血没掉"补一发真伤，等于把拦掉的那一刀原样还回去 ——
        // 玩家打自己九尾/霜风狼就会看到"明明拦了却还是掉血"。桃木剑、九尾普攻都走这里。
        net.minecraft.world.entity.Entity attacker = source.getEntity() != null
                ? source.getEntity() : source.getDirectEntity();
        if (attacker != null && attacker != target && Squad.isFriendly(attacker, target)) {
            return;
        }
        if (shielded(target)) {
            return;
        }
        if (!(target.level() instanceof ServerLevel level)) {
            return;
        }
        // 无敌帧里的攻击本来就不该掉血，不登记
        if (target.invulnerableTime > 1) {
            return;
        }
        if (PENDING.size() > 64) {
            PENDING.clear();
        }
        PENDING.add(new Probe(target, level, amount, source, level.getGameTime()));
    }

    /** 服务端每 tick 收一次账 */
    public static void tick() {
        if (PENDING.isEmpty()) {
            return;
        }
        Iterator<Probe> it = PENDING.iterator();
        while (it.hasNext()) {
            Probe probe = it.next();
            if (probe.tick >= probe.level.getGameTime()) {
                continue;   // 同一 tick 的攻击还没结算完
            }
            it.remove();
            LivingEntity target = probe.target;
            if (target.isRemoved() || !target.isAlive()) {
                continue;
            }
            if (probe.total() < probe.totalBefore() - 0.01F) {
                continue;   // 正常掉血了，不用管
            }
            force(target, probe.amount, probe.source);
        }
    }
}
