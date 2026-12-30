package com.ziyete.jiuwei.entity;

import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ThrowableProjectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;


/**
 * 九尾的冰弹。
 *
 * element：
 * 0 普通       —— 直接伤害
 * 1 增强爆炸   —— 更大范围爆炸伤害（不破坏地形）
 * 2 燃烧       —— 命中点燃
 * 3 电极       —— 命中落雷 + 短麻痹
 * 4 寒冰       —— 强减速 + 冻结
 *
 * 所有属性命中后都会对半径内除施法者外的生物造成麻痹，
 * 施法者自己获得加速回血（在技能层处理）。
 */
public class IceShardEntity extends ThrowableProjectile {

    private static final EntityDataAccessor<Integer> DATA_ELEMENT =
            SynchedEntityData.defineId(IceShardEntity.class, EntityDataSerializers.INT);
    /** 技能给的伤害（0 = 用旧的固定伤害）；"自身伤害的 30%" 就走这里 */
    private static final EntityDataAccessor<Float> DATA_SKILL_DAMAGE =
            SynchedEntityData.defineId(IceShardEntity.class, EntityDataSerializers.FLOAT);
    /** 视觉缩放（大冰锥 3 倍） */
    private static final EntityDataAccessor<Float> DATA_SCALE =
            SynchedEntityData.defineId(IceShardEntity.class, EntityDataSerializers.FLOAT);
    /** 大招模式：命中/落地时不走普通爆炸，改成 26 格范围新星（中心秒杀 + 圆环渐变） */
    private static final EntityDataAccessor<Boolean> DATA_ULT =
            SynchedEntityData.defineId(IceShardEntity.class, EntityDataSerializers.BOOLEAN);

    public IceShardEntity(EntityType<? extends IceShardEntity> type, Level level) {
        super(type, level);
    }

    public IceShardEntity(Level level, LivingEntity thrower, int element) {
        super(JiuweiMod.ICE_SHARD.get(), thrower, level);
        this.setElement(element);
    }

    @Override
    protected void defineSynchedData() {
        this.getEntityData().define(DATA_ELEMENT, 0);
        this.getEntityData().define(DATA_SKILL_DAMAGE, 0.0F);
        this.getEntityData().define(DATA_SCALE, 1.0F);
        this.getEntityData().define(DATA_ULT, false);
    }

    public void setUltimate(boolean ult) {
        this.getEntityData().set(DATA_ULT, ult);
    }

    public boolean isUltimate() {
        return this.getEntityData().get(DATA_ULT);
    }

    /** 技能传进来的伤害，0 表示沿用旧的固定值 */
    public void setSkillDamage(float damage) {
        this.getEntityData().set(DATA_SKILL_DAMAGE, Math.max(0.0F, damage));
    }

    public float getSkillDamage() {
        return this.getEntityData().get(DATA_SKILL_DAMAGE);
    }

    public void setScale(float scale) {
        this.getEntityData().set(DATA_SCALE, Math.max(0.2F, Math.min(6.0F, scale)));
    }

    public float getScale() {
        return this.getEntityData().get(DATA_SCALE);
    }

    public int getElement() {
        return this.getEntityData().get(DATA_ELEMENT);
    }

    public void setElement(int element) {
        this.getEntityData().set(DATA_ELEMENT, Math.floorMod(element, 5));
    }

    @Override
    protected float getGravity() {
        return 0.01F;
    }

    @Override
    public void tick() {
        super.tick();
        if (this.level().isClientSide) {
            this.level().addParticle(ParticleTypes.SNOWFLAKE,
                    this.getX(), this.getY(), this.getZ(), 0.0D, 0.0D, 0.0D);
        }
        if (this.tickCount > 100) {
            this.discard();
        }
    }

    @Override
    protected void onHitEntity(EntityHitResult result) {
        // 大招模式：单体命中不结算，统一交给落点新星（避免同一目标被重复打两次）
        if (this.isUltimate()) {
            return;
        }
        super.onHitEntity(result);
        Entity target = result.getEntity();
        Entity owner = this.getOwner();
        int element = this.getElement();
        float damage = getSkillDamage() > 0.0F ? getSkillDamage() : switch (element) {
            case 1 -> 12.0F;
            case 3 -> 9.0F;
            default -> 8.0F;
        };
        target.hurt(this.damageSources().indirectMagic(this, owner), damage);

        if (target instanceof LivingEntity living) {
            switch (element) {
                case 1 -> { /* 爆炸伤害在 onHit 里处理 */ }
                case 2 -> living.setSecondsOnFire(8);
                case 3 -> {
                    if (this.level() instanceof ServerLevel serverLevel) {
                        LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(serverLevel);
                        if (bolt != null) {
                            bolt.moveTo(living.position());
                            bolt.setVisualOnly(true);
                            serverLevel.addFreshEntity(bolt);
                        }
                    }
                    if (!com.ziyete.jiuwei.link.SquadTeams.isAlly(
                            this.getOwner() instanceof LivingEntity ol ? ol : null, living)) {
                        living.addEffect(new MobEffectInstance(JiuweiMod.PARALYSIS.get(), 100, 0), this.getOwner());
                    }
                }
                case 4 -> {
                    if (!com.ziyete.jiuwei.link.SquadTeams.isAlly(
                            this.getOwner() instanceof LivingEntity ol ? ol : null, living)) {
                        living.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 200, 4), this.getOwner());
                    }
                    living.setTicksFrozen(Math.max(living.getTicksFrozen(), 300));
                }
                default -> { }
            }
        }
    }

    @Override
    protected void onHit(HitResult result) {
        super.onHit(result);
        if (this.level().isClientSide) {
            return;
        }
        int element = this.getElement();
        Vec3 pos = result.getLocation();

        // 大招：落点开一次 26 格范围新星（中心 8 格秒杀，8~26 从 60% 渐变到 20%）
        if (this.isUltimate() && this.getOwner() instanceof net.minecraft.server.level.ServerPlayer sp
                && this.level() instanceof ServerLevel serverLevel) {
            com.ziyete.jiuwei.skill.SkillKit.iceNova(sp, serverLevel, pos);
            this.discard();
            return;
        }

        if (this.level() instanceof ServerLevel serverLevel) {
            serverLevel.sendParticles(ParticleTypes.SNOWFLAKE, pos.x, pos.y, pos.z, 40, 0.6D, 0.6D, 0.6D, 0.08D);
            serverLevel.sendParticles(ParticleTypes.ITEM_SNOWBALL, pos.x, pos.y, pos.z, 30, 0.5D, 0.5D, 0.5D, 0.12D);
        }
        this.level().playSound(null, this.blockPosition(), SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 1.0F, 1.1F);

        float scale = Math.max(1.0F, getScale());
        // 电极（紫夜冰锥）：麻痹范围固定 5 格；其它属性仍按体型缩放
        float radius = element == 3 ? 5.0F : (element == 1 ? 6.0F : 4.0F) * scale;

        // 增强爆炸：真实爆炸（不破坏方块）；大冰锥 scale 3 时范围和强度一起放大
        if (element == 1) {
            this.level().explode(this, pos.x, pos.y, pos.z, 3.0F * scale, Level.ExplosionInteraction.NONE);
        }

        float damage = getSkillDamage() > 0.0F ? getSkillDamage() : switch (element) {
            case 1 -> 12.0F;
            case 3 -> 9.0F;
            default -> 8.0F;
        };

        Entity owner = this.getOwner();
        for (LivingEntity living : this.level().getEntitiesOfClass(LivingEntity.class,
                new net.minecraft.world.phys.AABB(pos.x - radius, pos.y - radius, pos.z - radius,
                        pos.x + radius, pos.y + radius, pos.z + radius))) {
            if (living == owner) {
                continue;
            }
            if (owner instanceof Player p && living == p) {
                continue;
            }
            // 自己人（同队玩家 / 队友名下的九尾）不吃麻痹：友伤在伤害层就挡了，但 addEffect 是另一条路
            if (com.ziyete.jiuwei.link.SquadTeams.isAlly(
                    owner instanceof LivingEntity ol ? ol : null, living)) {
                continue;
            }
            living.addEffect(new MobEffectInstance(JiuweiMod.PARALYSIS.get(),
                    element == 1 ? 140 : 100, 0), owner);
            if (element == 4) {
                living.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 200, 2), owner);
                living.setTicksFrozen(Math.max(living.getTicksFrozen(), 120));
            }
            // 范围伤害：命中点周围也吃一部分（大冰锥的爆炸就该是大范围）
            if (element == 1 && scale > 1.2F) {
                living.hurt(this.damageSources().indirectMagic(this, owner), damage * 0.6F);
            }
        }

        // 施法者：范围外但命中处附近，获得加速回血
        if (owner instanceof Player player) {
            player.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 120, 2, true, true, true));
        }
        this.discard();
    }


    @Override
    public boolean isPickable() {
        return false;
    }
}


