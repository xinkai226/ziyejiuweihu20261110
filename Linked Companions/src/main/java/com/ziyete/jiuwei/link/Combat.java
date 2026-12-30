package com.ziyete.jiuwei.link;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;

/**
 * 战斗计时：
 * - 受伤 / 造成伤害都会刷新"最后战斗时间"
 * - 0.4.132 起脱战判定 5 秒（100 tick），之后才允许呼吸回血、护甲板回充
 * - 铭刻「速离战」后缩短到 2.5 秒
 */
public final class Combat {

    private static final String TAG_LAST = "jiuwei:last_combat";
    /** 普通回血攒的"饥饿债"（每 4 点血扣 1 点饥饿值） */
    private static final String TAG_FOOD_DEBT = "jiuwei:regen_food_debt";

    private Combat() {}

    public static void mark(ServerPlayer player) {
        player.getPersistentData().putLong(TAG_LAST, player.level().getGameTime());
    }

    public static int ticksSince(ServerPlayer player) {
        CompoundTag data = player.getPersistentData();
        if (!data.contains(TAG_LAST)) {
            return Integer.MAX_VALUE / 2;
        }
        long now = player.level().getGameTime();
        long last = data.getLong(TAG_LAST);
        long d = now - last;
        return d < 0 ? Integer.MAX_VALUE / 2 : (int) Math.min(d, Integer.MAX_VALUE / 2);
    }

    public static boolean inCombat(ServerPlayer player) {
        return ticksSince(player) < threshold(player);
    }

    /** 脱战门槛：速离战 2.5 秒，否则 5 秒（0.4.132：原来是 6 秒） */
    public static int threshold(ServerPlayer player) {
        return ArmorPlates.hasQuickExit(player) ? 50 : 100;
    }

    public static boolean outOfCombat(ServerPlayer player) {
        return ticksSince(player) >= threshold(player);
    }

    /**
     * 脱战渐变回血：
     * - 停止挨打 5 秒（速离战 2.5 秒）后开始
     * - 身上有饥饿值（饱食度 > 0）才回，没吃的就不回
     * - 每 5 tick 回 1 点，一路渐变到满血，不是一下抬满
     * - 普通回血要吃饭：每回 8 点血消耗 1 点饥饿值（有饱和先扣饱和）
     *   （「越战越勇」触发的 10 秒回血窗口不算在内，走 Fervor.tick，不吃饥饿）
     */
    public static void tick(ServerPlayer player) {
        if (player.tickCount % 5 != 0) {
            return;
        }
        if (!outOfCombat(player)) {
            return;
        }
        // 「越战越勇」的 10 秒回血窗口由 Fervor.tick 负责，这段回血不吃饭
        if (Fervor.isBuffActive(player)) {
            return;
        }
        if (player.getFoodData().getFoodLevel() <= 0) {
            return;
        }
        if (player.getHealth() >= player.getMaxHealth()) {
            return;
        }
        boolean wasLow = player.getHealth() <= player.getMaxHealth() * 0.35F;
        player.setHealth(Math.min(player.getMaxHealth(), player.getHealth() + 1.0F));
        payHunger(player);
        if (wasLow && LinkState.isLinked(player)) {
            PlayerLines.lowHealthRecovered(player);
        }
    }

    /** 普通回血的饥饿成本：每 8 点血 1 点饥饿值，优先扣饱和 */
    private static void payHunger(ServerPlayer player) {
        CompoundTag data = player.getPersistentData();
        float debt = data.getFloat(TAG_FOOD_DEBT) + 1.0F;
        if (debt < 8.0F) {
            data.putFloat(TAG_FOOD_DEBT, debt);
            return;
        }
        debt -= 8.0F;
        data.putFloat(TAG_FOOD_DEBT, debt);
        net.minecraft.world.food.FoodData food = player.getFoodData();
        if (food.getSaturationLevel() >= 2.0F) {
            food.setSaturation(food.getSaturationLevel() - 2.0F);
        } else if (food.getFoodLevel() > 0) {
            food.setFoodLevel(food.getFoodLevel() - 1);
        }
    }
}
