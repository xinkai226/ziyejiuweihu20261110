package com.ziyete.jiuwei.effect;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.link.TrueDamage;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.lang.reflect.Method;

/**
 * 麻痹的实际控制层（0.6.10 重做）：
 *
 * <ul>
 *   <li><b>非玩家生物</b>：整段时间原地不动（关 AI + 清零位移），麻痹结束的那一刻
 *       吃一发真伤 —— 普通 15% 最大生命，泡在水里 30%。</li>
 *   <li><b>玩家</b>：物品栏槽位被锁住（不能切枪/切物品），正在拉弓或拉弩会被直接放出去
 *       （等于立刻射出），也没法拉新的；TACZ 枪械每 4 tick 取消一次换弹。
 *       面板、背包照常能开。</li>
 * </ul>
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ParalysisControl {

    private static final String TAG_FROZEN = "jiuwei:para_frozen";
    private static final String TAG_OLD_NOAI = "jiuwei:para_old_noai";
    private static final String TAG_SLOT = "jiuwei:para_slot";

    /** 麻痹结束时：普通 15% / 水里 30% 最大生命 */
    private static final float EXPIRE_PCT = 0.15F;
    private static final float EXPIRE_PCT_WATER = 0.30F;

    /** TACZ 换弹取消（反射，没装 tacz 就跳过） */
    private static Method mFromLiving;
    private static Method mCancelReload;
    /** TACZ 走火（麻痹期间把弹匣打空） */
    private static Method mFromLivingOp;
    private static Method mShoot;
    private static boolean taczReady;

    private ParalysisControl() {}

    @SubscribeEvent
    public static void onLivingTick(LivingEvent.LivingTickEvent event) {
        LivingEntity living = event.getEntity();
        if (living == null || living.level().isClientSide) {
            return;
        }
        if (living instanceof ServerPlayer player) {
            tickPlayer(player);
            return;
        }
        tickMob(living);
    }

    /** 玩家：锁槽位、放弓、断换弹 */
    private static void tickPlayer(ServerPlayer player) {
        CompoundTag data = player.getPersistentData();
        if (!player.hasEffect(JiuweiMod.PARALYSIS.get())) {
            if (data.contains(TAG_SLOT)) {
                data.remove(TAG_SLOT);
            }
            return;
        }
        // 物品栏槽位锁死：只能用麻痹开始时手里那格
        if (!data.contains(TAG_SLOT)) {
            data.putInt(TAG_SLOT, player.getInventory().selected);
        }
        int locked = data.getInt(TAG_SLOT);
        if (player.getInventory().selected != locked) {
            player.getInventory().selected = locked;
            player.connection.send(new ClientboundSetCarriedItemPacket(locked));
        }
        // 正在拉弓 / 拉弩：直接放出去（等于立刻射击），不给继续蓄力
        if (player.isUsingItem()) {
            ItemStack use = player.getUseItem();
            if (use.getItem() instanceof BowItem || use.getItem() instanceof CrossbowItem) {
                player.releaseUsingItem();
            }
        }
        // 枪械（TACZ）：子弹自己往外打，一直打到弹匣空；同时不许换弹补
        if (player.tickCount % 2 == 0) {
            cancelTaczReload(player);
            sprayTacz(player);
        }
    }

    /** 麻痹期间近战不能攻击（左键打生物直接取消） */
    @SubscribeEvent
    public static void onAttack(net.minecraftforge.event.entity.player.AttackEntityEvent event) {
        Player player = event.getEntity();
        if (player == null || player.level().isClientSide) {
            return;
        }
        if (player.hasEffect(JiuweiMod.PARALYSIS.get())) {
            event.setCanceled(true);
        }
    }

    /** 麻痹期间也挖不了方块：左键起手就拦住（客户端 + 服务端都拦，进度条根本不涨） */
    @SubscribeEvent
    public static void onLeftClickBlock(net.minecraftforge.event.entity.player.PlayerInteractEvent.LeftClickBlock event) {
        Player player = event.getEntity();
        if (player == null) {
            return;
        }
        if (!player.hasEffect(JiuweiMod.PARALYSIS.get())) {
            return;
        }
        event.setUseBlock(net.minecraftforge.eventbus.api.Event.Result.DENY);
        event.setUseItem(net.minecraftforge.eventbus.api.Event.Result.DENY);
        event.setCanceled(true);
    }

    /** 兜底：真的挖到最后一刻也判掉（防止别的模组/宏跳过起手事件） */
    @SubscribeEvent
    public static void onBreakBlock(net.minecraftforge.event.level.BlockEvent.BreakEvent event) {
        Player player = event.getPlayer();
        if (player != null && player.hasEffect(JiuweiMod.PARALYSIS.get())) {
            event.setCanceled(true);
        }
    }

    /**
     * 麻痹的"走火"：主手拿着 TACZ 枪就一直扣扳机，把弹匣里的子弹全部打出去，
     * 打空就停（换弹被 cancelReload 堵着，所以补不回来）。
     */
    private static void sprayTacz(ServerPlayer player) {
        try {
            if (!com.ziyete.jiuwei.item.TaczLink.available()) {
                return;
            }
            ItemStack gun = player.getMainHandItem();
            if (com.ziyete.jiuwei.item.TaczLink.gunIdOf(gun) == null) {
                return;
            }
            if (com.ziyete.jiuwei.item.TaczLink.currentAmmo(gun) <= 0) {
                return;
            }
            if (mShoot == null) {
                Class<?> op = Class.forName("com.tacz.guns.api.entity.IGunOperator");
                mFromLivingOp = op.getMethod("fromLivingEntity", LivingEntity.class);
                mShoot = op.getMethod("shoot", java.util.function.Supplier.class,
                        java.util.function.Supplier.class);
            }
            Object operator = mFromLivingOp.invoke(null, player);
            if (operator == null) {
                return;
            }
            mShoot.invoke(operator,
                    (java.util.function.Supplier<Float>) () -> 0.0F,
                    (java.util.function.Supplier<Float>) () -> 1.0F);
        } catch (Throwable ignored) {
            // 没装 TACZ / 枪型不支持：跳过
        }
    }

    /** 生物：原地定住，结束时补麻痹伤害 */
    private static void tickMob(LivingEntity living) {
        CompoundTag data = living.getPersistentData();
        boolean paralyzed = living.hasEffect(JiuweiMod.PARALYSIS.get());
        if (paralyzed) {
            if (!data.getBoolean(TAG_FROZEN)) {
                data.putBoolean(TAG_FROZEN, true);
                if (living instanceof Mob mob) {
                    data.putBoolean(TAG_OLD_NOAI, mob.isNoAi());
                    mob.setNoAi(true);
                }
            }
            // 站桩：位移清零、导航停掉、朝向也别飘
            living.setDeltaMovement(0.0D, Math.min(0.0D, living.getDeltaMovement().y), 0.0D);
            living.xxa = 0.0F;
            living.zza = 0.0F;
            if (living instanceof Mob mob) {
                mob.getNavigation().stop();
                mob.setTarget(null);
            }
            return;
        }
        if (!data.getBoolean(TAG_FROZEN)) {
            return;
        }
        // 麻痹结束：恢复 AI，然后吃一发 15% / 30% 最大生命的真伤
        data.putBoolean(TAG_FROZEN, false);
        if (living instanceof Mob mob) {
            mob.setNoAi(data.getBoolean(TAG_OLD_NOAI));
        }
        data.remove(TAG_OLD_NOAI);
        float pct = living.isInWater() ? EXPIRE_PCT_WATER : EXPIRE_PCT;
        float amount = living.getMaxHealth() * pct;
        if (amount <= 0.0F) {
            return;
        }
        amount = Math.min(amount, Math.max(1.0F, living.getHealth()));
        TrueDamage.hit(living, amount, living.damageSources().magic());
    }

    /** 麻痹期间不许开始拉弓 / 拉弩（食物、药水、面板照常） */
    @SubscribeEvent
    public static void onUseStart(LivingEntityUseItemEvent.Start event) {
        LivingEntity living = event.getEntity();
        if (living == null || living.level().isClientSide) {
            return;
        }
        if (!living.hasEffect(JiuweiMod.PARALYSIS.get())) {
            return;
        }
        ItemStack stack = event.getItem();
        if (stack.getItem() instanceof BowItem || stack.getItem() instanceof CrossbowItem) {
            event.setCanceled(true);
        }
    }

    /** 麻痹期间也不许用右键把弓/弩"端起来" */
    @SubscribeEvent
    public static void onPlayerRightClick(net.minecraftforge.event.entity.player.PlayerInteractEvent.RightClickItem event) {
        Player player = event.getEntity();
        if (player == null || player.level().isClientSide) {
            return;
        }
        if (!player.hasEffect(JiuweiMod.PARALYSIS.get())) {
            return;
        }
        ItemStack stack = event.getItemStack();
        if (stack.getItem() instanceof BowItem || stack.getItem() instanceof CrossbowItem) {
            event.setCanceled(true);
        }
    }

    /** 反射调用 tacz 的 IGunOperator.cancelReload()：没装 tacz 时静默跳过 */
    public static void cancelTaczReload(LivingEntity living) {
        try {
            if (!taczReady) {
                Class<?> op = Class.forName("com.tacz.guns.api.entity.IGunOperator");
                mFromLiving = op.getMethod("fromLivingEntity", LivingEntity.class);
                mCancelReload = op.getMethod("cancelReload");
                taczReady = true;
            }
            Object operator = mFromLiving.invoke(null, living);
            if (operator != null) {
                mCancelReload.invoke(operator);
            }
        } catch (Throwable ignored) {
            // 没装 TACZ / 版本不一致：什么都不做
        }
    }
}
