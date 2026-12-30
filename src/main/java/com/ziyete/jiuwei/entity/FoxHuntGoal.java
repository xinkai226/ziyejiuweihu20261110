package com.ziyete.jiuwei.entity;

import com.ziyete.jiuwei.event.JiuweiCombatEvents;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;

import java.util.EnumSet;
import java.util.List;

/**
 * 九尾的自主选敌（替代原版的 OwnerHurtByTargetGoal + OwnerHurtTargetGoal + NearestAttackableTargetGoal）。
 *
 * 判定顺序（每 10 tick 一次）：
 * 1. 护主：主人刚（10 秒内）被谁打，就打谁 —— 但**如果那只正是主人在打的怪**，不立刻上，
 *    交给第 2 条，避免"玩家一开打九尾就抢"；
 * 2. 帮忙：主人对同一只怪打满 5 下，才把目标接过来（连击断档 10 秒就重新数）；
 * 3. 自主清怪：附近 16 格内其他敌对生物，照旧自己上去打。
 *
 * 原版那几个 goal 做不到这件事：OwnerHurtTargetGoal 是主人一出手就复制目标，
 * NearestAttackableTargetGoal 完全不看"主人在打谁"，所以九尾会立刻抢怪。
 */
public class FoxHuntGoal extends Goal {

    /** 护主 / 帮忙的最远距离（格） */
    private static final double ASSIST_RANGE = 32.0D;
    /** 自主清怪的范围（格） */
    private static final double HUNT_RANGE = 16.0D;
    /** 护主时效：主人挨打后 10 秒内有效 */
    private static final int DEFEND_WINDOW = 200;

    private final JiuweiFoxEntity fox;
    private LivingEntity candidate;
    private int nextScan;

    public FoxHuntGoal(JiuweiFoxEntity fox) {
        this.fox = fox;
        this.setFlags(EnumSet.of(Goal.Flag.TARGET));
    }

    @Override
    public boolean canUse() {
        // 每 10 tick 扫一次就够，别每 tick 遍历实体
        if (this.fox.tickCount < this.nextScan) {
            return false;
        }
        this.nextScan = this.fox.tickCount + 10;
        this.candidate = null;

        LivingEntity current = this.fox.getTarget();
        if (current != null && current.isAlive()) {
            return false;
        }
        Player owner = this.fox.getOwner() instanceof Player p ? p : null;
        if (owner == null) {
            return false;
        }

        LivingEntity ownerTarget = owner.getLastHurtMob();

        // 1) 护主：谁打主人就打谁；主人在打的那只除外（交给"打满 5 下"那条）
        LivingEntity attacker = owner.getLastHurtByMob();
        if (attacker != null && attacker != ownerTarget
                && this.isValidAssistTarget(attacker, owner)
                && owner.tickCount - owner.getLastHurtByMobTimestamp() <= DEFEND_WINDOW) {
            this.candidate = attacker;
            return true;
        }

        // 2) 帮忙：主人打满 5 下的那只
        if (ownerTarget != null && this.isValidTarget(ownerTarget, ASSIST_RANGE)
                && JiuweiCombatEvents.assistReady(owner, ownerTarget)) {
            this.candidate = ownerTarget;
            return true;
        }

        // 3) 自主清怪：附近其他敌对生物
        List<Monster> list = this.fox.level().getEntitiesOfClass(Monster.class,
                this.fox.getBoundingBox().inflate(HUNT_RANGE),
                m -> m != null && !m.equals(this.fox) && !m.equals(owner) && m.isAlive()
                        && m.distanceToSqr(this.fox) <= HUNT_RANGE * HUNT_RANGE
                        // 主人正在打的这只：没打满 5 下就不许碰
                        && (m != ownerTarget
                        || JiuweiCombatEvents.assistReady(owner, m))
                        // 猎杀任务里的"高价值目标"是留给玩家的，狐狸别抢
                        && !com.ziyete.jiuwei.dialogue.HuntQuest.isGuarded(m));

        double bestDist = Double.MAX_VALUE;
        for (Monster mob : list) {
            double d = mob.distanceToSqr(this.fox);
            if (d < bestDist) {
                bestDist = d;
                this.candidate = mob;
            }
        }
        return this.candidate != null;
    }

    /** 目标是否可用：活着、不是玩家、和九尾同维度、距离够近 */
    private boolean isValidTarget(LivingEntity target, double range) {
        return target.isAlive()
                && !(target instanceof Player)
                && target.level() == this.fox.level()
                && this.fox.distanceToSqr(target) <= range * range;
    }

    /**
     * 护主目标（0.6.59 重写）：<b>允许玩家</b>，并且距离按"攻击者离主人多近"算。
     *
     * <p>以前这里一律 {@code !(target instanceof Player)}，所以主人被敌方玩家开枪/近战打，
     * 九尾只会站着看；而敌方玩家的伙伴（九尾/霜风狼）打主人时，用"九尾自己离敌人多远"判断，
     * 九尾正在远处收绳就会因为超 32 格被判无效 —— 表现同样是"不护主"。
     *
     * <p>玩家目标不在这里直接 setTarget：走 {@link JiuweiFoxEntity#markRevenge} 的复仇窗口
     * （15 秒、距主人 32 格内），超出就放弃，不追着满地图跑。
     */
    private boolean isValidAssistTarget(LivingEntity target, Player owner) {
        if (target == null || target == owner || target == this.fox) {
            return false;
        }
        if (!target.isAlive() || target.level() != this.fox.level()) {
            return false;
        }
        // 敌人打主人时基本就贴在主人边上：按"攻击者↔主人"的距离判，而不是九尾↔攻击者
        if (target.distanceToSqr(owner) > ASSIST_RANGE * ASSIST_RANGE) {
            return false;
        }
        // 自己人（主人本人 / 同队玩家 / 自家伙伴）不打
        return !com.ziyete.jiuwei.link.Squad.isFriendly(this.fox, target);
    }

    @Override
    public void start() {
        if (this.candidate instanceof Player p) {
            // 玩家目标走复仇窗口，不直接锁
            this.fox.markRevenge(p);
        } else {
            this.fox.setTarget(this.candidate);
        }
    }

    @Override
    public boolean canContinueToUse() {
        // 只负责"选目标"，之后的追打交给 MeleeAttackGoal
        return false;
    }

    @Override
    public void stop() {
        this.candidate = null;
    }
}
