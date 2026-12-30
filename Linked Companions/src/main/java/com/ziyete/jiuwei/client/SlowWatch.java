package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * "走不动"现场取证器：只在客户端、只在玩家<b>按着方向键却几乎不动</b>时打诊断快照。
 *
 * <p>判定：按住 W/A/S/D 的情况下，每 tick 水平位移 &lt; 0.02 格，连续 3 秒（60 tick）即认为"卡住/极慢"，
 * 然后每 10 秒最多打一次完整快照，内容包括：
 * 位置、姿态、脚下方块、水平速度、增量速度、食物、FPS、附近实体数、
 * 身上全部效果（id/等级/时长）、移动速度属性最终值、abilities.walkSpeed。
 *
 * <p>日志标记：{@code [慢速取证]}。正常走路不会触发，不会刷屏。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class SlowWatch {

    private static final Logger LOG = LoggerFactory.getLogger("jiuwei-slowwatch");
    private static final double STUCK_SPEED = 0.02D;
    private static final int STUCK_TICKS = 60;

    private static double lastX = Double.NaN;
    private static double lastZ = Double.NaN;
    private static int stuck;
    private static long lastDumpTick;

    private SlowWatch() {
    }

    /** 自测用：强制打一条快照，验证格式与取值不会抛异常。 */
    public static void forceDump() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.level != null) {
            dump(mc, mc.player, 0.0D);
        }
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || mc.level == null) {
            lastX = Double.NaN;
            stuck = 0;
            return;
        }
        double dx = player.getX() - lastX;
        double dz = player.getZ() - lastZ;
        boolean had = !Double.isNaN(lastX);
        lastX = player.getX();
        lastZ = player.getZ();
        if (!had) {
            return;
        }
        boolean wantsMove = mc.options.keyUp.isDown() || mc.options.keyDown.isDown()
                || mc.options.keyLeft.isDown() || mc.options.keyRight.isDown();
        boolean special = player.isFallFlying() || player.getAbilities().flying || player.isPassenger()
                || player.isSleeping() || player.isDeadOrDying();
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        if (wantsMove && !special && horizontal < STUCK_SPEED) {
            stuck++;
        } else {
            stuck = Math.max(0, stuck - 2);
        }
        if (stuck < STUCK_TICKS) {
            return;
        }
        long now = player.level().getGameTime();
        if (now - lastDumpTick < 200) {
            return;
        }
        lastDumpTick = now;
        dump(mc, player, horizontal);
    }

    private static void dump(Minecraft mc, Player player, double horizontal) {
        try {
            StringBuilder sb = new StringBuilder();
            sb.append("位置 ").append(fmt(player.getX())).append(',').append(fmt(player.getY())).append(',')
                    .append(fmt(player.getZ())).append(" 维度 ").append(player.level().dimension().location());
            sb.append(" | 姿态 ").append(player.getPose()).append(" 落地 ").append(player.onGround())
                    .append(" 水 ").append(player.isInWater()).append(" 岩浆 ").append(player.isInLava())
                    .append(" 疾跑 ").append(player.isSprinting())
                    .append(" 无重力 ").append(player.isNoGravity())
                    .append(" 坠落距离 ").append(fmt(player.fallDistance))
                    .append(" 伞 ").append(com.ziyete.jiuwei.client.JiuweiClientState.isParachuteOpen())
                    // noPhysics / 旁观 / 飞行：这三样任意一个是 true，客户端物理就不会动，
                    // 表现就是"卡在半空、delta 全 0"，带上它们才判断得出是谁在冻结
                    .append(" noPhysics ").append(player.noPhysics)
                    .append(" 旁观 ").append(player.isSpectator())
                    .append(" 飞行 ").append(player.getAbilities().flying)
                    .append(" 界面 ").append(mc.screen == null ? "无" : mc.screen.getClass().getSimpleName());
            BlockPos feet = player.blockPosition();
            sb.append(" | 脚下 ").append(player.level().getBlockState(feet.below()).getBlock())
                    .append(" 身内 ").append(player.level().getBlockState(feet).getBlock())
                    .append(" 头顶 ").append(player.level().getBlockState(feet.above()).getBlock());
            Vec3 delta = player.getDeltaMovement();
            sb.append(" | 水平速度 ").append(fmt(horizontal)).append(" delta=").append(fmt(delta.x)).append('/')
                    .append(fmt(delta.y)).append('/').append(fmt(delta.z));
            sb.append(" | 食物 ").append(player.getFoodData().getFoodLevel()).append(" 血量 ")
                    .append(fmt(player.getHealth()));
            sb.append(" | FPS ").append(mc.getFps());
            sb.append(" | 附近实体 ").append(countNear(player));
            sb.append(" | 移速属性 ")
                    .append(fmt(player.getAttribute(Attributes.MOVEMENT_SPEED).getValue()))
                    .append("（base ").append(fmt(player.getAttribute(Attributes.MOVEMENT_SPEED).getBaseValue()))
                    .append("）");
            for (net.minecraft.world.entity.ai.attributes.AttributeModifier m : player
                    .getAttribute(Attributes.MOVEMENT_SPEED).getModifiers()) {
                sb.append(" [").append(m.getName()).append(' ').append(fmt(m.getAmount())).append(" op")
                        .append(m.getOperation().toValue()).append(']');
            }
            sb.append(" 步行 speed ")
                    .append(fmt(player.getAbilities().getWalkingSpeed()));
            sb.append(" | 效果 ");
            if (player.getActiveEffects().isEmpty()) {
                sb.append("无");
            } else {
                for (MobEffectInstance e : player.getActiveEffects()) {
                    sb.append(e.getEffect().getDescriptionId()).append('(').append(e.getAmplifier() + 1).append('级')
                            .append('/').append(e.getDuration()).append("t) ");
                }
            }
            LOG.info("[慢速取证] {}", sb);
        } catch (RuntimeException ignored) {
            // 取证失败绝不能打断游戏
        }
    }

    private static int countNear(Player player) {
        return player.level().getEntities(player, player.getBoundingBox().inflate(16D), e -> true).size();
    }

    private static String fmt(double v) {
        return String.format("%.3f", v);
    }
}
