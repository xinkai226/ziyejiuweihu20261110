package com.ziyete.jiuwei.util;

import net.minecraft.advancements.Advancement;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/**
 * 成就授予的小工具。
 * 模组的成就都用 {@code minecraft:impossible} 触发器，只在代码里显式发放，
 * 这样不会因为原版条件误触发。
 */
public final class JiuweiAdvancements {

    private JiuweiAdvancements() {}

    public static boolean award(ServerPlayer player, String id, String criterion) {
        if (player == null || player.getServer() == null) {
            return false;
        }
        Advancement adv = player.getServer().getAdvancements()
                .getAdvancement(new ResourceLocation("jiuwei", id));
        if (adv == null) {
            return false;
        }
        return player.getAdvancements().award(adv, criterion);
    }
}
