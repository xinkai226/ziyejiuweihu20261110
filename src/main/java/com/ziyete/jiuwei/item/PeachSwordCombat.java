package com.ziyete.jiuwei.item;

import com.ziyete.jiuwei.link.TrueDamage;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.player.AttackEntityEvent;

/**
 * 桃木剑近战兜底：左键 200 点。
 *
 * 正常怪走原版 hurt 就能吃满伤害；免疫型机制怪（hurt 直接 return false 的）
 * 用 TrueDamage.watch 在下一 tick 对账，确认一点血没掉再补一次 200 真伤。
 */
public final class PeachSwordCombat {

    private PeachSwordCombat() {
    }

    public static void onAttack(AttackEntityEvent event) {
        Player player = event.getEntity();
        if (!(event.getTarget() instanceof LivingEntity target)) {
            return;
        }
        ItemStack stack = player.getMainHandItem();
        if (!(stack.getItem() instanceof PeachWoodSwordItem)) {
            return;
        }
        if (target == player) {
            return;
        }
        TrueDamage.watch(target, PeachWoodSwordItem.MELEE_DAMAGE,
                player.damageSources().playerAttack(player));
    }
}
