package com.ziyete.jiuwei.entity;

import com.ziyete.jiuwei.link.ArmorPlates;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.monster.Phantom;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * 自爆幻翼：贴到玩家身边就点火自爆。
 *
 * 爆炸不走原版爆炸伤害（会连带炸方块、伤害忽高忽低），而是直接按"护甲值"结算：
 * 对范围内的玩家先扣 1.5 点护甲板（护甲板按点数吸收，1.5 会吃掉 2 点），
 * 板子不够的部分才转成真实血量伤害。
 */
public class SelfBoomPhantom extends Phantom {

    /** 自爆造成的伤害：和苦力怕爆炸统一（60 点，2 段护甲） */
    public static final float BOOM_DAMAGE = com.ziyete.jiuwei.link.MobDamageBoost.BOOM;
    /** 走到多近就开始点火 */
    private static final double TRIGGER_RANGE = 3.5D;
    /** 自爆波及半径 */
    private static final double BOOM_RANGE = 4.0D;
    /** 引信时长：1.5 秒 */
    private static final int FUSE_TICKS = 30;
    /** 锁定目标后的冲刺速度：1.1 格/tick，约 22 格/秒 */
    private static final double CHASE_SPEED = 1.1D;

    private int fuse = -1;
    /** 上一次锁定的是谁，用来只播一次"点火推进"的声 */
    private int lockedId = -1;

    public SelfBoomPhantom(EntityType<? extends Phantom> type, Level level) {
        super(type, level);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MOVEMENT_SPEED, 0.3D)
                .add(Attributes.FOLLOW_RANGE, 48.0D)
                .add(Attributes.ATTACK_DAMAGE, 2.0D);
    }

    @Override
    public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel level)) {
            return;
        }
        if (fuse >= 0) {
            fuse--;
            if (fuse % 5 == 0) {
                level.sendParticles(ParticleTypes.LARGE_SMOKE,
                        getX(), getY() + 0.3D, getZ(), 4, 0.3D, 0.3D, 0.3D, 0.02D);
            }
            if (fuse <= 0) {
                boom(level);
                return;
            }
        }

        LivingEntity target = getTarget();
        if (target != null && !target.isAlive()) {
            setTarget(null);
            target = null;
        }
        if (target == null) {
            Player nearest = level.getNearestPlayer(this, 48.0D);
            if (nearest != null && nearest.isAlive() && !nearest.isSpectator()) {
                setTarget(nearest);
                target = nearest;
            }
        }

        if (target != null) {
            // 锁定那一下：点火 + 引擎声起（音高随距离抬，越近越尖）
            if (lockedId != target.getId()) {
                lockedId = target.getId();
                level.playSound(null, blockPosition(), SoundEvents.FIREWORK_ROCKET_LAUNCH,
                        SoundSource.HOSTILE, 1.0F, 0.6F);
                level.playSound(null, blockPosition(), com.ziyete.jiuwei.JiuweiSounds.PHANTOM_DRONE.get(),
                        SoundSource.HOSTILE, 1.15F, 1.05F);
            }
            // 2 秒一段，几乎不留空档地连播；越贴近音高越高，听着更急
            if (tickCount % 42 == 0) {
                double dist = Math.sqrt(distanceToSqr(target));
                double closeness = 1.0D - Math.min(1.0D, dist / 28.0D);
                float pitch = (float) (1.10D + closeness * 0.55D);
                float vol = (float) (1.0F + closeness * 0.25F);
                level.playSound(null, blockPosition(), com.ziyete.jiuwei.JiuweiSounds.PHANTOM_DRONE.get(),
                        SoundSource.HOSTILE, vol, pitch);
            }
            // 锁定后不再靠 AI 绕圈，直接朝人直线加速扑过去
            double toY = target.getY() + target.getBbHeight() * 0.5D - getY();
            Vec3 toTarget = new Vec3(target.getX() - getX(), toY, target.getZ() - getZ());
            if (toTarget.lengthSqr() > 0.01D) {
                setDeltaMovement(toTarget.normalize().scale(CHASE_SPEED));
            }
            if (fuse < 0 && distanceToSqr(target) <= TRIGGER_RANGE * TRIGGER_RANGE) {
                fuse = FUSE_TICKS;
                level.playSound(null, blockPosition(), SoundEvents.TNT_PRIMED,
                        SoundSource.HOSTILE, 1.0F, 0.85F);
            }
            return;
        }
        if (fuse < 0) {
            Player nearest = level.getNearestPlayer(this, TRIGGER_RANGE);
            if (nearest != null && nearest.isAlive() && !nearest.isSpectator()) {
                fuse = FUSE_TICKS;
                level.playSound(null, blockPosition(), SoundEvents.TNT_PRIMED,
                        SoundSource.HOSTILE, 1.0F, 0.85F);
            }
        }
    }

    private void boom(ServerLevel level) {
        double x = getX();
        double y = getY() + 0.4D;
        double z = getZ();
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, x, y, z, 1, 0.0D, 0.0D, 0.0D, 0.0D);
        level.sendParticles(ParticleTypes.LARGE_SMOKE, x, y, z, 18, 0.5D, 0.4D, 0.5D, 0.02D);
        level.playSound(null, blockPosition(), SoundEvents.GENERIC_EXPLODE, SoundSource.HOSTILE, 1.2F, 1.1F);

        AABB area = getBoundingBox().inflate(BOOM_RANGE);
        for (Player player : level.getEntitiesOfClass(Player.class, area)) {
            if (!player.isAlive() || player.isSpectator()) {
                continue;
            }
            float left = BOOM_DAMAGE;
            if (player instanceof ServerPlayer sp) {
                left = ArmorPlates.absorb(sp, BOOM_DAMAGE);
            }
            if (left > 0.0F) {
                player.hurt(level.damageSources().explosion(this, this), left);
            }
        }
        discard();
    }
}
