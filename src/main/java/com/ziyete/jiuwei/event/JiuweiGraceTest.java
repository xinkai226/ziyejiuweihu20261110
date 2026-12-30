package com.ziyete.jiuwei.event;

import com.mojang.logging.LogUtils;
import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 不死图腾节奏自检（只在 -Djiuwei.gracetest=true 时生效）：
 * t=200：先把存档里带进来的旧效果和旧时间点清干净，让九尾重新给一次
 * t=240：打印这次给的剩余时长 + 距下次可给的时间（应 ≈ 3 分钟 / ≈ 8 分钟）
 * t=260：手动摘掉效果（模拟被挡一次，但不写 5 分钟冷却）
 * t=500：12 秒后再看，效果应当还是"没有"（说明不会立刻补回来）
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class JiuweiGraceTest {

    private static final org.slf4j.Logger LOG = LogUtils.getLogger();
    private static final boolean ENABLED = Boolean.getBoolean("jiuwei.gracetest");

    private static int t;
    private static boolean removed;

    private JiuweiGraceTest() {}

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (!ENABLED || event.phase != TickEvent.Phase.END) {
            return;
        }
        if (++t < 200 || event.getServer().getPlayerList().getPlayers().isEmpty()) {
            return;
        }
        ServerPlayer player = event.getServer().getPlayerList().getPlayers().get(0);
        long now = player.level().getGameTime();

        if (t == 200) {
            player.removeEffect(JiuweiMod.UNDYING.get());
            player.getPersistentData().putLong(JiuweiFoxEntity.TAG_GRACE_NEXT, 0L);
            LOG.info("[图腾测] 已清掉旧效果/旧时间点，等九尾重新给一次");
            return;
        }
        if (t == 240) {
            MobEffectInstance eff = player.getEffect(JiuweiMod.UNDYING.get());
            long next = player.getPersistentData().getLong(JiuweiFoxEntity.TAG_GRACE_NEXT);
            LOG.info("[图腾测] 新给的效果：有={} 剩余={}秒 下次可给=+{}秒",
                    eff != null, eff == null ? -1 : eff.getDuration() / 20, (next - now) / 20);
            return;
        }
        if (!removed && t >= 260) {
            removed = true;
            player.removeEffect(JiuweiMod.UNDYING.get());
            LOG.info("[图腾测] 已摘掉效果（模拟被挡一次）");
            return;
        }
        if (removed && t == 500) {
            LOG.info("[图腾测] 12 秒后再看：效果={}（应为 false，说明不会立刻补回来）",
                    player.hasEffect(JiuweiMod.UNDYING.get()));
        }
    }
}
