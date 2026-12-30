package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.network.JiuweiNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.WanderingTrader;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 补给兵长按判定（纯客户端）。
 *
 * <p>右键按下时如果瞄的是流浪商人（补给兵就是改成流浪商人的那只），开始计时：
 * <ul>
 *   <li>松手时不满 {@value #HOLD_TICKS} tick → 发 {@code SupplyRefillPacket}，服务端补给；</li>
 *   <li>按键按满 → 发 {@code SupplyStreakOpenPacket}，服务端验身份后回包开界面，
 *       并且这次松手不再补给了（不会「又补给又弹界面」）。</li>
 * </ul>
 *
 * <p>服务端还各自有校验和兜底，所以这里宁可有漏判也不能误判成别的商人。
 * 2 秒 = 40 tick，与原版打字/进食的按住节奏不冲突。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class SupplyHoldClient {

    public static final int HOLD_TICKS = 40;

    private static boolean holding;
    private static int holdTicks;
    private static boolean openedOnThisHold;
    private static boolean wasDown;

    private SupplyHoldClient() {}

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            reset();
            return;
        }
        // 开着界面（背包、聊天等）时不参与判定
        boolean down = mc.screen == null && mc.options.keyUse.isDown();

        if (down && !wasDown && !holding) {
            // 只在"瞄到实体"的时候开始计时；面向空气/方块不计
            if (mc.hitResult instanceof EntityHitResult hit && hit.getEntity() instanceof WanderingTrader) {
                holding = true;
                holdTicks = 0;
                openedOnThisHold = false;
            }
        }

        if (holding) {
            if (down) {
                holdTicks++;
                if (holdTicks >= HOLD_TICKS && !openedOnThisHold) {
                    openedOnThisHold = true;
                    JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.SupplyStreakOpenPacket());
                }
            } else if (wasDown) {
                // 松手：没开界面就按单击处理
                if (!openedOnThisHold) {
                    JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.SupplyRefillPacket());
                }
                reset();
            }
        }
        wasDown = down;
    }

    /** 换服 / 退世界时清状态，避免跨存档残留 */
    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        reset();
    }

    private static void reset() {
        holding = false;
        holdTicks = 0;
        openedOnThisHold = false;
        wasDown = false;
    }
}
