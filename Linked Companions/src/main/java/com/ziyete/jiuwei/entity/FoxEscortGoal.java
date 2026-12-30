package com.ziyete.jiuwei.entity;

import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.player.Player;

import java.util.EnumSet;

/**
 * 跟主人走路（替代原版 {@code FollowOwnerGoal}）。
 *
 * <p>换掉原版的两个毛病：
 * <ol>
 *   <li>原版在 12 格外会 <b>直接瞬移</b>到主人脚边；挖矿时一转身走出十来格，
 *       它就凭空“啪”地贴上来 —— 这里永远靠走的，不瞬移；</li>
 *   <li>原版贴身距离写死 2 格，站着没事也糊在脸上；这里平时保持 3~4 格，
 *       主人在<b>挖矿</b>（主手拿镐/铲正在挥）时主动退到 8 格，不挡视线也不挤人。</li>
 * </ol>
 *
 * <p>追击怪物的优先级仍然高于这个目标（MeleeAttackGoal 在 goal 2，这个在 goal 3），
 * 有活目标时它不会因为“跟人”把怪丢下。
 */
public class FoxEscortGoal extends Goal {

    private final JiuweiFoxEntity fox;
    private final double speed;

    private LivingEntity owner;
    private int recalc = 10;

    /** 平时贴到多近就停 */
    private static final double STOP_IDLE = 3.6D;
    /** 平时拉开到多远就开始跟 */
    private static final double START_IDLE = 9.0D;
    /** 主人在挖矿时：退到这么远停住 */
    private static final double STOP_MINING = 8.0D;
    /** 主人在挖矿时：拉开这么远才重新挪 */
    private static final double START_MINING = 12.0D;

    public FoxEscortGoal(JiuweiFoxEntity fox, double speed) {
        this.fox = fox;
        this.speed = speed;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        LivingEntity candidate = this.fox.getOwner();
        if (candidate == null || !candidate.isAlive() || candidate.level() != this.fox.level()) {
            return false;
        }
        if (this.fox.isOrderedToSit() || this.fox.isPassenger()) {
            return false;
        }
        // 正在飞（无重力追击）时交给飞行逻辑，别抢移动指令
        if (this.fox.isNoGravity()) {
            return false;
        }
        // 有活目标时交给打怪
        LivingEntity target = this.fox.getTarget();
        if (target != null && target.isAlive()) {
            return false;
        }
        this.owner = candidate;
        double start = busyMining(candidate) ? START_MINING : START_IDLE;
        return this.fox.distanceToSqr(candidate) > start * start;
    }

    @Override
    public boolean canContinueToUse() {
        if (this.owner == null || !this.owner.isAlive()) {
            return false;
        }
        if (this.fox.isOrderedToSit() || this.fox.isPassenger() || this.fox.isNoGravity()) {
            return false;
        }
        LivingEntity target = this.fox.getTarget();
        if (target != null && target.isAlive()) {
            return false;
        }
        double stop = stopDistance();
        return this.fox.distanceToSqr(this.owner) > stop * stop;
    }

    @Override
    public void start() {
        this.recalc = 8;
    }

    @Override
    public void stop() {
        this.owner = null;
        this.fox.getNavigation().stop();
    }

    @Override
    public void tick() {
        if (this.owner == null) {
            return;
        }
        // 视线一直跟着主人（不会让身体转向，只是转头）
        this.fox.getLookControl().setLookAt(this.owner, 10.0F, (float) this.fox.getMaxHeadXRot());
        double stop = stopDistance();
        if (this.fox.distanceToSqr(this.owner) <= stop * stop) {
            this.fox.getNavigation().stop();
            return;
        }
        if (--this.recalc <= 0) {
            this.recalc = 10;
            double factor = busyMining(this.owner) ? 0.75D : 1.0D;
            this.fox.getNavigation().moveTo(this.owner, this.speed * factor);
        }
    }

    private double stopDistance() {
        return busyMining(this.owner) ? STOP_MINING : STOP_IDLE;
    }

    /** 主人在挖矿：主手是镐/铲而且正在挥 —— 这时候别贴上去挡视线 */
    private static boolean busyMining(LivingEntity candidate) {
        if (!(candidate instanceof Player player)) {
            return false;
        }
        if (!player.swinging) {
            return false;
        }
        return player.getMainHandItem().is(ItemTags.PICKAXES)
                || player.getMainHandItem().is(ItemTags.SHOVELS);
    }
}
