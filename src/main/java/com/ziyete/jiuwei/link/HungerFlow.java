package com.ziyete.jiuwei.link;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.food.FoodData;

/**
 * 饥饿减速：原版饱食度掉得很快 —— 疾跑 40 米就掉 1 点，攻击、跳跃、挨打、挖掘各扣一点
 * exhaustion，再加上九尾脱战回血本身也要吃饥饿，跑一段就饿。
 *
 * 这里每 1 秒把累积的 exhaustionLevel 打个折：只保留 RATE 那一份，
 * 稳态效果就是「消耗速度降到 RATE」（0.6 = 慢 40%）。
 *
 * 只动 exhaustion 这个隐藏的累积值，不碰 foodLevel，
 * 所以饥饿条不会出现「掉下去又跳回来」的闪烁。
 */
public final class HungerFlow {

    /** 保留比例：0.3 = 消耗速度降到 30%（慢了七成） */
    public static final float RATE = 0.3F;
    /** 结算周期：20 tick = 1 秒 */
    private static final int PERIOD = 20;
    /** 累积值太小就不折腾，免得每秒都在算 */
    private static final float MIN = 0.4F;

    private HungerFlow() {}

    public static void tick(ServerPlayer player) {
        if (player.tickCount % PERIOD != 0) {
            return;
        }
        apply(player);
    }

    /** 实际打折：exhaustion 只留 RATE 那一部分（负数 addExhaustion 直接砍掉多余部分） */
    public static void apply(ServerPlayer player) {
        FoodData food = player.getFoodData();
        float ex = food.getExhaustionLevel();
        if (ex <= MIN) {
            return;
        }
        food.addExhaustion(-ex * (1.0F - RATE));
    }
}
