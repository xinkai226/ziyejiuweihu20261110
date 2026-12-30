package com.ziyete.jiuwei.event;

import com.mojang.logging.LogUtils;
import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.LargeFireball;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.Snowball;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.ProjectileImpactEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.List;

/**
 * 0.4.142：投掷物改造
 *
 * 1) 火焰弹（Fire Charge）：右键丢出一颗恶魂同款大火球（LargeFireball，恶魂那条飞行轨迹），
 *    命中/落地时走我们自己的爆炸——**只伤人不破坏地形、不留火**，5 格内所有生物吃伤害，
 *    中心 200、边缘 60 线性衰减。消耗 1 个、0.5 秒冷却、创造模式不消耗。
 *
 * 2) 雪球：**玩家**丢出的雪球命中生物造成 200 伤害（所有生物，含队友和自己，按你的选择）；
 *    雪傀儡丢的雪球一律不动，仍是原版 0 伤害 / 对烈焰人 3。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class JiuweiThrowables {

    private static final org.slf4j.Logger LOG = LogUtils.getLogger();

    /** 打在我们自己那颗火焰弹上的标记 */
    public static final String TAG_THROWABLE_FIREBALL = "jiuwei:player_fireball";

    /** 火焰弹爆炸：中心伤害 / 边缘伤害 / 半径（格） */
    public static final float FIREBALL_DAMAGE_CENTER = 200.0F;
    public static final float FIREBALL_DAMAGE_EDGE = 60.0F;
    public static final double FIREBALL_RADIUS = 5.0D;
    /** 冷却 tick */
    private static final int FIRE_CHARGE_COOLDOWN = 10;
    /** 玩家雪球伤害 */
    public static final float PLAYER_SNOWBALL_DAMAGE = 200.0F;

    private static final boolean VERBOSE = Boolean.getBoolean("jiuwei.throwtest");

    private JiuweiThrowables() {}

    // ---------------------------------------------------------------- 火焰弹

    @SubscribeEvent
    public static void onUseFireCharge(PlayerInteractEvent.RightClickItem event) {
        ItemStack stack = event.getItemStack();
        if (stack.isEmpty() || !stack.is(Items.FIRE_CHARGE)) {
            return;
        }
        Player player = event.getEntity();
        // 两边都取消：客户端别播原版"点火"那套，服务端负责生成火球
        event.setCanceled(true);
        if (event.getLevel().isClientSide) {
            return;
        }
        if (player.getCooldowns().isOnCooldown(Items.FIRE_CHARGE)) {
            return;
        }
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        Vec3 view = player.getViewVector(1.0F);
        LargeFireball fireball = new LargeFireball(level, player, view.x, view.y, view.z, 1);
        fireball.setPos(player.getX() + view.x * 1.2D,
                player.getEyeY() - 0.15D + view.y * 1.2D,
                player.getZ() + view.z * 1.2D);
        fireball.getPersistentData().putBoolean(TAG_THROWABLE_FIREBALL, true);
        level.addFreshEntity(fireball);
        level.playSound(null, player.getX(), player.getEyeY(), player.getZ(),
                SoundEvents.GHAST_SHOOT, SoundSource.PLAYERS, 1.0F, 1.0F / (level.random.nextFloat() * 0.4F + 0.8F));
        player.getCooldowns().addCooldown(Items.FIRE_CHARGE, FIRE_CHARGE_COOLDOWN);
        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }
        player.swing(event.getHand(), true);
        if (VERBOSE) {
            LOG.info("[投掷测] 已生成火焰弹 id={} 位置=({}, {}, {}) 方向=({}, {}, {})",
                    fireball.getId(), fireball.getX(), fireball.getY(), fireball.getZ(), view.x, view.y, view.z);
        }
    }

    /**
     * 命中/落地：先拦下原版火球爆炸（会拆地形、留火），再走我们自己的"只伤人不拆地形"。
     * 只拦带标记的那颗，恶魂/烈焰人的火球照旧。
     */
    @SubscribeEvent
    public static void onFireballImpact(ProjectileImpactEvent event) {
        Projectile projectile = event.getProjectile();
        if (!(projectile instanceof LargeFireball fireball)
                || !fireball.getPersistentData().getBoolean(TAG_THROWABLE_FIREBALL)) {
            return;
        }
        event.setCanceled(true);
        if (fireball.level().isClientSide || !(fireball.level() instanceof ServerLevel level)) {
            return;
        }
        blastNoTerrain(level, fireball, event.getRayTraceResult().getLocation());
    }

    /** 兜底：万一某条路径没走 ProjectileImpactEvent 而是直接调了原版爆炸，这里也能拦住 */
    @SubscribeEvent
    public static void onExplosionStart(ExplosionEvent.Start event) {
        Entity source = event.getExplosion().getDirectSourceEntity();
        if (source == null || !source.getPersistentData().getBoolean(TAG_THROWABLE_FIREBALL)) {
            return;
        }
        event.setCanceled(true);
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        blastNoTerrain(level, source, new Vec3(source.getX(), source.getY(), source.getZ()));
    }

    private static void blastNoTerrain(ServerLevel level, Entity source, Vec3 at) {
        double x = at.x;
        double y = at.y;
        double z = at.z;
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, x, y, z, 1, 0.0D, 0.0D, 0.0D, 0.0D);
        level.sendParticles(ParticleTypes.EXPLOSION, x, y, z, 3, 0.6D, 0.6D, 0.6D, 0.0D);
        level.playSound(null, x, y, z, SoundEvents.GENERIC_EXPLODE, SoundSource.PLAYERS, 4.0F,
                (1.0F + (level.random.nextFloat() - level.random.nextFloat()) * 0.2F) * 0.7F);

        LivingEntity thrower = source instanceof Projectile pr && pr.getOwner() instanceof LivingEntity le ? le : null;
        DamageSource damage = level.damageSources().explosion(null, thrower);
        List<Entity> hit = level.getEntities(source, new AABB(x - FIREBALL_RADIUS, y - FIREBALL_RADIUS,
                z - FIREBALL_RADIUS, x + FIREBALL_RADIUS, y + FIREBALL_RADIUS, z + FIREBALL_RADIUS));
        int count = 0;
        for (Entity e : hit) {
            if (!(e instanceof LivingEntity living) || living.isSpectator()) {
                continue;
            }
            double dist = Math.sqrt(living.distanceToSqr(x, y, z));
            if (dist > FIREBALL_RADIUS) {
                continue;
            }
            double k = 1.0D - dist / FIREBALL_RADIUS;
            float amount = (float) (FIREBALL_DAMAGE_EDGE + (FIREBALL_DAMAGE_CENTER - FIREBALL_DAMAGE_EDGE) * k);
            float before = living.getHealth();
            boolean ok = living.hurt(damage, amount);
            if (VERBOSE) {
                LOG.info("[投掷测] 爆炸命中 {} 距离={} 期望={} 实际扣血={} 成功={}",
                        living.getName().getString(), String.format("%.2f", dist), amount,
                        String.format("%.1f", before - living.getHealth()), ok);
            }
            count++;
        }
        if (VERBOSE) {
            LOG.info("[投掷测] 爆炸结算完毕 位置=({}, {}, {}) 命中 {} 只生物", x, y, z, count);
        }
        source.discard();
    }

    // ---------------------------------------------------------------- 雪球

    @SubscribeEvent
    public static void onSnowballHit(ProjectileImpactEvent event) {
        if (!(event.getProjectile() instanceof Snowball snowball)) {
            return;
        }
        if (snowball.level().isClientSide) {
            return;
        }
        // 雪傀儡丢的雪球：原版口径，一律不加伤害
        if (!(snowball.getOwner() instanceof Player owner)) {
            if (VERBOSE) {
                LOG.info("[投掷测] 雪球不是玩家丢的（owner={}），走原版",
                        snowball.getOwner() == null ? "null" : snowball.getOwner().getName().getString());
            }
            return;
        }
        if (!(event.getRayTraceResult() instanceof EntityHitResult ehr)) {
            return;
        }
        if (!(ehr.getEntity() instanceof LivingEntity target) || target.isSpectator()) {
            return;
        }
        float before = target.getHealth();
        boolean ok = target.hurt(owner.damageSources().thrown(snowball, owner), PLAYER_SNOWBALL_DAMAGE);
        if (VERBOSE) {
            LOG.info("[投掷测] 雪球命中 {} 期望={} 实际扣血={} 成功={} 剩余={}/{}",
                    target.getName().getString(), PLAYER_SNOWBALL_DAMAGE,
                    String.format("%.1f", before - target.getHealth()), ok,
                    String.format("%.1f", target.getHealth()), target.getMaxHealth());
        }
    }
}
