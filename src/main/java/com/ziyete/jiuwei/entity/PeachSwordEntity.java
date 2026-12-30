package com.ziyete.jiuwei.entity;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.link.TrueDamage;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * 桃木剑投掷物。
 *
 * 命中：一次性 TrueDamage（满蓄 500），所以免疫型怪物（overide hurt 直接 return false 的）
 * 也会真的掉血。
 * 有忠诚：命中/落地后调头飞回主人手里（每次投掷已在物品层扣过 1 耐久）。
 * 没忠诚：命中/落地就留在原地掉成物品，得自己走过去捡。
 */
public class PeachSwordEntity extends ThrowableItemProjectile {

    private static final EntityDataAccessor<Boolean> DATA_RETURNING =
            SynchedEntityData.defineId(PeachSwordEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Float> DATA_DAMAGE =
            SynchedEntityData.defineId(PeachSwordEntity.class, EntityDataSerializers.FLOAT);

    private int loyalty;
    private boolean dealtDamage;

    public PeachSwordEntity(EntityType<? extends PeachSwordEntity> type, Level level) {
        super(type, level);
    }

    public PeachSwordEntity(Level level, LivingEntity thrower, ItemStack stack) {
        super(JiuweiMod.PEACH_SWORD_ENTITY.get(), thrower, level);
        this.setItem(stack.copyWithCount(1));
        this.loyalty = EnchantmentHelper.getLoyalty(stack);
        this.setThrowDamage(PeachSwordPool.DEFAULT);
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.getEntityData().define(DATA_RETURNING, false);
        this.getEntityData().define(DATA_DAMAGE, PeachSwordPool.DEFAULT);
    }

    public void setThrowDamage(float damage) {
        this.getEntityData().set(DATA_DAMAGE, Math.max(1.0F, damage));
    }

    public float getThrowDamage() {
        return this.getEntityData().get(DATA_DAMAGE);
    }

    public boolean isReturning() {
        return this.getEntityData().get(DATA_RETURNING);
    }

    private void setReturning(boolean returning) {
        this.getEntityData().set(DATA_RETURNING, returning);
    }

    @Override
    protected Item getDefaultItem() {
        return JiuweiMod.PEACH_SWORD.get();
    }

    @Override
    protected float getGravity() {
        return this.isReturning() ? 0.0F : 0.02F;
    }

    @Override
    public void tick() {
        if (!this.level().isClientSide && this.isReturning()) {
            Entity owner = this.getOwner();
            if (owner != null && owner.isAlive()) {
                Vec3 goal = owner.getEyePosition().subtract(0.0D, 0.35D, 0.0D);
                Vec3 delta = goal.subtract(this.position());
                if (delta.length() > 0.05D) {
                    this.setDeltaMovement(delta.normalize().scale(1.8D));
                }
            }
        }

        super.tick();

        if (this.level().isClientSide) {
            if (this.isReturning()) {
                this.level().addParticle(ParticleTypes.ENCHANT,
                        this.getX(), this.getY() + 0.1D, this.getZ(), 0.0D, 0.0D, 0.0D);
            }
            return;
        }

        if (this.isReturning()) {
            Entity owner = this.getOwner();
            if (owner == null || !owner.isAlive()) {
                this.dropWhereItIs();
                return;
            }
            if (this.distanceTo(owner) < 1.8F) {
                this.backToOwner();
            }
            return;
        }

        if (this.tickCount > 220 || this.getY() < this.level().getMinBuildHeight() - 8) {
            this.beginReturn();
        }
    }

    @Override
    protected void onHit(HitResult result) {
        if (this.level().isClientSide || this.isReturning()) {
            return;
        }
        if (result.getType() == HitResult.Type.ENTITY) {
            EntityHitResult entityHit = (EntityHitResult) result;
            Entity hit = entityHit.getEntity();
            if (hit instanceof LivingEntity living && !this.dealtDamage && living != this.getOwner()) {
                this.dealtDamage = true;
                Entity owner = this.getOwner();
                boolean applied = TrueDamage.hit(living, this.getThrowDamage(),
                        this.damageSources().thrown(this, owner));
                if (applied && this.level() instanceof ServerLevel serverLevel) {
                    serverLevel.sendParticles(ParticleTypes.CRIT,
                            living.getX(), living.getY() + living.getBbHeight() * 0.5D, living.getZ(),
                            24, 0.35D, 0.35D, 0.35D, 0.08D);
                    serverLevel.sendParticles(ParticleTypes.SOUL_FIRE_FLAME,
                            living.getX(), living.getY() + living.getBbHeight() * 0.6D, living.getZ(),
                            10, 0.3D, 0.3D, 0.3D, 0.05D);
                }
                this.level().playSound(null, this.blockPosition(),
                        SoundEvents.PLAYER_ATTACK_CRIT, SoundSource.PLAYERS, 0.9F, 1.1F);
            }
        }
        this.beginReturn();
    }

    /** 有忠诚就飞回去；没忠诚就留在落点地上，得自己走过去捡 */
    private void beginReturn() {
        if (this.loyalty <= 0) {
            this.dropWhereItIs();
            return;
        }
        this.setReturning(true);
        this.setNoGravity(true);
        this.setDeltaMovement(Vec3.ZERO);
    }

    private void backToOwner() {
        ItemStack stack = this.getItem().copyWithCount(1);
        if (!stack.isEmpty()) {
            Entity owner = this.getOwner();
            if (owner instanceof Player player) {
                if (!player.getInventory().add(stack)) {
                    player.drop(stack, false);
                }
            } else {
                this.spawnAtLocation(stack);
            }
        }
        this.discard();
    }

    private void dropWhereItIs() {
        ItemStack stack = this.getItem().copyWithCount(1);
        if (!stack.isEmpty()) {
            this.spawnAtLocation(stack);
        }
        this.discard();
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("Loyalty", this.loyalty);
        tag.putBoolean("DealtDamage", this.dealtDamage);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        this.loyalty = tag.getInt("Loyalty");
        this.dealtDamage = tag.getBoolean("DealtDamage");
    }

    /** 常量池：避免在 entityData 默认值里直接引用物品类导致类初始化顺序问题 */
    private static final class PeachSwordPool {
        static final float DEFAULT = 500.0F;
    }
}
