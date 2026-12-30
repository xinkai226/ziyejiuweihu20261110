package com.ziyete.jiuwei.compat;

import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 主动清除 The God（modid {@code god}）留给玩家的"拖人"效果。
 *
 * <p>{@code GodTrapEffectMixin} 只能拦住"新施加"的效果，拦不住下面这几种漏网：
 * <ul>
 *   <li>{@code PlayerlookProcedure}：只要 {@code watcher} 变量为 true，<b>每个玩家 tick</b> 都重新挂
 *       {@code SLOWNESS} 300 tick / <b>255 级</b>（255 级 ≈ 速度归零，等于定身）；时长只有 300 tick，
 *       但每 tick 刷新，所以表现为"永远走不动"。</li>
 *   <li>补丁装上之前就已经挂在玩家身上、并且写进存档的 99999 tick 旧效果。</li>
 * </ul>
 *
 * <p>所以这里每个 tick 直接扫玩家身上这三样，只要是"机关档"就立刻 {@code removeEffect}：
 * 等级 ≥200，或时长 ≥5000 tick。自己模组的"倒地"（慢速 III / 200 tick）不会被误清。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class GodTrapCleaner {

    private static final Logger LOG = LoggerFactory.getLogger("jiuwei-god");

    /** 日志去重：同一种效果+档位只打一次，避免每 tick 刷屏。 */
    private static final Set<String> LOGGED = new LinkedHashSet<>();

    private GodTrapCleaner() {
    }

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (!(event.player instanceof ServerPlayer player)) {
            return;
        }
        strip(player, MobEffects.MOVEMENT_SLOWDOWN);
        strip(player, MobEffects.DIG_SLOWDOWN);
        strip(player, MobEffects.BLINDNESS);
    }

    private static void strip(ServerPlayer player, MobEffect effect) {
        MobEffectInstance instance = player.getEffect(effect);
        if (instance == null) {
            return;
        }
        int amplifier = instance.getAmplifier();
        int duration = instance.getDuration();
        boolean trapGrade = amplifier >= 200 || duration >= 5000;
        if (!trapGrade) {
            return;
        }
        player.removeEffect(effect);
        String key = player.getUUID() + "|" + effect.getDescriptionId() + "|" + amplifier + "|" + duration;
        if (LOGGED.add(key)) {
            LOG.info("[九尾] 已清除拖人效果 {}（等级 {}，{} tick）", effect.getDescriptionId(), amplifier + 1, duration);
        }
    }
}
