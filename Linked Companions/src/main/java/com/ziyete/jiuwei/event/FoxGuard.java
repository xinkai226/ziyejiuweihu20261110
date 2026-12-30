package com.ziyete.jiuwei.event;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 未链接的九尾 = 真无敌（事件层兜底）。
 *
 * 光靠实体自己的 hurt / isInvulnerableTo 还不够：恐怖、尸潮这类模组会
 * 直接对着事件改数值（LivingDamageEvent.setAmount），或者用自己注册的
 * 伤害类型（以前挂在 bypasses_invulnerability 标签上就漏过去了）。
 * 这里在四个伤害节点上统一拦：只有 /kill、掉虚空、越界放行，别的一律取消并补满血。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class FoxGuard {

    private FoxGuard() {}

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onAttack(LivingAttackEvent event) {
        if (blocked(event.getEntity(), event.getSource())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onHurt(LivingHurtEvent event) {
        if (blocked(event.getEntity(), event.getSource())) {
            event.setAmount(0.0F);
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onDamage(LivingDamageEvent event) {
        if (blocked(event.getEntity(), event.getSource())) {
            event.setAmount(0.0F);
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onDeath(LivingDeathEvent event) {
        if (blocked(event.getEntity(), event.getSource())) {
            JiuweiFoxEntity fox = (JiuweiFoxEntity) event.getEntity();
            fox.setHealth(fox.getMaxHealth());
            event.setCanceled(true);
        }
    }

    private static boolean blocked(Entity entity, DamageSource source) {
        if (!(entity instanceof JiuweiFoxEntity fox)) {
            return false;
        }
        if (fox.level().isClientSide || !fox.isAlive()) {
            return false;
        }
        if (JiuweiFoxEntity.hardRemoval(source)) {
            return false;
        }
        if (fox.isLinkActive()) {
            return false;
        }
        // 0.6.16：没合体时只免「PvE / 环境」；敌方玩家阵营（PVP 开）照样能打掉血，
        // 否则事件层会把它当全无敌兜住，实体层的放行就白做了
        if (fox.allowPlayerSideHit(source)) {
            return false;
        }
        fox.setHealth(fox.getMaxHealth());
        return true;
    }
}
