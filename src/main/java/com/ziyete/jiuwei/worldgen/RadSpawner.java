package com.ziyete.jiuwei.worldgen;

import com.ziyete.jiuwei.command.JiuweiCommands;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.monster.Skeleton;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

import java.util.List;

/**
 * 辐射图的怪物密度控制。
 *
 * <p>规则：
 * <ul>
 *   <li>只在玩家周围刷：每批落在玩家 16~36 格的环上，不会跑到地图另一头；</li>
 *   <li>按"附近还差几只"补：48 格内目标 18 只，每次最多补 4 只，10 秒一批；</li>
 *   <li>离所有玩家超过 120 格的怪直接清掉，避免怪物在没人处堆积；</li>
 *   <li>强度分两档：辐射圈内是"满装怪"（全套下界合金甲 + 保护 IV、双倍血、双倍伤害、提速），
 *       圈外只做基础强化（伤害 ×1.5、速度 ×1.2），安全区不至于完全没压力。</li>
 * </ul>
 */
public final class RadSpawner {

    /** 统计"附近有多少怪"的半径 */
    public static final int NEAR = 48;
    /** 离所有玩家超过这个距离就清掉 */
    public static final int CLEAR = 120;
    /** 每个玩家附近的目标数量 */
    public static final int TARGET = 22;
    /** 一批最多补几只 */
    public static final int BATCH = 5;
    /** 两批之间的间隔（tick） */
    public static final long INTERVAL = 200L;

    private static long nextBatch;

    private RadSpawner() {}

    public static void tick(ServerLevel level) {
        if (!level.dimension().equals(JiuweiCommands.RAD_DIM)) {
            return;
        }
        long now = level.getGameTime();
        if (now < nextBatch) {
            return;
        }
        nextBatch = now + INTERVAL;

        List<ServerPlayer> players = level.players();
        if (players.isEmpty()) {
            return;
        }
        RandomSource rnd = level.random;

        // 1) 离人太远的清掉（劫掠者枪队也一并清，它们会重新按小队刷）
        for (Monster mob : level.getEntitiesOfClass(Monster.class, RadMapReset.roundBox())) {
            double best = Double.MAX_VALUE;
            for (ServerPlayer player : players) {
                best = Math.min(best, player.distanceToSqr(mob));
            }
            if (best > (double) CLEAR * CLEAR) {
                mob.discard();
            }
        }

        // 2) 每个玩家附近不足就补
        for (ServerPlayer player : players) {
            AABB box = player.getBoundingBox().inflate(NEAR);
            int have = level.getEntitiesOfClass(Monster.class, box).size();
            int need = Math.min(BATCH, TARGET - have);
            for (int i = 0; i < need; i++) {
                spawnOne(level, player, rnd);
            }
        }
    }

    /** 在玩家周围环上随机刷一只（僵尸 / 小白 / 苦力怕，比例 6:3:2） */
    private static void spawnOne(ServerLevel level, ServerPlayer player, RandomSource rnd) {
        int roll = rnd.nextInt(11);
        EntityType<? extends Monster> type = roll < 6 ? EntityType.ZOMBIE
                : (roll < 9 ? EntityType.SKELETON : EntityType.CREEPER);
        double angle = rnd.nextDouble() * Math.PI * 2.0D;
        double dist = 16.0D + rnd.nextDouble() * 20.0D;
        int x = (int) Math.floor(player.getX() + Math.cos(angle) * dist);
        int z = (int) Math.floor(player.getZ() + Math.sin(angle) * dist);
        // 平台边界按"当前轮原点"算（每轮地图整体平移，不能用写死的世界坐标）
        int lx = x - RadiationChunkGenerator.originX();
        int lz = z - RadiationChunkGenerator.originZ();
        if (lx <= -380 || lx >= 379 || lz <= -380 || lz >= 379) {
            return; // 别把怪刷进边界墙里
        }
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        Monster mob = type.create(level);
        if (mob == null) {
            return;
        }
        mob.moveTo(x + 0.5D, (double) y, z + 0.5D, rnd.nextFloat() * 360.0F, 0.0F);
        boolean inZone = RadiationZone.isInZone(x, z);
        applyStrength(mob, inZone, rnd);
        level.addFreshEntity(mob);
    }

    private static void applyStrength(Monster mob, boolean inZone, RandomSource rnd) {
        // 0.6.0 把圈内强度再抬一档：伤害 ×2.4、血 ×3.2、提速 ×1.35，并给僵尸发铁剑、小白换铁剑级近战
        double dmg = inZone ? 2.4D : 1.6D;
        double spd = inZone ? 1.35D : 1.2D;
        var attack = mob.getAttribute(Attributes.ATTACK_DAMAGE);
        if (attack != null) {
            attack.setBaseValue(attack.getBaseValue() * dmg);
        }
        var speed = mob.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null) {
            speed.setBaseValue(speed.getBaseValue() * spd);
        }
            if (inZone) {
                var hp = mob.getAttribute(Attributes.MAX_HEALTH);
                if (hp != null) {
                    hp.setBaseValue(hp.getBaseValue() * 3.2D);
                    mob.setHealth((float) hp.getBaseValue());
                }
                if (mob instanceof Zombie zombie) {
                    zombie.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
                    zombie.setDropChance(EquipmentSlot.MAINHAND, 0.04F);
                }
                if (mob instanceof Skeleton skeleton) {
                    skeleton.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
                }
                // 全套下界合金甲 + 保护 IV（僵尸、小白）
                if (mob instanceof Zombie || mob instanceof Skeleton) {
                    fullNetherite(mob);
                }
                // 抗火：白天站在太阳下也不烧（维度里没有云，阳光是直射的）
                mob.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                        net.minecraft.world.effect.MobEffects.FIRE_RESISTANCE, 1200, 0, false, false));
                mob.setCustomName(net.minecraft.network.chat.Component.literal("§5辐射变异体"));
                mob.setCustomNameVisible(false);
            }
    }

    /** 四件下界合金 + 保护 IV，掉落率归零（不然玩家刷一趟全是合金甲） */
    private static void fullNetherite(LivingEntity mob) {
        equip(mob, EquipmentSlot.HEAD, Items.NETHERITE_HELMET);
        equip(mob, EquipmentSlot.CHEST, Items.NETHERITE_CHESTPLATE);
        equip(mob, EquipmentSlot.LEGS, Items.NETHERITE_LEGGINGS);
        equip(mob, EquipmentSlot.FEET, Items.NETHERITE_BOOTS);
    }

    private static void equip(LivingEntity mob, EquipmentSlot slot, net.minecraft.world.item.Item item) {
        ItemStack stack = new ItemStack(item);
        stack.enchant(Enchantments.ALL_DAMAGE_PROTECTION, 4);
        mob.setItemSlot(slot, stack);
        if (mob instanceof Mob asMob) {
            asMob.setDropChance(slot, 0.0F);
        }
    }

    /** 让外部（例如劫掠者小队）也能用同一套强化 */
    public static void buffRaider(Mob mob, boolean inZone) {
        if (!inZone) {
            return;
        }
        var hp = mob.getAttribute(Attributes.MAX_HEALTH);
        if (hp != null) {
            hp.setBaseValue(hp.getBaseValue() * 1.8D);
            mob.setHealth((float) hp.getBaseValue());
        }
        var dmg = mob.getAttribute(Attributes.ATTACK_DAMAGE);
        if (dmg != null) {
            dmg.setBaseValue(dmg.getBaseValue() * 1.5D);
        }
    }
}
