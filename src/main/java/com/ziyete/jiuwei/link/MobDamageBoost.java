package com.ziyete.jiuwei.link;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Monster;
import net.minecraftforge.event.entity.living.LivingHurtEvent;

/**
 * 原版生物统一加强：所有原版敌对生物打玩家都按这里的表来结算，不再用原版那点个位数伤害。
 *
 * 口径（2026-12 需求）：
 * - 僵尸 30 点一下 -> 一块护甲板（150）5 下打碎
 * - 苦力怕 / 自爆幻翼 统一 60 点（两者必须一致）
 * - 其他原版敌对生物按"威胁度"给 15~80
 * - 只动命名空间为 minecraft 的生物，恐怖模组、TACZ 的自定义怪一律不碰
 */
public final class MobDamageBoost {

    /** 苦力怕 / 自爆幻翼的爆炸伤害：两边必须用同一个数 */
    public static final float BOOM = 60.0F;
    /** 僵尸一下 = 一块护甲板 5 下 */
    public static final float ZOMBIE_HIT = 30.0F;
    /** 没登记的原版敌对生物统一给这个 */
    public static final float DEFAULT_HOSTILE = 25.0F;

    private MobDamageBoost() {}

    /** 在 LivingHurtEvent 最前面调用：这一下是不是原版怪打的，是就按表重算 */
    public static void apply(LivingHurtEvent event) {
        DamageSource source = event.getSource();
        EntityType<?> type = attackerType(source);
        if (type == null) {
            return;
        }
        float amount = valueFor(type);
        if (amount > 0.0F) {
            event.setAmount(amount);
        }
    }

    /** 真正动手的那只原版敌对生物（箭/子弹/火球要顺着发射者找回去） */
    private static EntityType<?> attackerType(DamageSource source) {
        Entity entity = source.getEntity();
        if (entity == null) {
            entity = source.getDirectEntity();
        }
        if (entity == null) {
            return null;
        }
        // 投射物：直接实体是箭，真正的射手挂在 owner 上
        Entity direct = source.getDirectEntity();
        if (direct instanceof net.minecraft.world.entity.projectile.Projectile projectile
                && projectile.getOwner() instanceof LivingEntity shooter) {
            entity = shooter;
        }
        if (!(entity instanceof LivingEntity living)) {
            return null;
        }
        if (!(living instanceof Mob) || !(living instanceof Monster)) {
            return null;
        }
        return living.getType();
    }

    private static float valueFor(EntityType<?> type) {
        if (!"minecraft".equals(EntityType.getKey(type).getNamespace())) {
            return 0.0F;
        }
        if (type == EntityType.ZOMBIE || type == EntityType.HUSK || type == EntityType.DROWNED
                || type == EntityType.ZOMBIE_VILLAGER) {
            return ZOMBIE_HIT;
        }
        if (type == EntityType.SKELETON || type == EntityType.STRAY) {
            return ZOMBIE_HIT;
        }
        if (type == EntityType.WITHER_SKELETON) {
            return 35.0F;
        }
        if (type == EntityType.CREEPER) {
            return BOOM;
        }
        if (type == EntityType.SPIDER || type == EntityType.CAVE_SPIDER) {
            return 25.0F;
        }
        if (type == EntityType.ENDERMAN) {
            return 40.0F;
        }
        if (type == EntityType.PHANTOM) {
            return 25.0F;
        }
        if (type == EntityType.BLAZE) {
            return 30.0F;
        }
        if (type == EntityType.WITCH) {
            return 20.0F;
        }
        if (type == EntityType.PILLAGER || type == EntityType.VINDICATOR
                || type == EntityType.EVOKER || type == EntityType.ILLUSIONER
                || type == EntityType.VEX) {
            return 30.0F;
        }
        if (type == EntityType.RAVAGER) {
            return 45.0F;
        }
        if (type == EntityType.PIGLIN || type == EntityType.PIGLIN_BRUTE
                || type == EntityType.ZOMBIFIED_PIGLIN) {
            return 35.0F;
        }
        if (type == EntityType.HOGLIN || type == EntityType.ZOGLIN) {
            return 40.0F;
        }
        if (type == EntityType.SLIME || type == EntityType.MAGMA_CUBE) {
            return 20.0F;
        }
        if (type == EntityType.GUARDIAN || type == EntityType.ELDER_GUARDIAN) {
            return 25.0F;
        }
        if (type == EntityType.SHULKER) {
            return 20.0F;
        }
        if (type == EntityType.SILVERFISH || type == EntityType.ENDERMITE) {
            return 15.0F;
        }
        if (type == EntityType.WARDEN) {
            return 80.0F;
        }
        if (type == EntityType.WITHER) {
            return 60.0F;
        }
        if (type == EntityType.ENDER_DRAGON) {
            return 80.0F;
        }
        if (type == EntityType.GIANT) {
            return 60.0F;
        }
        return DEFAULT_HOSTILE;
    }
}
