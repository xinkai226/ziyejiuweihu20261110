package com.ziyete.jiuwei.client;

import com.mojang.logging.LogUtils;
import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.network.JiuweiNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;

/**
 * 双客户端自测：队员这一侧（-Djiuwei.mateui=true）。
 *
 * 流程（都写日志，配合主机日志一起看）：
 *  1. 等 30 秒，然后自动打开背包 —— 打开背包会发 QuestQuery，服务端回一张"队友任务"卡；
 *  2. 打开后每 2.5 秒把 QuestClientState 打出来，看 active / canCancel / title 是不是真的到了；
 *  3. 卡到了就把「取消任务」按钮矩形算出来写日志，再模拟点一下，看主机那边变 1/2 的投票。
 *
 * 正式包里没有这个系统属性，什么都不做。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class QuestMateUiTest {

    private static final Logger LOG = LogUtils.getLogger();
    private static final boolean ENABLED = Boolean.getBoolean("jiuwei.mateui");

    private static int t;
    /** 0=等开背包 1=背包开着看卡 2=已模拟点击 3=收工 */
    private static int stage;
    private static int stageTick;

    private QuestMateUiTest() {}

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (!ENABLED || event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            return;
        }
        t++;
        // 每个阶段都每 2.5 秒打一次卡 + 投票状态，方便对日志/截图
        if (stage >= 1 && stage <= 4 && stageTick % 50 == 1) {
            LOG.info("[mateui] stage={} active={} canCancel={} title='{}' owner='{}' line1='{}' line2='{}'"
                            + " line3='{}' voted={} vote={}/{}(需{}) button='{}'",
                    stage, QuestClientState.isActive(), QuestClientState.canCancel(),
                    QuestClientState.getTitle(), QuestClientState.getOwner(),
                    QuestClientState.getLine1(), QuestClientState.getLine2(), QuestClientState.getLine3(),
                    QuestVoteClientState.isVoted(), QuestVoteClientState.yesCount(),
                    QuestVoteClientState.totalCount(), QuestVoteClientState.requiredCount(),
                    (QuestVoteClientState.isVoted() && QuestVoteClientState.inProgress())
                            ? "撤销同意" : "取消任务");
        }
        switch (stage) {
            case 0 -> {
                if (t > 600) {
                    mc.setScreen(new InventoryScreen(mc.player));
                    LOG.info("[mateui] 已打开背包（这一步会发 QuestQuery 问服务端）");
                    stage = 1;
                    stageTick = 0;
                }
            }
            case 1 -> {
                stageTick++;
                if (stageTick > 200 && QuestClientState.isActive()) {
                    int[] r = JiuweiQuestPanel.cancelRect();
                    LOG.info("[mateui] 取消按钮矩形 x{}-{} y{}-{}（有卡才会画出来）", r[0], r[2], r[1], r[3]);
                    stage = 2;
                    stageTick = 0;
                }
            }
            case 2 -> {
                stageTick++;
                if (stageTick > 200) {
                    LOG.info("[mateui] 模拟点击「取消任务」按钮");
                    JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.QuestCancelPacket());
                    stage = 3;
                    stageTick = 0;
                }
            }
            case 3 -> {
                stageTick++;
                if (stageTick > 200) {
                    LOG.info("[mateui] 再点一次（同一个按钮 = 撤销我自己的同意）");
                    JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.QuestCancelPacket());
                    stage = 4;
                    stageTick = 0;
                }
            }
            case 4 -> {
                stageTick++;
                if (stageTick > 200) {
                    mc.setScreen(null);
                    LOG.info("[mateui] 自测结束，已关背包");
                    stage = 5;
                }
            }
            default -> {
            }
        }
    }
}
