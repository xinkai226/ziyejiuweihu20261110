package com.ziyete.jiuwei.link;

import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * 九尾救援：主人的致命伤快落下时，只要身上带着"自救类"物品（不死图腾、自救/复活模组的道具），
 * 身边的绑定九尾会消耗一件把你拉回来。每次间隔 30 秒。
 *
 * 说明：判断靠物品注册名关键词，所以几乎所有主流的自救/复活道具都能吃到；
 * 纯饰品栏（Curios）里的道具目前不扫。
 */
public final class FoxRescue {

    /** 上次救援的时间点（gameTime），冷却到点前不再救 */
    public static final String TAG_CD = "jiuwei:fox_rescue_cd";
    /** 30 秒冷却 */
    public static final long COOLDOWN_TICKS = 600L;
    /** 九尾要在 16 格内才算"在场" */
    private static final double RANGE = 16.0D;

    /** 自救类物品关键词（按注册名匹配） */
    private static final List<String> RESCUE_WORDS = List.of(
            "totem", "undying", "revive", "respawn", "rescue", "phoenix",
            "second_life", "life_charm", "soul_anchor", "second_chance");

    private FoxRescue() {}

    /** 致命伤时调用；救下来返回 true */
    public static boolean tryRescue(ServerPlayer player) {
        if (player.level().isClientSide) {
            return false;
        }
        long now = player.level().getGameTime();
        if (player.getPersistentData().getLong(TAG_CD) > now) {
            return false;
        }
        JiuweiFoxEntity fox = LinkState.findBoundAnywhere(player);
        if (fox == null || !fox.isAlive() || fox.distanceToSqr(player) > RANGE * RANGE) {
            return false;
        }
        ItemStack rescue = findRescueItem(player);
        if (rescue == null) {
            return false;
        }
        String itemName = rescue.getHoverName().getString();
        rescue.shrink(1);

        // 把命接住：留 4 颗心、短无敌 + 抗性
        player.setHealth(Math.min(player.getMaxHealth(), 8.0F));
        player.invulnerableTime = 60;
        player.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 120, 2, true, true, true));
        player.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 120, 1, true, true, true));
        player.getPersistentData().putLong(TAG_CD, now + COOLDOWN_TICKS);

        if (player.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING,
                    player.getX(), player.getY() + 1.0D, player.getZ(), 60, 0.6D, 0.9D, 0.6D, 0.3D);
            level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME,
                    fox.getX(), fox.getY() + 1.0D, fox.getZ(), 30, 0.4D, 0.6D, 0.4D, 0.02D);
            level.playSound(null, player.blockPosition(), SoundEvents.EVOKER_CAST_SPELL,
                    SoundSource.PLAYERS, 1.0F, 1.2F);
            level.playSound(null, player.blockPosition(), SoundEvents.TOTEM_USE,
                    SoundSource.PLAYERS, 1.2F, 1.0F);
        }
        player.displayClientMessage(Component.literal("九尾用掉了「" + itemName + "」把你拉了回来 · 30 秒冷却")
                .withStyle(ChatFormatting.GOLD), false);
        return true;
    }

    /** 冷却还剩多少 tick（0 = 可用） */
    public static long cooldownLeft(ServerPlayer player) {
        long ready = player.getPersistentData().getLong(TAG_CD);
        long left = ready - player.level().getGameTime();
        return Math.max(0L, left);
    }

    /** 背包 + 副手里第一件自救类物品 */
    private static ItemStack findRescueItem(ServerPlayer player) {
        ItemStack offhand = player.getOffhandItem();
        if (isRescueItem(offhand)) {
            return offhand;
        }
        for (ItemStack stack : player.getInventory().items) {
            if (isRescueItem(stack)) {
                return stack;
            }
        }
        return null;
    }

    private static boolean isRescueItem(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        String path = id.getPath();
        String modid = id.getNamespace();
        for (String word : RESCUE_WORDS) {
            if (path.contains(word) || modid.contains(word)) {
                return true;
            }
        }
        return false;
    }
}
