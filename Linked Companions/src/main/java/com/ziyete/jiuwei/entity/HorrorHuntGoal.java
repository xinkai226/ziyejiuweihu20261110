package com.ziyete.jiuwei.entity;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;

import java.util.Comparator;
import java.util.EnumSet;

/**
 * 主动清恐怖模组生物：九尾自己扫附近 32 格，把恐怖模组 / 怪物分类的生物拉进仇恨列表。
 * 够不着（高台、隔墙、悬空）时由 JiuweiFoxEntity#tickFlight 升空扑过去。
 *
 * 另外两条"防呆"规则：
 * 1. 目标不再是合法猎物（被驯服、变成同类、主人自己人）就立刻放手，让别的目标选得上
 * 2. 60 tick 一直靠近不了（卡墙、掉坑、够不着）就换目标，并且把这个目标拉黑 200 tick，
 *    避免它在原地反复被选中、九尾站在旁边发呆
 */
public class HorrorHuntGoal extends Goal {

    private static final double RANGE = 32.0D;
    private static final int SCAN_INTERVAL = 10;
    /** 连续这么多 tick 没有更靠近（且还在 3 格以外）就换目标 */
    private static final int GIVE_UP_TICKS = 60;
    /** 放弃的目标先别选，晾 200 tick（10 秒） */
    private static final int IGNORE_TICKS = 200;

    private final JiuweiFoxEntity fox;
    private int cooldown;
    private int noProgressTicks;
    private double bestDistance = Double.MAX_VALUE;
    private LivingEntity ignored;
    private long ignoredUntil;

    public HorrorHuntGoal(JiuweiFoxEntity fox) {
        this.fox = fox;
        this.setFlags(EnumSet.of(Goal.Flag.TARGET));
    }

    @Override
    public boolean canUse() {
        if (this.fox.isOrderedToSit() || this.fox.isPassenger()) {
            return false;
        }
        LivingEntity current = this.fox.getTarget();
        if (current != null && current.isAlive() && HorrorMobs.isValidPrey(this.fox, current)) {
            return false;
        }
        if (this.cooldown > 0) {
            this.cooldown--;
            return false;
        }
        this.cooldown = SCAN_INTERVAL;
        LivingEntity picked = this.findPrey();
        if (picked == null) {
            return false;
        }
        this.fox.setTarget(picked);
        this.bestDistance = this.fox.distanceTo(picked);
        this.noProgressTicks = 0;
        if (Boolean.getBoolean("jiuwei.horrortest")) {
            com.mojang.logging.LogUtils.getLogger().info("[恐怖狩猎] 锁定 {}（{} 格）",
                    picked.getType().toShortString(), (int) this.bestDistance);
        }
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        LivingEntity target = this.fox.getTarget();
        if (target == null || !target.isAlive()) {
            return false;
        }
        // 目标不再是猎物（被驯服 / 变成自己人），直接放手
        if (!HorrorMobs.isValidPrey(this.fox, target)) {
            return false;
        }
        double dist = this.fox.distanceTo(target);
        if (dist > RANGE * 2.0D) {
            return false;
        }
        // 贴近了就不算"没进展"
        if (dist <= 3.0D) {
            this.noProgressTicks = 0;
            this.bestDistance = dist;
            return true;
        }
        if (dist < this.bestDistance - 0.5D) {
            this.bestDistance = dist;
            this.noProgressTicks = 0;
        } else {
            this.noProgressTicks++;
        }
        if (this.noProgressTicks > GIVE_UP_TICKS) {
            this.ignore(target);
            if (Boolean.getBoolean("jiuwei.horrortest")) {
                com.mojang.logging.LogUtils.getLogger().info("[恐怖狩猎] 放弃 {}：{} tick 没靠近（还剩 {} 格）",
                        target.getType().toShortString(), this.noProgressTicks, (int) dist);
            }
            this.fox.setTarget(null);
            this.cooldown = SCAN_INTERVAL;
            return false;
        }
        return true;
    }

    @Override
    public void stop() {
        this.noProgressTicks = 0;
        this.bestDistance = Double.MAX_VALUE;
    }

    private void ignore(LivingEntity target) {
        this.ignored = target;
        this.ignoredUntil = this.fox.level().getGameTime() + IGNORE_TICKS;
    }

    private LivingEntity findPrey() {
        LivingEntity skip = this.ignored;
        boolean stillIgnored = skip != null && this.fox.level().getGameTime() < this.ignoredUntil;
        java.util.List<LivingEntity> list = this.fox.level().getEntitiesOfClass(LivingEntity.class,
                this.fox.getBoundingBox().inflate(RANGE, 16.0D, RANGE),
                e -> (stillIgnored ? e != skip : true)
                        && this.fox.distanceTo(e) <= RANGE
                        && HorrorMobs.isValidPrey(this.fox, e));
        return list.stream()
                .min(Comparator.comparingDouble(this.fox::distanceToSqr))
                .orElse(null);
    }
}
