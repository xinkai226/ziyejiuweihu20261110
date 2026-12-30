package com.ziyete.jiuwei.event;

import com.mojang.logging.LogUtils;
import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.link.Movement;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 滑铲节奏自检（只在 -Djiuwei.slidetest=true 时生效），对着 COD 的手感验：
 * t=200：冲刺 → 第一次滑（应当成功，速度 ≈ 1.45 格/tick）
 * t=205：0.25 秒内再按（应当被忽略，动作还没走完）
 * t=230：1.5 秒后再按（应当成功）
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class JiuweiSlideTest {

    private static final org.slf4j.Logger LOG = LogUtils.getLogger();
    private static final boolean ENABLED = Boolean.getBoolean("jiuwei.slidetest");
    private static final String TAG_READY = "jiuwei:slide_ready";

    private static int t;
    private static net.minecraft.world.phys.Vec3 startPos;

    private JiuweiSlideTest() {}

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (!ENABLED || event.phase != TickEvent.Phase.END) {
            return;
        }
        t++;
        if (event.getServer().getPlayerList().getPlayers().isEmpty()) {
            return;
        }
        ServerPlayer player = event.getServer().getPlayerList().getPlayers().get(0);
        if (t == 226 && startPos != null) {
            LOG.info("[滑铲测] 滑完位移={} 格（起滑点 → 现在，原 12 tick 约 4.8 格）",
                    String.format("%.2f", player.position().distanceTo(startPos)));
            return;
        }
        if (t == 202) {
            // 滑铲中按空格（等价于服务端收到 jump 包后给 0.42 的竖直速度）
            var mv = player.getDeltaMovement();
            player.setDeltaMovement(mv.x, 0.42D, mv.z);
            player.hurtMarked = true;
            LOG.info("[滑铲测] 滑铲中起跳，y 速度={}", String.format("%.2f", player.getDeltaMovement().y));
            return;
        }
        if (t == 206) {
            LOG.info("[滑铲测] 起跳 4 tick 后：y={}（应明显高于起滑点 y） 离地={}",
                    String.format("%.2f", player.getY()), !player.onGround());
            return;
        }
        if (t != 200 && t != 205 && t != 230) {
            return;
        }
        player.setSprinting(true);
        long before = player.getPersistentData().getLong(TAG_READY);
        Movement.slide(player);
        long after = player.getPersistentData().getLong(TAG_READY);
        if (t == 200) {
            startPos = player.position();
        }
        var m = player.getDeltaMovement();
        LOG.info("[滑铲测] t={} 冲刺={} 地面={} 触发={} 速度=({}, {}, {})",
                t, player.isSprinting(), player.onGround(), after != before,
                String.format("%.2f", m.x), String.format("%.2f", m.y), String.format("%.2f", m.z));
    }
}
