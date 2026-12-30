package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.client.Minecraft;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.apache.logging.log4j.LogManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 只在启动参数带 {@code -Djiuwei.godtrap=true} 时生效的实机自测。
 *
 * <p>验证 0.4.148 的两层防护：
 * <ol>
 *   <li>给玩家挂 {@code slowness 300 tick / 255 级}（复刻 The God 的 {@code PlayerlookProcedure}）→
 *       期望：身上没有慢速（被 mixin 拦掉或被 GodTrapCleaner 清掉）。</li>
 *   <li>给玩家挂 {@code mining_fatigue 99999 tick / 50 级}（复刻 {@code HelpeventProcedure}）→
 *       期望：身上没有挖掘疲劳。</li>
 *   <li>对照组：{@code slowness 20 秒 / I 级}（正常药水档）→ 期望：<b>保留</b>，证明没有误伤。</li>
 * </ol>
 *
 * <p>结果以 {@code [GODTRAP] PASS/FAIL} 打在日志里，测完自动关客户端。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class GodTrapSelfTest {

    private static final boolean ENABLED = Boolean.getBoolean("jiuwei.godtrap");
    private static final Logger LOG = LoggerFactory.getLogger("jiuwei-godtest");

    private static final StringBuilder REPORT = new StringBuilder();

    private static int tick;
    private static int phase;
    private static int phaseStart;
    private static boolean finished;
    private static int fails;
    private static int probeCount;
    private static long lastGameTime = -1L;
    private static long lastWall;

    private GodTrapSelfTest() {
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (!ENABLED || finished || event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.player.connection == null) {
            tick = 0;
            return;
        }
        tick++;
        if (tick < 200) {
            return;
        }
        if (tick - phaseStart < 30) {
            return;
        }
        switch (phase) {
            case 0 -> {
                LOG.info("[GODTRAP] 阶段1：给玩家挂 slowness 300tick/255级（复刻 PlayerlookProcedure）");
                mc.player.connection.sendCommand("effect clear @s");
                mc.player.connection.sendCommand("effect give @s minecraft:slowness 15 255");
                advance(1);
            }
            case 1 -> {
                check(mc, MobEffects.MOVEMENT_SLOWDOWN, false, "255级慢速被拦住/清除");
                LOG.info("[GODTRAP] 阶段2：给玩家挂 mining_fatigue 99999tick/50级（复刻 HelpeventProcedure）");
                mc.player.connection.sendCommand("effect give @s minecraft:mining_fatigue 99999 50");
                advance(2);
            }
            case 2 -> {
                check(mc, MobEffects.DIG_SLOWDOWN, false, "超长挖掘疲劳被拦住/清除");
                LOG.info("[GODTRAP] 阶段3：对照组 正常药水 slowness 20秒/I级 应保留");
                mc.player.connection.sendCommand("effect give @s minecraft:slowness 20 0");
                advance(3);
            }
            case 3 -> {
                check(mc, MobEffects.MOVEMENT_SLOWDOWN, true, "正常慢速药水未被误伤");
                mc.player.connection.sendCommand("effect clear @s");
                SlowWatch.forceDump();
                advance(4);
            }
            case 4 -> {
                LOG.info("[GODTRAP] 阶段4：召唤 god:fallen_god，验证九尾敌对判定（0.4.165 新加）");
                mc.player.connection.sendCommand("summon god:fallen_god ~ ~ ~4");
                advance(5);
            }
            case 5 -> {
                java.util.List<net.minecraft.world.entity.Entity> summoned = godNear(mc, 24D);
                boolean found = !summoned.isEmpty();
                boolean hostile = found
                        && com.ziyete.jiuwei.entity.HorrorMobs.isHostileish(summoned.get(0));
                record(found, "God 生物召唤成功（附近 24 格内找到 god:* 实体）");
                record(hostile, "九尾敌对判定把 god 生物认成猎物（isHostileish=true）");
                if (found) {
                    net.minecraft.world.entity.Entity e = summoned.get(0);
                    LOG.info("[GODTRAP] 目标 {} 血量={}/{} 分类={}", e.getType(),
                            (e instanceof net.minecraft.world.entity.LivingEntity le ? le.getHealth() : -1F),
                            (e instanceof net.minecraft.world.entity.LivingEntity le ? le.getMaxHealth() : -1F),
                            e.getType().getCategory());
                }
                LOG.info("[GODTRAP] 阶段5：对 Boss 打 200 伤害，验证「血量≤950 自动回满」已被拦（0.4.166 新加）");
                mc.player.connection.sendCommand(
                        "damage @e[type=god:fallen_god,limit=1,sort=nearest] 200 minecraft:player_attack");
                advance(6);
            }
            case 6 -> {
                java.util.List<net.minecraft.world.entity.Entity> after = godNear(mc, 24D);
                float hp = -1.0F;
                if (!after.isEmpty() && after.get(0) instanceof net.minecraft.world.entity.LivingEntity le) {
                    hp = le.getHealth();
                }
                boolean refillStopped = hp > 0.0F && hp < 950.0F;
                record(refillStopped, "打掉 200 血后没有回满（当前 " + (int) hp + "，期望约 800）");
                LOG.info("[GODTRAP] 阶段6：执行 /jiuwei horror purge 16（TrueDamage.hardKillAny 抹除）");
                mc.player.connection.sendCommand("jiuwei horror purge 16");
                advance(7);
            }
            case 7 -> {
                java.util.List<net.minecraft.world.entity.Entity> left = godNear(mc, 24D);
                record(left.isEmpty(), "God 生物已被抹除（purge 后附近不再有 god:* 实体）");
                if (!left.isEmpty()) {
                    LOG.info("[GODTRAP] 仍存活 {} 个：{}", left.size(), left.get(0).getType());
                }
                advance(8);
            }
            case 8 -> {
                probe(mc);
                advance(9);
            }
            case 9 -> {
                if (probeCount < 10) {
                    probe(mc);
                    advance(9);
                } else {
                    LOG.info("[GODTRAP] ===== 结果 =====");
                    for (String line : REPORT.toString().split("\n")) {
                        LOG.info("[GODTRAP] {}", line);
                    }
                    LOG.info("[GODTRAP] 总结：{}", fails == 0 ? "PASS 全部通过" : ("FAIL " + fails + " 项不通过"));
                    LOG.info("[GODTRAP] 采样结束");
                    LogManager.shutdown();
                    System.exit(0);
                }
            }
            default -> {
            }
        }
    }

    private static void advance(int next) {
        phase = next;
        phaseStart = tick;
    }

    /** 采样一次：真实 TPS（用服务端同步过来的 gameTime 和墙上时间比）+ 周边实体数 + 状态。 */
    private static void probe(Minecraft mc) {
        if (mc.player == null || mc.level == null) {
            probeCount++;
            return;
        }
        long gt = mc.player.level().getGameTime();
        long wall = System.nanoTime() / 1_000_000L;
        if (lastGameTime >= 0 && wall > lastWall) {
            double tps = (gt - lastGameTime) * 1000.0D / (wall - lastWall);
            int near = mc.level.getEntities(mc.player, mc.player.getBoundingBox().inflate(48D), e -> true).size();
            net.minecraft.world.entity.player.Player p = mc.player;
            java.util.Map<String, Integer> hist = new java.util.HashMap<>();
            for (net.minecraft.world.entity.Entity e : mc.level.getEntities(p, p.getBoundingBox().inflate(64D), x -> true)) {
                hist.merge(e.getType().toString(), 1, Integer::sum);
            }
            StringBuilder top = new StringBuilder();
            hist.entrySet().stream().sorted((a, b2) -> b2.getValue() - a.getValue()).limit(5)
                    .forEach(en -> top.append(en.getKey()).append('×').append(en.getValue()).append(' '));
            LOG.info("[GODTRAP] 采样{} TPS={} FPS={} 周边48格实体={} 64格构成={} 位置={},{},{} 落地={} 无重力={} 伞={} 移速属性={} 效果数={}",
                    probeCount, String.format("%.1f", tps), mc.getFps(), near, top.toString(),
                    String.format("%.1f", p.getX()), String.format("%.1f", p.getY()),
                    String.format("%.1f", p.getZ()), p.onGround(), p.isNoGravity(),
                    com.ziyete.jiuwei.client.JiuweiClientState.isParachuteOpen(),
                    String.format("%.3f", p.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED).getValue()),
                    p.getActiveEffects().size());
        }
        lastGameTime = gt;
        lastWall = wall;
        probeCount++;
    }

    /** 附近 24 格内注册名以 god: 开头的实体（召唤成功与否的判据） */
    private static java.util.List<net.minecraft.world.entity.Entity> godNear(Minecraft mc, double r) {
        if (mc.player == null || mc.level == null) {
            return java.util.List.of();
        }
        return mc.level.getEntities(mc.player, mc.player.getBoundingBox().inflate(r), e -> {
            try {
                return net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES
                        .getKey(e.getType()).toString().startsWith("god:");
            } catch (Throwable ignored) {
                return false;
            }
        });
    }

    private static void record(boolean ok, String label) {
        if (!ok) {
            fails++;
        }
        String line = (ok ? "PASS " : "FAIL ") + label;
        REPORT.append(line).append('\n');
        LOG.info("[GODTRAP] {}", line);
    }

    private static void check(Minecraft mc, net.minecraft.world.effect.MobEffect effect, boolean expectPresent,
            String label) {
        MobEffectInstance instance = mc.player.getEffect(effect);
        boolean present = instance != null;
        String detail = present ? ("amp=" + instance.getAmplifier() + " dur=" + instance.getDuration()) : "无";
        boolean ok = present == expectPresent;
        if (!ok) {
            fails++;
        }
        String line = (ok ? "PASS " : "FAIL ") + label + "（期望" + (expectPresent ? "保留" : "消失") + "，实际"
                + (present ? "存在" : "消失") + "：" + detail + "）";
        REPORT.append(line).append('\n');
        LOG.info("[GODTRAP] {}", line);
    }
}
