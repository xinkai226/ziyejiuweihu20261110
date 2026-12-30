package com.ziyete.jiuwei.item;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * 加特林（tacz:minigun）专用调整：
 * 1) 无限子弹 —— 主弹匣每隔几 tick 补满，不消耗背包里的 .308，也不用换弹；
 *    备用弹（枪内虚拟弹）一起补满，手动按 R 也不会从背包扣子弹。
 * 2) 取消过热 —— 过热值压在 50% 以下，永远到不了“过热锁枪”，同时保留枪管转起来的转速逻辑；
 *    万一已经被锁过，这里会顺手解锁。
 *
 * 全程走 TaczLink 的反射，没装 tacz / 手里不是加特林就直接跳过，开销只有一次 gunId 判断。
 */
public final class MinigunTweaks {

    /** 过热值压制线：上限的一半（原版 500 → 压在 250 以内，永远触发不了过热） */
    private static final float HEAT_KEEP_RATIO = 0.5F;

    /** 枪内备弹目标：弹匣 × 3，至少 600 发，免得手动换弹时从背包扣 */
    private static final int DUMMY_MIN = 600;

    private MinigunTweaks() {}

    /**
     * 每 tick 调一次，内部自己按节流跑（服务端每 5 tick 一次、客户端错开 2 tick 一次）。
     * clientSide 只是错开节流，逻辑完全一样：两边都压过热，HUD 上的过热条才不会跳。
     */
    public static void tick(Player player, boolean clientSide) {
        if (player == null) {
            return;
        }
        long now = player.level().getGameTime();
        if ((now + (clientSide ? 2L : 0L)) % 5L != 0L) {
            return;
        }
        ItemStack gun = player.getMainHandItem();
        if (gun.isEmpty() || !TaczLink.isMinigun(gun)) {
            return;
        }
        fillAmmo(gun);
        tameHeat(gun);
    }

    /** 弹匣补满 + 枪内备弹补满 */
    private static void fillAmmo(ItemStack gun) {
        int cap = TaczLink.capacityFor(gun);
        if (cap <= 0) {
            // 枪包没写 ammo_amount 时容量读出来是 0，这里兜一个底并把容量写回 tacz 配置，
            // 否则 HUD 会一直显示 0/0，打不出子弹
            cap = TaczLink.maxDummyAmmo(gun);
        }
        if (cap <= 0) {
            TaczLink.applyCapacity(gun, 300);
            cap = 300;
        }
        int cur = TaczLink.currentAmmo(gun);
        if (cur >= 0 && cur < cap) {
            TaczLink.setAmmo(gun, cap);
        }
        int want = Math.max(DUMMY_MIN, cap * 3);
        if (TaczLink.maxDummyAmmo(gun) != want) {
            TaczLink.setMaxDummyAmmo(gun, want);
        }
        if (TaczLink.dummyAmmo(gun) != want) {
            TaczLink.setDummyAmmo(gun, want);
        }
    }

    /** 过热值压到一半以下，并解锁过热锁枪 */
    private static void tameHeat(ItemStack gun) {
        float max = TaczLink.heatMaxOf(gun);
        if (max <= 0.0F) {
            return;
        }
        float keep = max * HEAT_KEEP_RATIO;
        float heat = TaczLink.heatOf(gun);
        if (heat > keep) {
            TaczLink.setHeat(gun, keep);
        }
        TaczLink.unlockOverheat(gun);
    }
}
