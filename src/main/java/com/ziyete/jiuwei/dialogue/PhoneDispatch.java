package com.ziyete.jiuwei.dialogue;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;

/**
 * 话机派单的随机规则（只管"抽到哪一类"，不管话机数量）：
 *
 * - 四类权重：占领据点 30%、猎杀高价值目标 25%、运输补给 25%、破坏目标 20%
 * - 硬去重：连续两单不会是同一类（上一单是运输，这一单只从据点/猎杀里抽）
 * - 保底：某一类连续 3 单没抽到，第 4 单强制抽它
 * - 记录存在玩家持久数据里，退世界再进也记得；换话机位置不会重置
 * - 真正的"接单"由各任务 start() 把关：start 返回 false（手上有单）时不写记录，不消耗抽签
 */
public final class PhoneDispatch {

    public static final int CAPTURE = 0;
    public static final int HUNT = 1;
    public static final int DELIVER = 2;
    public static final int SABOTAGE = 3;

    /** 权重（依次对应据点 / 猎杀 / 运输 / 破坏） */
    private static final int[] WEIGHT = {30, 25, 25, 20};
    /** 连续没抽到几单就强制给一次 */
    private static final int PITY = 3;
    /** 一共有几类电话任务 */
    private static final int TYPES = 4;

    private static final String TAG_LAST = "jiuwei_phone_last_pick";
    private static final String TAG_PITY = "jiuwei_phone_pity";

    private PhoneDispatch() {}

    /** 算这一单抽什么（不写记录） */
    public static int next(ServerPlayer player) {
        CompoundTag data = player.getPersistentData();
        int last = data.contains(TAG_LAST) ? data.getInt(TAG_LAST) : -1;
        int[] pity = readPity(data);
        RandomSource rand = player.getRandom();

        // 保底优先：某一类连着 3 单没出，就强制给它
        for (int type = 0; type < TYPES; type++) {
            if (pity[type] >= PITY) {
                return type;
            }
        }

        // 硬去重：上一单的类型这一单不进池子（除非池子空了，只剩一类时兜底）
        int total = 0;
        for (int type = 0; type < TYPES; type++) {
            if (type != last) {
                total += WEIGHT[type];
            }
        }
        if (total <= 0) {
            return rand.nextInt(TYPES);
        }
        int roll = rand.nextInt(total);
        for (int type = 0; type < TYPES; type++) {
            if (type == last) {
                continue;
            }
            roll -= WEIGHT[type];
            if (roll < 0) {
                return type;
            }
        }
        return last == CAPTURE ? HUNT : CAPTURE;
    }

    /** 接单成功之后才落账：更新上一单类型与"连续没抽到"计数 */
    public static void commit(ServerPlayer player, int pick) {
        CompoundTag data = player.getPersistentData();
        int[] pity = readPity(data);
        for (int type = 0; type < TYPES; type++) {
            pity[type] = (type == pick) ? 0 : pity[type] + 1;
        }
        data.putInt(TAG_LAST, pick);
        data.putIntArray(TAG_PITY, pity);
    }

    /** 给日志/指令看的名字 */
    public static String name(int pick) {
        return switch (pick) {
            case HUNT -> "猎杀高价值目标";
            case DELIVER -> "运输补给";
            case SABOTAGE -> "破坏目标";
            default -> "占领据点";
        };
    }

    private static int[] readPity(CompoundTag data) {
        int[] pity = new int[TYPES];
        int[] raw = data.getIntArray(TAG_PITY);
        if (raw != null && raw.length == TYPES) {
            System.arraycopy(raw, 0, pity, 0, TYPES);
        }
        return pity;
    }
}
