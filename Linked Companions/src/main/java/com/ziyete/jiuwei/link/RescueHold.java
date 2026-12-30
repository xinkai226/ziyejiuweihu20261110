package com.ziyete.jiuwei.link;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * “长按 F 救援”的服务器侧状态。
 *
 * 规则（和对九尾按 F 的感觉一致）：
 * - 准星要对着倒地的玩家（35° 锥形 + 有视线）
 * - 距离必须 3 格内
 * - 一直按住 F，客户端每 5 tick 补一次心跳；松手或看开立刻失效
 * 只有这里判定通过的人，才算“正在救援”，倒地玩家那边才会涨救援进度。
 */
public final class RescueHold {

    /** 心跳超时：客户端每 5 tick 补一次，40 tick 没新包就当松手了 */
    private static final int TIMEOUT_TICKS = 40;
    /** 距离容差（比 3 格略宽一点，免得卡在边界上反复失败） */
    private static final double RANGE = Downed.RESCUE_RANGE + 0.3D;
    /** 准星锥形半角 */
    private static final double CONE_DEG = 35.0D;

    private static final Map<UUID, Entry> HOLDS = new HashMap<>();

    private record Entry(int targetId, long expiresAt) {}

    private RescueHold() {}

    /** 客户端说“我正按住 F 救这个实体”；不合规就清掉 */
    public static void hold(ServerPlayer rescuer, int targetId) {
        if (rescuer == null || Downed.isDowned(rescuer)) {
            HOLDS.remove(rescuer == null ? null : rescuer.getUUID());
            return;
        }
        ServerPlayer target = playerById(rescuer, targetId);
        if (target == null || !Downed.isDowned(target) || !looksAt(rescuer, target)) {
            HOLDS.remove(rescuer.getUUID());
            return;
        }
        HOLDS.put(rescuer.getUUID(), new Entry(targetId, now(rescuer) + TIMEOUT_TICKS));
    }

    /** 松手 / 看开 / 换目标 */
    public static void release(ServerPlayer rescuer) {
        if (rescuer != null) {
            HOLDS.remove(rescuer.getUUID());
        }
    }

    /** 这个人此刻是不是正在救 downed（每 tick 复核距离与准星，防止按住 F 转身跑） */
    public static boolean isRescuing(ServerPlayer rescuer, ServerPlayer downed) {
        if (rescuer == null || downed == null || rescuer == downed) {
            return false;
        }
        Entry e = HOLDS.get(rescuer.getUUID());
        if (e == null || e.targetId() != downed.getId()) {
            return false;
        }
        if (now(rescuer) > e.expiresAt()) {
            HOLDS.remove(rescuer.getUUID());
            return false;
        }
        return rescuer.level() == downed.level()
                && rescuer.distanceTo(downed) <= RANGE
                && looksAt(rescuer, downed);
    }

    /** 服务器每 tick 清一次过期心跳，避免表越攒越大 */
    public static void tick(net.minecraft.server.MinecraftServer server) {
        if (HOLDS.isEmpty()) {
            return;
        }
        Iterator<Map.Entry<UUID, Entry>> it = HOLDS.entrySet().iterator();
        while (it.hasNext()) {
            Entry e = it.next().getValue();
            if (server.overworld().getGameTime() > e.expiresAt()) {
                it.remove();
            }
        }
    }

    private static long now(ServerPlayer player) {
        return player.level().getGameTime();
    }

    private static ServerPlayer playerById(ServerPlayer from, int id) {
        Entity e = from.level().getEntity(id);
        return e instanceof ServerPlayer sp ? sp : null;
    }

    /** 准星锥形 + 视线判定，和客户端 aimedDowned 保持一致 */
    private static boolean looksAt(ServerPlayer from, ServerPlayer target) {
        if (from.distanceTo(target) > RANGE) {
            return false;
        }
        if (!from.hasLineOfSight(target)) {
            return false;
        }
        Vec3 eye = from.getEyePosition();
        Vec3 dir = target.getBoundingBox().getCenter().subtract(eye);
        if (dir.lengthSqr() < 0.0001D) {
            return true;
        }
        double cos = dir.normalize().dot(from.getLookAngle().normalize());
        return cos >= Math.cos(Math.toRadians(CONE_DEG));
    }
}
