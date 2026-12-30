package com.ziyete.jiuwei.entity;

import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ThrowableProjectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 回旋冰刃（霜风狼 Q/E 技能）——独立实体。
 *
 * 行为口径（已与用户锁定）：
 * - 去程飞 20 格，飞满自动掉头
 * - 回程是"原路飞回"，不是瞬移消失；回程继续结算沿途伤害
 * - 再按一次 Q/E 可以提前召回（同样走回程）
 * - 首跳 78 点，同一目标每 0.25 秒（5 tick）再吃 10 点
 */
public class FrostBladeEntity extends ThrowableProjectile {

    private static final EntityDataAccessor<Boolean> DATA_RETURNING =
            SynchedEntityData.defineId(FrostBladeEntity.class, EntityDataSerializers.BOOLEAN);

    /** 每格飞行的 tick 间隔（越接近 1 越慢） */
    private static final double OUT_SPEED = 1.10D;
    /** 回程放慢：原来 1.35 比去程还快，看着像瞬移收回（0.6.31） */
    private static final double BACK_SPEED = 0.90D;
    /** 去程射程：20 → 22 格（0.6.31 用户加两格） */
    private static final double RANGE = 22.0D;
    /** 存在时长：200 tick(10s) → 260 tick(13s)，回程变慢后才够飞回家 */
    private static final int LIFE_TICKS = 260;
    private static final float FIRST_DAMAGE = 78.0F;
    private static final float TICK_DAMAGE = 10.0F;
    private static final double HIT_RADIUS = 1.35D;

    /** 回程要飞回谁（宠物态 = 狼本体，合体态 = 玩家）：按 UUID 记，实体没了就退回发射者 */
    private UUID homeUuid;

    /** 目标 -> 上次结算的 gameTime（同一个目标 5 tick 一次） */
    private final Map<UUID, Long> hitTimes = new HashMap<>();
    private final Map<UUID, Boolean> firstHit = new HashMap<>();
    private Vec3 origin;
    private long bornAt;

    public FrostBladeEntity(EntityType<? extends FrostBladeEntity> type, Level level) {
        super(type, level);
    }

    public FrostBladeEntity(Level level, LivingEntity thrower) {
        super(JiuweiMod.FROST_BLADE.get(), thrower, level);
        this.origin = thrower.position();
        this.bornAt = level.getGameTime();
    }

    @Override
    protected void defineSynchedData() {
        this.getEntityData().define(DATA_RETURNING, false);
    }

    public boolean isReturning() {
        return this.getEntityData().get(DATA_RETURNING);
    }

    public void setReturning(boolean returning) {
        this.getEntityData().set(DATA_RETURNING, returning);
        if (returning) {
            Vec3 owner = ownerPos();
            if (owner != null) {
                Vec3 dir = owner.subtract(position()).normalize().scale(BACK_SPEED);
                this.setDeltaMovement(dir);
            }
        }
    }

    public boolean isMine(ServerPlayer player) {
        Entity owner = this.getOwner();
        return player != null && owner != null && player.getUUID().equals(owner.getUUID());
    }

    /**
     * 指定回程目标。宠物态由狼自己甩刀，主人只是"伤害归属"，刀该飞回狼嘴里，
     * 不能飞回玩家身边（0.6.34 用户报"技能直接回到玩家身边"）。
     */
    public void setHome(Entity home) {
        this.homeUuid = home == null ? null : home.getUUID();
    }

    private Vec3 ownerPos() {
        if (this.homeUuid != null && this.level() instanceof ServerLevel serverLevel) {
            Entity home = serverLevel.getEntity(this.homeUuid);
            if (home != null && home.isAlive()) {
                return home.position();
            }
        }
        Entity owner = this.getOwner();
        return owner == null ? null : owner.position();
    }

    @Override
    protected float getGravity() {
        return 0.0F;
    }

    @Override
    public void tick() {
        super.tick();
        if (this.level().isClientSide) {
            this.level().addParticle(ParticleTypes.SNOWFLAKE, this.getX(), this.getY(), this.getZ(),
                    0D, 0D, 0D);
            return;
        }
        if (!(this.level() instanceof ServerLevel level)) {
            return;
        }
        // 转圈视觉：每 tick 换一次朝向（渲染层按 tickCount 自转）
        if (this.tickCount > LIFE_TICKS) {
            this.discard();
            return;
        }
        if (this.origin == null) {
            this.origin = this.position();
        }
        Vec3 dir = this.getDeltaMovement();
        if (!this.isReturning()) {
            // 去程：飞满 20 格自动掉头
            if (this.position().distanceTo(this.origin) >= RANGE) {
                this.setReturning(true);
                level.playSound(null, this.blockPosition(), SoundEvents.TRIDENT_RETURN,
                        SoundSource.PLAYERS, 0.9F, 1.4F);
            } else {
                if (dir.lengthSqr() < 0.01D) {
                    Vec3 back = this.position().subtract(this.origin).normalize().scale(OUT_SPEED);
                    this.setDeltaMovement(back);
                } else {
                    this.setDeltaMovement(dir.normalize().scale(OUT_SPEED));
                }
            }
        } else {
            Vec3 owner = ownerPos();
            if (owner == null) {
                this.discard();
                return;
            }
            Vec3 to = owner.add(0D, 1.0D, 0D).subtract(this.position());
            if (to.length() < 1.6D) {
                // 收回：给一点粒子收尾
                level.sendParticles(ParticleTypes.SNOWFLAKE, this.getX(), this.getY(), this.getZ(),
                        16, 0.3D, 0.3D, 0.3D, 0.02D);
                this.discard();
                return;
            }
            this.setDeltaMovement(to.normalize().scale(BACK_SPEED));
        }
        // 沿途伤害
        resolveHits(level);
        // 刻意不撞方块：冰刃穿墙飞（不然 20 格基本飞不出去）
        if (this.getDeltaMovement().lengthSqr() > 0.0001D) {
            this.hurtMarked = true;
        }
    }

    private void resolveHits(ServerLevel level) {
        if (!(this.getOwner() instanceof ServerPlayer caster)) {
            return;
        }
        AABB box = this.getBoundingBox().inflate(HIT_RADIUS);
        long now = level.getGameTime();
        for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, box,
                e -> e.isAlive() && e != caster)) {
            if (com.ziyete.jiuwei.skill.FrostwolfSkills.isFriendly(caster, target)) {
                continue;
            }
            UUID id = target.getUUID();
            boolean first = !firstHit.containsKey(id);
            Long last = hitTimes.get(id);
            if (!first && last != null && now - last < 5L) {
                continue;
            }
            float amount = first ? FIRST_DAMAGE : TICK_DAMAGE;
            float apply = com.ziyete.jiuwei.skill.FrostwolfSkills.tiered(caster, target, amount);
            com.ziyete.jiuwei.skill.FrostwolfSkills.deal(caster, target, apply);
            firstHit.put(id, true);
            hitTimes.put(id, now);
            target.setTicksFrozen(Math.max(target.getTicksFrozen(), 60));
            level.sendParticles(ParticleTypes.CRIT, target.getX(),
                    target.getY() + target.getBbHeight() * 0.5D, target.getZ(), 12, 0.25D, 0.25D, 0.25D, 0.1D);
            level.playSound(null, target.blockPosition(), SoundEvents.PLAYER_ATTACK_CRIT,
                    SoundSource.PLAYERS, 0.7F, 1.5F);
        }
    }

    @Override
    protected void onHitEntity(net.minecraft.world.phys.EntityHitResult result) {
        // 伤害统一在 tick 里结算（穿墙飞行 + 持续判定），这里不重复打
    }

    @Override
    protected void onHit(net.minecraft.world.phys.HitResult result) {
        // 冰刃不因撞方块消失
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public boolean isNoGravity() {
        return true;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("Returning", this.isReturning());
        tag.putLong("BornAt", bornAt);
        if (origin != null) {
            tag.putDouble("Ox", origin.x);
            tag.putDouble("Oy", origin.y);
            tag.putDouble("Oz", origin.z);
        }
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        this.setReturning(tag.getBoolean("Returning"));
        this.bornAt = tag.getLong("BornAt");
        if (tag.contains("Ox")) {
            this.origin = new Vec3(tag.getDouble("Ox"), tag.getDouble("Oy"), tag.getDouble("Oz"));
        }
    }
}
