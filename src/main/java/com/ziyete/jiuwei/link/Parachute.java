package com.ziyete.jiuwei.link;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;

/**
 * 降落伞（参考 COD 战区的跳伞）：
 * - 从 5 格以上高度往下掉时，双击空格开伞，缓慢下降
 * - 开着伞再按一次空格就收伞，直接自由落体
 * - 落地 / 入水自动收伞
 */
public final class Parachute {

    private static final String TAG_OPEN = "jiuwei:parachute_open";
    private static final String TAG_LAST_PRESS = "jiuwei:parachute_press";

    /** 至少掉了这么多格才允许开伞 */
    public static final double MIN_FALL = 5.0D;
    /** 双击判定窗口：10 tick = 0.5 秒 */
    private static final int DOUBLE_TAP_TICKS = 10;
    /** 开伞后的下降速度上限（格/tick）：0.10 ≈ 每秒 2 格，慢慢飘下来 */
    public static final double OPEN_FALL_SPEED = 0.10D;

    private Parachute() {}

    public static boolean isOpen(ServerPlayer player) {
        return player.getPersistentData().getBoolean(TAG_OPEN);
    }

    /** 客户端每按一次空格发一次包：开着的收，没开的双击才开 */
    public static void press(ServerPlayer player) {
        CompoundTag data = player.getPersistentData();
        long now = player.level().getGameTime();
        // 0.6.7 诊断：每次按键都把"服务端看到的状态"记一行，出问题时直接看日志对账
        com.mojang.logging.LogUtils.getLogger().info(
                "[伞] 按键 open={} y={} motionY={} fall={} onGround={} inWater={} gameTime={}",
                isOpen(player), (int) player.getY(),
                String.format(java.util.Locale.ROOT, "%.3f", player.getDeltaMovement().y),
                String.format(java.util.Locale.ROOT, "%.2f", player.fallDistance),
                player.onGround(), player.isInWater(), now);

        if (isOpen(player)) {
            close(player, "收伞");
            return;
        }

        long last = data.getLong(TAG_LAST_PRESS);
        data.putLong(TAG_LAST_PRESS, now);
        // 第一下只记时间
        if (now - last > DOUBLE_TAP_TICKS) {
            return;
        }
        if (player.onGround() || player.isInWater()) {
            return;
        }
        // 0.6.5：以前只认 fallDistance ≥ 5，但空投时服务端每 5 tick 传送一次会把下落距离清零，
        // 结果人在 120 格高空双击空格也不开伞。现在只要"确实在往下掉"（竖直速度 < -0.35）
        // 或者下落距离够了，就允许开伞。
        boolean falling = player.getDeltaMovement().y < -0.35D;
        if (!falling && player.fallDistance < MIN_FALL) {
            return;
        }
        open(player, "开伞");
    }

    public static void open(ServerPlayer player, String line) {
        player.getPersistentData().putBoolean(TAG_OPEN, true);
        player.fallDistance = 0.0F;
        com.mojang.logging.LogUtils.getLogger().info("[伞] 开伞成功 y={} 玩家={}",
                (int) player.getY(), player.getName().getString());
        // 开伞瞬间把下坠速度直接压到缓降速度，避免先猛掉一截再变慢
        net.minecraft.world.phys.Vec3 motion = player.getDeltaMovement();
        player.setDeltaMovement(motion.x, Math.max(motion.y, -OPEN_FALL_SPEED), motion.z);
        player.hasImpulse = true;
        syncToClient(player, true);
        player.displayClientMessage(Component.literal(line)
                .withStyle(ChatFormatting.AQUA), true);
        if (player.level() instanceof ServerLevel level) {
            level.playSound(null, player.blockPosition(), SoundEvents.ITEM_PICKUP,
                    SoundSource.PLAYERS, 0.7F, 1.4F);
            level.sendParticles(ParticleTypes.CLOUD,
                    player.getX(), player.getY() + 1.6D, player.getZ(), 12, 0.4D, 0.2D, 0.4D, 0.02D);
        }
    }

    public static void close(ServerPlayer player, String line) {
        if (!isOpen(player)) {
            return;
        }
        player.getPersistentData().remove(TAG_OPEN);
        com.mojang.logging.LogUtils.getLogger().info("[伞] 收伞 y={} 原因={} 玩家={}",
                (int) player.getY(), line, player.getName().getString());
        syncToClient(player, false);
        // 收伞就要"立刻"往下掉：把竖直速度从缓降（-0.10）放回正常下落，
        // 服务端这一 tick 先推一把，客户端收到 open=false 之后就不再 clamp 了。
        net.minecraft.world.phys.Vec3 motion = player.getDeltaMovement();
        if (!player.onGround() && !player.isInWater() && motion.y > -0.1D) {
            player.setDeltaMovement(motion.x, -0.1D, motion.z);
            player.hasImpulse = true;
        }
        player.displayClientMessage(Component.literal(line)
                .withStyle(ChatFormatting.GRAY), true);
        if (player.level() instanceof ServerLevel level) {
            level.playSound(null, player.blockPosition(), SoundEvents.STONE_BREAK,
                    SoundSource.PLAYERS, 0.6F, 1.0F);
        }
    }

    /** 空投部署用：直接开伞，不给"5 格"门槛 */
    public static void forceOpen(ServerPlayer player) {
        player.getPersistentData().putBoolean(TAG_OPEN, true);
        player.fallDistance = 0.0F;
        net.minecraft.world.phys.Vec3 motion = player.getDeltaMovement();
        player.setDeltaMovement(motion.x, Math.max(motion.y, -OPEN_FALL_SPEED), motion.z);
        player.hasImpulse = true;
        syncToClient(player, true);
    }

    /** 把"伞开没开"同步给客户端（客户端才是本地玩家速度的权威，必须客户端一起压） */
    public static void syncToClient(ServerPlayer player, boolean open) {
        com.ziyete.jiuwei.network.JiuweiNetwork.CHANNEL.send(
                net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
                new com.ziyete.jiuwei.network.JiuweiNetwork.ParachuteStatePacket(open));
    }

    /**
     * 每 tick 开始时（玩家物理计算之前）把竖直速度钉死成缓降速度。
     * 只在 END 阶段 clamp 会被原版重力/缓降效果再拉快，所以这里必须抢先设。
     */
    public static void tickStart(ServerPlayer player) {
        if (!isOpen(player) || player.onGround() || player.isInWater()) {
            return;
        }
        // 玩家自己身上有原版「缓降」效果时，交给原版处理（它比伞更慢），
        // 我们不去覆盖，免得把原版缓降拉回 0.10 的速度
        if (player.hasEffect(MobEffects.SLOW_FALLING)) {
            return;
        }
        net.minecraft.world.phys.Vec3 motion = player.getDeltaMovement();
        player.setDeltaMovement(motion.x, -OPEN_FALL_SPEED, motion.z);
    }

    /** 每 tick 维持：缓降 + 不吃摔落伤害；落地或入水自动收伞 */
    public static void tick(ServerPlayer player) {
        if (!isOpen(player)) {
            return;
        }
        if (player.onGround() || player.isInWater()) {
            close(player, "落地 · 收伞");
            return;
        }
        // 摔落距离清零，落地不摔伤
        player.fallDistance = 0.0F;
        if (player.hasEffect(MobEffects.SLOW_FALLING)) {
            // 原版缓降在生效：只做兜底（不吃摔伤），速度让原版管
            if (player.tickCount % 20 == 0) {
                syncToClient(player, true);
            }
            return;
        }
        // END 再兜一次：无论这一 tick 被重力/缓降效果改成多少，都拉回缓降速度
        net.minecraft.world.phys.Vec3 motion = player.getDeltaMovement();
        if (motion.y < -OPEN_FALL_SPEED) {
            player.setDeltaMovement(motion.x, -OPEN_FALL_SPEED, motion.z);
            player.hasImpulse = true;
        }
        // 注意：这里**不再**给玩家挂原版「缓慢下落」效果。
        // 伞的缓降靠每 tick 压竖直速度实现，收伞即停；挂 BUFF 会跟原版缓降药水混在一起，
        // 收伞后还要残留好几秒，玩家会以为"收伞了还在慢慢飘"。
        if (player.tickCount % 20 == 0) {
            // 定期重发一次，防掉包/重登后客户端状态不一致
            syncToClient(player, true);
        }
        if (player.tickCount % 10 == 0 && player.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.CLOUD,
                    player.getX(), player.getY() + 1.8D, player.getZ(), 2, 0.3D, 0.1D, 0.3D, 0.0D);
        }
    }
}
