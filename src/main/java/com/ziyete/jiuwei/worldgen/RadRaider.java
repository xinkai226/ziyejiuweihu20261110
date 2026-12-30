package com.ziyete.jiuwei.worldgen;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Pillager;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.projectile.LargeFireball;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * 辐射维度里的劫掠者枪手。
 *
 * <p>原版掠夺者只会用弩，这里把它们的开火接管过来，好处是完全可控：
 * <ul>
 *   <li>手持：装了 TACZ 就塞一把 TACZ 枪（纯外观，NPC 不走 TACZ 的开火逻辑），
 *       没装 TACZ 就手持弩；两种情况玩家看到的都是"举着枪";</li>
 *   <li>开火：每 8 tick 射一发（伤害 25，带击退），打完 {@value #MAG_SIZE} 发停
 *       {@value #RELOAD_TICKS} tick —— 这就是"换弹假象"，且不消耗任何弹药；</li>
 *   <li>每批最多 2 只「RPG 掷弹兵」：每 {@value #RPG_INTERVAL_SECONDS} 秒甩一发爆炸火球。</li>
 * </ul>
 */
public final class RadRaider {

    /** 一个"弹匣"打多少发 */
    public static final int MAG_SIZE = 30;
    /** 换弹停顿（tick） */
    public static final int RELOAD_TICKS = 25;
    /** 连发间隔（tick） */
    public static final int SHOT_TICKS = 8;
    /** 单发伤害 */
    public static final float SHOT_DAMAGE = 25.0F;
    /** 射程 */
    public static final double RANGE = 30.0D;
    /** RPG 间隔（秒） */
    public static final int RPG_INTERVAL_SECONDS = 8;
    /** RPG 爆炸强度 */
    public static final int RPG_EXPLOSION = 2;

    private static final String TAG_SHOOTER = "jiuwei:rad_shooter";
    private static final String TAG_RPG = "jiuwei:rad_rpg";
    private static final String TAG_NEXT = "jiuwei:rad_next_shot";
    private static final String TAG_BURST = "jiuwei:rad_burst";
    private static final ResourceLocation TACZ_GUN_ID =
            new ResourceLocation("tacz", "modern_kinetic_gun");
    /** TACZ 里比较通用的枪 id；枪包里没有这把也不会崩，最多渲染成空手 */
    private static final String TACZ_DEFAULT_GUN = "tacz:ak47";

    private RadRaider() {}

    // ===== 装备 =====

    /** 普通枪手 */
    public static void equipShooter(Mob mob) {
        com.ziyete.jiuwei.port.PD.of(mob).putBoolean(TAG_SHOOTER, true);
        com.ziyete.jiuwei.port.PD.of(mob).putBoolean(TAG_RPG, false);
        com.ziyete.jiuwei.port.PD.of(mob).putInt(TAG_BURST, 0);
        mob.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, gunStack());
        // 手上那把枪永不掉落：TACZ 的枪物品掉进玩家背包会缺数据报错，直接消失在尸体上
        mob.setDropChance(net.minecraft.world.entity.EquipmentSlot.MAINHAND, 0.0F);
    }

    /** RPG 掷弹兵：外观也是一把"筒"，开火换成爆炸火球 */
    public static void equipRpg(Mob mob) {
        com.ziyete.jiuwei.port.PD.of(mob).putBoolean(TAG_SHOOTER, true);
        com.ziyete.jiuwei.port.PD.of(mob).putBoolean(TAG_RPG, true);
        ItemStack visual = gunStack();
        visual.setHoverName(net.minecraft.network.chat.Component.literal("§6RPG"));
        mob.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, visual);
        mob.setDropChance(net.minecraft.world.entity.EquipmentSlot.MAINHAND, 0.0F);
    }

    /**
     * 手里那把"枪"：优先 TACZ 的枪物品（只塞 GunId，让客户端按枪械模型渲染），
     * TACZ 没装就退回原版弩。
     */
    private static ItemStack gunStack() {
        Item tacz = BuiltInRegistries.ITEM.get(TACZ_GUN_ID);
        if (tacz != Items.AIR) {
            try {
                ItemStack stack = new ItemStack(tacz);
                CompoundTag tag = stack.getOrCreateTag();
                tag.putString("GunId", TACZ_DEFAULT_GUN);
                tag.putString("GunCurrentAmmoCount", "30");
                tag.putBoolean("HasBulletInBarrel", true);
                return stack;
            } catch (Throwable ignored) {
                // 万一 TACZ 改了 NBT 结构，退回弩，不让整批怪刷不出来
            }
        }
        return new ItemStack(Items.CROSSBOW);
    }

    // ===== 开火 =====

    /** 每 tick 由维度 tick 调用（内部自己限流到每 4 tick 一次） */
    public static void tick(ServerLevel level) {
        long now = level.getGameTime();
        if (now % 4L != 0L) {
            return;
        }
        for (ServerPlayer target : level.players()) {
            if (target.isSpectator() || !target.isAlive()) {
                continue;
            }
            // TAG_NEXT 自己会把同一只怪重复遍历挡掉，所以这里按玩家圈怪即可
            for (Pillager pillager : level.getEntitiesOfClass(Pillager.class,
                    target.getBoundingBox().inflate(RANGE))) {
                CompoundTag tag = com.ziyete.jiuwei.port.PD.of(pillager);
                if (!tag.getBoolean(TAG_SHOOTER) || !pillager.isAlive()) {
                    continue;
                }
                if (pillager.distanceTo(target) > RANGE) {
                    continue;
                }
                long next = tag.getLong(TAG_NEXT);
                if (now < next) {
                    continue;
                }
                if (tag.getBoolean(TAG_RPG)) {
                    shootFireball(level, pillager, target);
                    tag.putLong(TAG_NEXT, now + RPG_INTERVAL_SECONDS * 20L);
                    continue;
                }
                shootArrow(level, pillager, target);
                int burst = tag.getInt(TAG_BURST) + 1;
                if (burst >= MAG_SIZE) {
                    // 弹匣打空：停一下再打，"换弹"假象
                    tag.putInt(TAG_BURST, 0);
                    tag.putLong(TAG_NEXT, now + RELOAD_TICKS);
                } else {
                    tag.putInt(TAG_BURST, burst);
                    tag.putLong(TAG_NEXT, now + SHOT_TICKS);
                }
            }
        }
    }

    private static void shootArrow(ServerLevel level, Pillager shooter, ServerPlayer target) {
        Arrow arrow = new Arrow(level, shooter);
        double dx = target.getX() - shooter.getX();
        double dy = target.getEyeY() - shooter.getEyeY();
        double dz = target.getZ() - shooter.getZ();
        arrow.setPos(shooter.getX(), shooter.getEyeY() - 0.2D, shooter.getZ());
        arrow.shoot(dx, dy, dz, 1.6F, 3.0F);
        arrow.setBaseDamage(SHOT_DAMAGE);
        arrow.setKnockback(1);
        arrow.setCritArrow(true);
        level.addFreshEntity(arrow);
    }

    private static void shootFireball(ServerLevel level, Pillager shooter, ServerPlayer target) {
        double dx = target.getX() - shooter.getX();
        double dy = target.getY(0.4D) - shooter.getEyeY();
        double dz = target.getZ() - shooter.getZ();
        LargeFireball ball = new LargeFireball(level, shooter, dx, dy, dz, RPG_EXPLOSION);
        ball.setPos(shooter.getX(), shooter.getEyeY() - 0.2D, shooter.getZ());
        level.addFreshEntity(ball);
    }
}
