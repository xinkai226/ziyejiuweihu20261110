package com.ziyete.jiuwei.dialogue;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 连杀播报：同一类生物在 90 秒内被九尾杀了第 3 次，
 * 九尾来一句"你真是阴魂不散啊。"
 *
 * 只看"被九尾击杀"（主人的九尾），不区分维度、不区分谁在场。
 */
public final class KillStreak {

    /** 台词（用户指定原句） */
    public static final String LINE = "你真是阴魂不散啊。";

    /** 判定窗口：90 秒 = 1800 tick */
    private static final long WINDOW = 1800L;
    /** 第几次触发 */
    private static final int NEED = 3;

    /** 玩家 -> (生物类型 -> {首次时间, 计数}) */
    private static final Map<UUID, Map<ResourceLocation, long[]>> MEM = new HashMap<>();

    private KillStreak() {}

    /** 记一次九尾击杀；凑够 3 次返回 true（同时清掉这类记录，避免连刷） */
    public static boolean record(ServerPlayer owner, LivingEntity dead, long now) {
        if (owner == null || dead == null || dead instanceof net.minecraft.world.entity.player.Player) {
            return false;
        }
        ResourceLocation type = ForgeRegistries.ENTITY_TYPES.getKey(dead.getType());
        if (type == null) {
            return false;
        }
        Map<ResourceLocation, long[]> per = MEM.computeIfAbsent(owner.getUUID(), k -> new HashMap<>());
        long[] slot = per.get(type);
        if (slot == null || now - slot[0] > WINDOW) {
            slot = new long[]{now, 1L};
            per.put(type, slot);
        } else {
            slot[1]++;
        }
        if (slot[1] >= NEED) {
            per.remove(type);
            return true;
        }
        return false;
    }

    /** 玩家下线 / 换维度清表（防止内存里越堆越多） */
    public static void forget(UUID player) {
        MEM.remove(player);
    }
}
