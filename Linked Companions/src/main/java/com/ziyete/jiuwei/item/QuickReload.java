package com.ziyete.jiuwei.item;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 快手（原「快速换弹」已并入快手，只保留快手这一个名字）。
 *
 * 效果：换弹 / 拉栓 / 拉弓 / 弩装填的耗时直接砍掉 95%（时间变成 5%，也就是 20 倍速）。
 * 装护甲板 / 进食仍然是 +20%（老快手的附带效果，没跟着一起放大）。
 *
 * - 弓 / 弩：拉弓进度就是 LivingEntity.useItemRemainingTicks，服务端每 tick 推进 1+19 tick，
 *   客户端也必须同步推进，否则玩家只看到「判定快、动画不快」。
 * - TACZ：每 tick 用 ShooterDataHolder.reloadTimestamp + 弹匣时长 重算倒计时，
 *   改 ReloadState.countDown 会被当场覆盖（旧写法无效），所以这里每 5 tick 把起点提前 250ms×19。
 * - TACZ 拉栓同理改 boltTimestamp。
 * 全部反射调，未装 tacz 也不影响。
 */
public final class QuickReload {

    /** 时间直接砍掉 95%（0.95 = 耗时只剩 5%） */
    public static final double TIME_CUT = 0.95;
    /** 折算出来的速度倍率：20 倍 */
    public static final double SPEED_FACTOR = 1.0D / (1.0D - TIME_CUT);
    /** 每 tick 要多推进的进度：19 tick（1 + 19 = 20 倍） */
    public static final double EXTRA_PER_TICK = SPEED_FACTOR - 1.0D;
    /** 装护甲板 / 进食的额外推进（沿用老快手的 +20%） */
    public static final double PLATE_EXTRA = 0.20D;
    /** 单 tick 最多一次扣多少（防止数值异常） */
    private static final int MAX_CUT_PER_TICK = 24;

    private static boolean ready;
    private static Method mFromLiving;
    private static Method mGetState;
    private static Method mGetType;
    private static Method mIsReloading;
    private static Method mGetDataHolder;
    private static Field fUseRemaining;
    private static Method mGetIsBolting;
    private static Field fBoltTimestamp;
    private static Field fReloadTimestamp;

    /** 加速零头，攒够 1 tick 才扣一格（弓弩进度是整 tick 的，不能一次扣 0.9） */
    private static final Map<UUID, Double> SERVER_BUF = new ConcurrentHashMap<>();
    private static double clientBuf = 0.0;

    private QuickReload() {}

    private static void init() {
        if (ready) {
            return;
        }
        ready = true;
        try {
            Class<?> op = Class.forName("com.tacz.guns.api.entity.IGunOperator");
            Class<?> state = Class.forName("com.tacz.guns.api.entity.ReloadState");
            Class<?> type = Class.forName("com.tacz.guns.api.entity.ReloadState$StateType");
            mFromLiving = op.getMethod("fromLivingEntity", LivingEntity.class);
            mGetState = op.getMethod("getSynReloadState");
            mGetType = state.getMethod("getStateType");
            mIsReloading = type.getMethod("isReloading");
            mGetDataHolder = op.getMethod("getDataHolder");
        } catch (Throwable ignored) {
            mFromLiving = null;
            mGetState = null;
            mGetType = null;
            mIsReloading = null;
            mGetDataHolder = null;
        }
        try {
            fUseRemaining = LivingEntity.class.getDeclaredField("useItemRemainingTicks");
            fUseRemaining.setAccessible(true);
        } catch (Throwable ignored) {
            fUseRemaining = null;
        }
        try {
            Class<?> op = Class.forName("com.tacz.guns.api.entity.IGunOperator");
            mGetIsBolting = op.getMethod("getSynIsBolting");
            Class<?> holder = Class.forName("com.tacz.guns.entity.shooter.ShooterDataHolder");
            fBoltTimestamp = holder.getField("boltTimestamp");
            fReloadTimestamp = holder.getField("reloadTimestamp");
        } catch (Throwable ignored) {
            mGetIsBolting = null;
            fBoltTimestamp = null;
            fReloadTimestamp = null;
        }
    }

    /**
     * 有没有快手：铭刻过快手，或者旧存档里还带着「快速换弹」附魔（合并后两者等价，都按 95%）。
     * 「快速换弹」这个名字已经不再出现在界面里，但旧附魔书 / 旧装备上的附魔仍然生效。
     */
    public static boolean hasQuick(ItemStack stack, boolean quickHand) {
        return quickHand || QuickBooks.quickReloadLevel(stack) > 0;
    }

    /** TACZ 此刻是不是在换弹 / 拉栓（这类动作不经过 isUsingItem，破甲疾要靠它判断） */
    public static boolean isTaczBusy(net.minecraft.world.entity.LivingEntity entity) {
        init();
        if (mFromLiving == null) {
            return false;
        }
        try {
            Object op = mFromLiving.invoke(null, entity);
            if (op == null) {
                return false;
            }
            if (mGetState != null) {
                Object state = mGetState.invoke(op);
                Object type = state == null ? null : mGetType.invoke(state);
                if (type != null && Boolean.TRUE.equals(mIsReloading.invoke(type))) {
                    return true;
                }
            }
            return mGetIsBolting != null && Boolean.TRUE.equals(mGetIsBolting.invoke(op));
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 把「正在使用剩余 tick」往前提 amount */
    public static void reduceUseTicks(LivingEntity entity, int amount) {
        init();
        if (fUseRemaining == null || amount <= 0) {
            return;
        }
        try {
            int left = fUseRemaining.getInt(entity);
            if (left > 0) {
                fUseRemaining.setInt(entity, Math.max(0, left - amount));
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * 每 tick 调一次：按 rate 累积并推进拉弓 / 使用进度。
     * 快手是 rate = 19（每 tick 推进 20 tick，耗时变 5%）；
     * 进度只能整 tick 扣，所以用小数累积，攒满 1 才扣一格，平均速率精确又不跳帧。
     */
    public static void accelerateUse(LivingEntity entity, double rate) {
        init();
        if (fUseRemaining == null || rate <= 0) {
            return;
        }
        if (entity.level().isClientSide) {
            clientBuf += rate;
            int cut = (int) Math.floor(clientBuf);
            if (cut > 0) {
                clientBuf -= cut;
                reduceUseTicks(entity, Math.min(cut, MAX_CUT_PER_TICK));
            }
            return;
        }
        UUID id = entity.getUUID();
        double buf = SERVER_BUF.getOrDefault(id, 0.0) + rate;
        int cut = (int) Math.floor(buf);
        if (cut > 0) {
            buf -= cut;
            reduceUseTicks(entity, Math.min(cut, MAX_CUT_PER_TICK));
        }
        SERVER_BUF.put(id, buf);
    }

    /** 松手 / 换物品 / 停用时要清零头，否则下次使用会瞬间多扣一格 */
    public static void resetAccelerate(ServerPlayer player) {
        SERVER_BUF.remove(player.getUUID());
    }

    public static void resetAccelerateClient() {
        clientBuf = 0.0;
    }

    public static void tick(ServerPlayer player) {
        init();
        boolean quickHand = com.ziyete.jiuwei.link.ArmorPlates.hasQuickHand(player);
        ItemStack held = player.isUsingItem() ? player.getUseItem() : player.getMainHandItem();
        boolean quick = hasQuick(held, quickHand);

        if (player.isUsingItem()) {
            boolean bowLike = held.getItem() instanceof BowItem || held.getItem() instanceof CrossbowItem;
            if (bowLike && quick) {
                accelerateUse(player, EXTRA_PER_TICK);
            } else if (quickHand) {
                // 快手顺带：装护甲板 / 吃东西快 20%
                accelerateUse(player, PLATE_EXTRA);
            }
        } else {
            resetAccelerate(player);
        }

        // TACZ：换弹 / 拉栓（每 5 tick 前移 250ms×19 = 4750ms，耗时只剩 5%）
        if (!quick || mFromLiving == null || player.tickCount % 5 != 0) {
            return;
        }
        long step = (long) (250.0 * EXTRA_PER_TICK);
        if (step <= 0) {
            return;
        }
        try {
            Object op = mFromLiving.invoke(null, player);
            if (op == null) {
                return;
            }
            Object holder = mGetDataHolder == null ? null : mGetDataHolder.invoke(op);
            if (holder == null) {
                return;
            }
            Object state = mGetState.invoke(op);
            Object type = state == null ? null : mGetType.invoke(state);
            boolean reloading = type != null && Boolean.TRUE.equals(mIsReloading.invoke(type));
            if (reloading && fReloadTimestamp != null) {
                fReloadTimestamp.setLong(holder, fReloadTimestamp.getLong(holder) - step);
            }
            if (fBoltTimestamp != null && mGetIsBolting != null
                    && Boolean.TRUE.equals(mGetIsBolting.invoke(op))) {
                fBoltTimestamp.setLong(holder, fBoltTimestamp.getLong(holder) - step);
            }
        } catch (Throwable ignored) {
        }
    }
}
