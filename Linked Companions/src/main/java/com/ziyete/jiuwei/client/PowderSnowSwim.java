package com.ziyete.jiuwei.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * 冰九尾的"细雪浮游"必须客户端做：服务端改玩家的 deltaMovement 是无效的
 * （玩家位置由客户端说了算），以前那条只写在 FormPassive（服务端）里，
 * 所以实机上"没浮起来"。
 *
 * <p>这里每 tick 在客户端给正在踩细雪的链接态冰九尾玩家一个稳定上浮速度，
 * 表现就像在水里游泳往上游。
 */
public final class PowderSnowSwim {

    /** 每 tick 上浮速度：0.14 ≈ 2.8 格/秒，能顶掉细雪自身的下沉 */
    private static final double RISE = 0.14D;
    /** 链接态额外再顶一点，杜绝"陷进细雪" */
    private static final double RISE_LINKED = 0.20D;

    private PowderSnowSwim() {}

    public static void tick() {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        if (!player.isInPowderSnow) {
            return;
        }
        // 只有冰九尾形态有这条（紫夜没有）；而且必须是"链接态"或"绑定九尾就在附近"，
        // 否则没狐的普通玩家变体默认是 0，会白送一条浮游
        if (JiuweiClientState.getVariant() != 0) {
            return;
        }
        boolean linked = JiuweiClientState.isLinked();
        boolean boundNear = JiuweiClientState.getFoxHudState() == 1;   // 1 = ALIVE
        if (!linked && !boundNear) {
            return;
        }
        Vec3 motion = player.getDeltaMovement();
        double up = linked ? RISE_LINKED : RISE;
        if (motion.y < up) {
            player.setDeltaMovement(motion.x, up, motion.z);
            player.setTicksFrozen(0);
        }
    }
}
