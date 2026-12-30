package com.ziyete.jiuwei.link;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 生命保险：给「别的模组乱改生命值 / 环境持续掉血」兜底。
 * <p>
 * 0.6.52 起按"上限百分比"走，不再用固定 5 颗心：
 * 1) 血量掉到上限的 20% 以下 → 一次补到上限的 40%（100 上限就是 20 → 40；铭刻 150 就是 30 → 60）；
 * 2) 补完之后有 5 秒静默期：期间血再低也不补、也不发提示，避免"补一次被打一下再补"的刷屏；
 * 3) 同一句提示 10 秒内只发一次，且补充量不足 1 颗心时不发（不再出现"补充 0 颗心"）；
 * 4) 每 20 tick 自查：上限被别的模组压到 20 点（有铭刻 30 点）以下，用保底修饰符顶回来；
 * 5) 同上自查：别的模组重置 MAX_HEALTH 属性、把「生命上限」的 +50% 抹掉时，重新挂回去；
 * 6) 血超过上限（别的模组乱加）就收回到上限，不让血条溢出。
 */
public final class LowHpGuard {

    /** 触发阈值：上限的 20%（100 上限 → 20 点 = 10 颗心） */
    private static final float THRESHOLD_RATIO = 0.20F;
    /** 兜底下限：上限被压得离谱时，至少也要到 10 点才补，别让人 4 点血还在外面跑 */
    private static final float THRESHOLD_FLOOR = 10.0F;
    /** 一次补到：上限的 40% */
    private static final float REFILL_RATIO = 0.40F;
    /** 补完之后的静默期（tick）：这 5 秒内不再补、也不再刷提示 */
    public static final int QUIET_TICKS = 100;
    /** 同一句提示的最小间隔（毫秒） */
    private static final long SAY_GAP_MS = 10000L;
    /** 上限自查周期 */
    private static final int CAP_CHECK = 20;

    /** 别的模组把上限压低时用来顶回来的保底修饰符 */
    private static final UUID FLOOR_UUID =
            UUID.fromString("1a2b3c4d-0000-4000-8000-00000000abce");
    /** 原版基础生命上限（九尾模组已把玩家基础生命抬到 100 点） */
    private static final double BASE_MAX = 100.0D;
    /** 有「生命上限」铭刻时的期望上限（100 × 1.5） */
    private static final double MARKED_MAX = 150.0D;

    private static final String TAG_FLOOR = "jiuwei:hp_floor";
    /** 静默期到点的 gameTime */
    private static final String TAG_QUIET_UNTIL = "jiuwei:hp_guard_quiet";
    /** 挡刀后"压血锁"的截止时刻（0.6.62） */
    private static final String TAG_PIN_UNTIL = "jiuwei:hp_pin_until";

    /** 每人最后一次发提示的毫秒时刻 */
    private static final Map<UUID, Long> LAST_SAY = new ConcurrentHashMap<>();

    private LowHpGuard() {
    }

    public static void tick(ServerPlayer p) {
        // 倒地期间血量由倒地系统钉在 1 点，保险绝不能插手，否则会一直把倒地的人抬起来
        if (com.ziyete.jiuwei.link.Downed.isDowned(p)) {
            return;
        }
        // 0.6.63：压血锁已撤（挡刀改成一次性回满）
        // 上限自查放最前面：先保证"装得下"，再谈补血
        if (p.tickCount % CAP_CHECK == 0) {
            checkCaps(p);
        }
        var data = p.getPersistentData();
        long quietUntil = data.getLong(TAG_QUIET_UNTIL);
        if (quietUntil > 0L) {
            long now = p.level().getGameTime();
            if (now < quietUntil) {
                return;
            }
            data.remove(TAG_QUIET_UNTIL);
        }
        float max = (float) p.getMaxHealth();
        float hp = p.getHealth();
        float threshold = Math.max(THRESHOLD_FLOOR, max * THRESHOLD_RATIO);
        if (threshold > max * 0.5F) {
            threshold = max * 0.5F;
        }
        if (hp >= threshold) {
            return;
        }
        float target = Math.min(max, max * REFILL_RATIO);
        if (target <= hp) {
            return;
        }
        p.setHealth(target);
        float gained = target - hp;
        // 静默期：补完这一口先让人挨打 5 秒，别形成"补-被打-补"的循环
        data.putLong(TAG_QUIET_UNTIL, p.level().getGameTime() + QUIET_TICKS);
        // 提示很克制：不足 1 颗心不说，同一句 10 秒内只发一次
        if (gained >= 2.0F) {
            long nowMs = System.currentTimeMillis();
            Long last = LAST_SAY.get(p.getUUID());
            if (last == null || nowMs - last > SAY_GAP_MS) {
                LAST_SAY.put(p.getUUID(), nowMs);
                int hearts = Math.round(gained / 2.0F);
                p.displayClientMessage(Component.literal("生命保险：补充 " + hearts + " 颗心"), true);
            }
        }
        com.mojang.logging.LogUtils.getLogger().info(
                "[生命保险] 血 {} → {}（上限 {}，阈值 {}）",
                (int) hp, (int) target, (int) max, (int) threshold);
    }

    /** 0.6.62：挡刀（伙伴替你倒下）后给 10 tick 的"压血锁"，见 {@link #tick} 开头 */
    public static void pinAfterSacrifice(ServerPlayer p) {
        if (p == null) {
            return;
        }
        p.getPersistentData().putLong(TAG_PIN_UNTIL, p.level().getGameTime() + 10L);
    }
    /** 上限自查（每 20 tick 一次；自检也会直接调） */
    public static void checkCaps(ServerPlayer p) {
        ensureMaxHealthMark(p);
        ensureHealthCap(p);
    }

    /** 别的模组重置属性会把铭刻的 +50% 抹掉，缺了就补回来 */
    private static void ensureMaxHealthMark(ServerPlayer p) {
        AttributeInstance attr = p.getAttribute(Attributes.MAX_HEALTH);
        if (attr == null) {
            return;
        }
        boolean want = ArmorPlates.hasMaxHealth(p);
        boolean has = attr.getModifier(ArmorPlates.MAX_HEALTH_UUID) != null;
        if (want != has) {
            ArmorPlates.applyMaxHealthModifier(p);
        }
    }

    /** 上限被别的模组压低就顶回 20 点（有铭刻 30 点）；别处正经加上去的部分不动 */
    private static void ensureHealthCap(ServerPlayer p) {
        AttributeInstance attr = p.getAttribute(Attributes.MAX_HEALTH);
        if (attr == null) {
            return;
        }
        CompoundTag d = p.getPersistentData();
        double floor = d.getDouble(TAG_FLOOR);
        // 先扣掉自己这块保底，看到"别人给的真实上限"
        double real = attr.getValue() - floor;
        double want = ArmorPlates.hasMaxHealth(p) ? MARKED_MAX : BASE_MAX;
        double need = want - real;
        if (need > 0.001D) {
            attr.removeModifier(FLOOR_UUID);
            attr.addTransientModifier(new AttributeModifier(
                    FLOOR_UUID, "jiuwei.hp_floor", need, AttributeModifier.Operation.ADDITION));
            d.putDouble(TAG_FLOOR, need);
        } else if (floor > 0.0D) {
            // 别人给的上限已经够高（或铭刻摘了不再需要保底），把保底撤掉
            attr.removeModifier(FLOOR_UUID);
            d.putDouble(TAG_FLOOR, 0.0D);
            float cap = (float) attr.getValue();
            if (p.getHealth() > cap) {
                p.setHealth(cap);
            }
        }
        // 别的模组乱加血：血条不许超过上限
        if (p.getHealth() > (float) attr.getValue()) {
            p.setHealth((float) attr.getValue());
        }
    }

    /** 真死 / 重生后清掉上限保底与静默期，免得带到下一条命 */
    public static void reset(ServerPlayer p) {
        CompoundTag d = p.getPersistentData();
        AttributeInstance attr = p.getAttribute(Attributes.MAX_HEALTH);
        if (attr != null) {
            attr.removeModifier(FLOOR_UUID);
        }
        d.putDouble(TAG_FLOOR, 0.0D);
        d.remove(TAG_QUIET_UNTIL);
        LAST_SAY.remove(p.getUUID());
    }

    /** 下线清缓存 */
    public static void forget(ServerPlayer p) {
        LAST_SAY.remove(p.getUUID());
    }
}
