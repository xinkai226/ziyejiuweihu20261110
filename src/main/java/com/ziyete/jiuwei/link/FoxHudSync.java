package com.ziyete.jiuwei.link;

import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import com.ziyete.jiuwei.network.FoxHudPacket;
import com.ziyete.jiuwei.network.JiuweiNetwork;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.PacketDistributor;

/**
 * 每秒推一次"宠物头像"状态给客户端（左下角状态面板用）。
 *
 * 三种状态：
 * - 不在附近 / 走散 / 没绑 → HIDDEN（客户端整格不画）
 * - 活着且在 64 格内 → ALIVE（彩色狐脸）
 * - 正在复活倒计时 → DEAD（灰脸 + 剩余秒数）
 */
public final class FoxHudSync {

    public static final byte HIDDEN = 0;
    public static final byte ALIVE = 1;
    public static final byte DEAD = 2;
    /** 超过这个距离就算"走散"，面板那格不显示 */
    public static final double NEAR = 64.0D;

    private FoxHudSync() {}

    public static void tick(ServerPlayer player) {
        if (player.tickCount % 20 != 0) {
            return;
        }
        byte state = HIDDEN;
        int variant = 0;
        int sec = 0;
        // 上场的是霜风狼：状态栏头像必须换成狼，不能还挂九尾的狐脸（0.6.26）
        if (Companions.isWolf(player)) {
            // 0.6.50：只要上场的是霜风狼，variant 就固定给 2（背包效果栏据此列狼的被动）。
            // state 仍然只管"头像那格画不画"（活着且 64 格内才画），不参与被动显示判断。
            variant = 2;
            com.ziyete.jiuwei.entity.FrostwolfEntity wolf = FrostwolfLink.findBound(player);
            if (wolf != null && wolf.isAlive()
                    && wolf.level() == player.level()
                    && player.distanceTo(wolf) <= NEAR) {
                state = ALIVE;
            } else if (WolfRevive.pending(player)) {
                // 0.6.52：霜风狼真死读秒 / 到点待放时，头像要跟九尾一样"压灰 + 叠剩余秒数"，
                // 以前这条分支只判活体，读秒期会被推成 HIDDEN，头像整格消失（看不到倒计时）
                state = DEAD;
                sec = WolfRevive.secondsLeft(player);
            }
            JiuweiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                    new FoxHudPacket(state, variant, sec));
            return;
        }
        if (FoxRevive.pending(player)) {
            state = DEAD;
            variant = player.getPersistentData().getInt(FoxRevive.TAG_VARIANT);
            sec = FoxRevive.secondsLeft(player);
        } else {
            JiuweiFoxEntity fox = FoxBinding.getBound(player);
            if (fox != null && fox.isAlive()) {
                variant = fox.getVariant();
                if (fox.level() == player.level() && player.distanceTo(fox) <= NEAR) {
                    state = ALIVE;
                }
            }
        }
        JiuweiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                new FoxHudPacket(state, variant, sec));
    }
}
