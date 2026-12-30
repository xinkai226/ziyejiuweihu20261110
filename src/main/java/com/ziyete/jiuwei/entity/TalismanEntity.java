package com.ziyete.jiuwei.entity;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.link.TrueDamage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * 符纸投掷物：像火焰弹一样飞出去，命中炸开一团符文火。
 *
 * 伤害：中心 300，范围内线性衰减到边缘 100（半径 4 格）。
 * 全部走 TrueDamage —— 对"打不动"的机制怪（overide hurt 直接 return false 的）
 * 也照样扣血。
 * 没被炸死的生物：点燃 8 秒。
 */
public class TalismanEntity extends ThrowableItemProjectile {

    /** 中心伤害 */
    public static final float CENTER_DAMAGE = 300.0F;
    /** 边缘伤害 */
    public static final float EDGE_DAMAGE = 100.0F;
    /** 爆炸半径 */
    public static final float RADIUS = 4.0F;
    /** 没死就点燃的秒数 */
    public static final int BURN_SECONDS = 8;

    public TalismanEntity(EntityType<? extends TalismanEntity> type, Level level) {
        super(type, level);
    }

    public TalismanEntity(Level level, LivingEntity thrower) {
        super(JiuweiMod.TALISMAN_ENTITY.get(), thrower, level);
    }

    @Override
    protected Item getDefaultItem() {
        return JiuweiMod.TALISMAN.get();
    }

    @Override
    protected float getGravity() {
        return 0.0F;
    }

    @Override
    public void tick() {
        super.tick();
        if (this.level().isClientSide) {
            this.level().addParticle(ParticleTypes.SOUL_FIRE_FLAME,
                    this.getX(), this.getY(), this.getZ(), 0.0D, 0.0D, 0.0D);
            this.level().addParticle(ParticleTypes.ENCHANT,
                    this.getX(), this.getY(), this.getZ(), 0.0D, 0.0D, 0.0D);
        }
        if (this.tickCount > 120) {
            this.burst(this.position());
        }
    }

    @Override
    protected void onHit(HitResult result) {
        if (this.level().isClientSide) {
            return;
        }
        this.burst(result.getLocation());
    }

    private void burst(Vec3 pos) {
        if (this.isRemoved()) {
            return;
        }
        Entity owner = this.getOwner();
        DamageSource source = this.damageSources().indirectMagic(this, owner);

        if (this.level() instanceof ServerLevel serverLevel) {
            serverLevel.sendParticles(ParticleTypes.SOUL_FIRE_FLAME,
                    pos.x, pos.y, pos.z, 48, 0.6D, 0.6D, 0.6D, 0.08D);
            serverLevel.sendParticles(ParticleTypes.FLAME,
                    pos.x, pos.y, pos.z, 36, 0.5D, 0.5D, 0.5D, 0.12D);
            serverLevel.sendParticles(ParticleTypes.ENCHANT,
                    pos.x, pos.y + 0.4D, pos.z, 40, 1.6D, 0.6D, 1.6D, 0.1D);
        }
        BlockPos at = BlockPos.containing(pos);
        this.level().playSound(null, at, SoundEvents.BLAZE_SHOOT, SoundSource.PLAYERS, 1.0F, 0.9F);
        this.level().playSound(null, at, SoundEvents.GENERIC_EXPLODE, SoundSource.PLAYERS, 0.55F, 1.4F);

        AABB box = new AABB(pos.x - RADIUS, pos.y - RADIUS, pos.z - RADIUS,
                pos.x + RADIUS, pos.y + RADIUS, pos.z + RADIUS);
        List<LivingEntity> targets = this.level().getEntitiesOfClass(LivingEntity.class, box);
        for (LivingEntity living : targets) {
            if (living == owner) {
                continue;
            }
            // 队友不吃自家人放的符纸（真伤绕过护甲，不挡的话一发就能把队友炸倒）
            if (owner instanceof Player self && living instanceof Player other
                    && com.ziyete.jiuwei.link.Squad.sameSquad(self, other)) {
                continue;
            }
            double dist = living.position().distanceTo(pos);
            if (dist > RADIUS) {
                continue;
            }
            float t = (float) Math.max(0.0D, 1.0D - dist / RADIUS);
            float damage = EDGE_DAMAGE + (CENTER_DAMAGE - EDGE_DAMAGE) * t;
            boolean applied = TrueDamage.hit(living, damage, source);
            if (applied && living.isAlive()) {
                living.setSecondsOnFire(BURN_SECONDS);
            }
        }

        this.discard();
    }

    @Override
    public boolean isPickable() {
        return false;
    }
}
