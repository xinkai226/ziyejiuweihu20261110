package com.ziyete.jiuwei.link;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

import java.util.UUID;

/**
 * 移动手感：
 * - 冲刺时额外 +18% 速度（"奔跑速度"）
 * - C 键滑铲：按 COD 的做法——冲刺中直接接滑铲，速度冲刺起步、随滑行逐 tick 衰减，
 *   滑完 + 一小段恢复就能再接下一次，没有"冷却多少秒"的说法。
 */
public final class Movement {

    private static final UUID SPRINT_UUID = UUID.fromString("8d41c2a9-3f57-4b62-9e10-5a7c4d2b8f31");

    /** 滑铲本体：20 tick ≈ 1 秒（比原来 12 tick 多滑约 3 格） */
    private static final String TAG_SLIDE_UNTIL = "jiuwei:slide_until";
    /** 下一次能滑的时间：滑完再等 8 tick（≈0.4 秒）恢复，即约 1.4 秒一次 */
    private static final String TAG_SLIDE_READY = "jiuwei:slide_ready";
    public static final int SLIDE_TICKS = 20;
    public static final int SLIDE_RECOVER_TICKS = 8;
    /** 起滑时的水平速度（原版冲刺约 0.28 格/tick，这里给两倍左右，接近 COD 的冲刺接滑） */
    private static final double SLIDE_SPEED = 0.55D;
    /** 滑到最后一刻还剩多少比例的速度（0.55 × (1-0.55) ≈ 0.25） */
    private static final double SLIDE_END_RATIO = 0.55D;

    private Movement() {}

    public static void tick(ServerPlayer player) {
        var speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed == null) {
            return;
        }
        boolean sprinting = player.isSprinting();
        boolean applied = speed.getModifier(SPRINT_UUID) != null;
        if (sprinting && !applied) {
            speed.addTransientModifier(new AttributeModifier(SPRINT_UUID, "jiuwei_sprint",
                    0.18D, AttributeModifier.Operation.MULTIPLY_BASE));
        } else if (!sprinting && applied) {
            speed.removeModifier(SPRINT_UUID);
        }

        // 滑铲期间：按时间轴给速度（1.45 → 0.44），不让原版摩擦把滑行立刻刹死
        long now = player.level().getGameTime();
        long until = player.getPersistentData().getLong(TAG_SLIDE_UNTIL);
        if (now < until) {
            double len = dataLen(player);
            double spd = dataSpeed(player);
            double p = 1.0D - (until - now) / len;
            double speedNow = spd * (1.0D - SLIDE_END_RATIO * p);
            var look = player.getLookAngle();
            // 只改水平速度：滑铲中按空格起跳时，竖直速度是原版跳跃给的，不能被抹掉
            player.setDeltaMovement(look.x * speedNow, player.getDeltaMovement().y, look.z * speedNow);
            player.hurtMarked = true;
        }
    }

    private static double dataLen(ServerPlayer player) {
        long v = player.getPersistentData().getLong("jiuwei:slide_len");
        return v <= 0 ? SLIDE_TICKS : v;
    }

    private static double dataSpeed(ServerPlayer player) {
        double v = player.getPersistentData().getDouble("jiuwei:slide_speed");
        return v <= 0 ? SLIDE_SPEED : v;
    }

    public static void slide(ServerPlayer player) {
        long now = player.level().getGameTime();
        var data = player.getPersistentData();

        // 还在滑 / 还在恢复：静默不响应（COD 里也是动作没走完就按不出来）
        if (now < data.getLong(TAG_SLIDE_READY)) {
            return;
        }
        if (!player.onGround()) {
            return;
        }
        // COD 的滑铲只能从冲刺接
        if (!player.isSprinting()) {
            player.displayClientMessage(net.minecraft.network.chat.Component
                    .literal("要先跑起来才能滑铲").withStyle(net.minecraft.ChatFormatting.GRAY), true);
            return;
        }

        var look = player.getLookAngle();
        // 冰九尾（未链接）滑铲距离 +50%：时长和初速一起提，看起来才是"滑得更远"
        int len = SLIDE_TICKS;
        double spd = SLIDE_SPEED;
        boolean iceBonus = com.ziyete.jiuwei.skill.SkillKit.variantOf(player) == 0 && !LinkState.isLinked(player)
                && LinkState.findBoundAnywhere(player) != null;
        // 0.6.19：霜风狼（宠物态 / 合体态都一样）雪地滑铲 +50%，沿用九尾冰系那一档倍率
        boolean wolfBonus = com.ziyete.jiuwei.skill.SkillKit.variantOf(player) == 2
                && FrostwolfLink.hasBound(player);
        if (iceBonus || wolfBonus) {
            len = (int) (SLIDE_TICKS * 1.5F);
            spd = SLIDE_SPEED * 1.2D;
        }
        // 站在暴风雪·域里的友军：滑铲再远一截（服务端 AreaZones 每秒写这个到期 tick）
        long areaUntil = data.getLong("jiuwei:blizzard_slide_until");
        if (areaUntil > now) {
            len = (int) (len * 1.5F);
            spd = spd * 1.2D;
        }
        // 竖直速度沿用当前值（通常是 0）：滑铲里按空格能直接起跳
        double vy = player.getDeltaMovement().y;
        player.setDeltaMovement(look.x * spd, vy, look.z * spd);
        player.hurtMarked = true;
        data.putLong(TAG_SLIDE_UNTIL, now + len);
        data.putLong(TAG_SLIDE_READY, now + len + SLIDE_RECOVER_TICKS);
        data.putLong("jiuwei:slide_len", len);
        data.putDouble("jiuwei:slide_speed", spd);

        if (player.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.CLOUD,
                    player.getX(), player.getY() + 0.2D, player.getZ(), 18, 0.3D, 0.1D, 0.3D, 0.05D);
            level.playSound(null, player.blockPosition(), net.minecraft.sounds.SoundEvents
                    .PLAYER_ATTACK_SWEEP, net.minecraft.sounds.SoundSource.PLAYERS, 0.8F, 0.7F);
        }
    }
}
