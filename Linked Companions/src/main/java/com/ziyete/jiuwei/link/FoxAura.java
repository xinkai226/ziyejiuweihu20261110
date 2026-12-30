package com.ziyete.jiuwei.link;

import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;

/**
 * 九尾光环：
 * - 主人进入九尾 10 格内 → 持续夜视（每 20 tick 续一次时长）
 * - 走出 10 格 → 夜视只剩 3 秒，到点自动失效
 * - 九尾本体常亮轮廓（在实体里 setGlowingTag），黑暗里也能看见它在哪
 */
public final class FoxAura {

    /** 夜视范围：10 格 */
    public static final double NIGHT_VISION_RANGE = 10.0D;
    /** 范围内一次给 32 秒，足够跨过 20 tick 的检查间隔 */
    public static final int NV_REFRESH_TICKS = 640;
    /** 离开范围后只保留 3 秒 */
    public static final int NV_FADE_TICKS = 60;
    private static final String TAG_NV_ON = "jiuwei:fox_nv_on";

    private FoxAura() {}

    public static void tick(ServerPlayer player) {
        JiuweiFoxEntity fox = LinkState.findBoundAnywhere(player);
        boolean inRange = fox != null && fox.isAlive()
                && fox.distanceToSqr(player) <= NIGHT_VISION_RANGE * NIGHT_VISION_RANGE;
        // 队内共享：自己没带九尾、或者离自己的九尾太远时，队友的九尾也在范围内就照样给夜视
        if (!inRange) {
            inRange = squadFoxNear(player, NIGHT_VISION_RANGE) != null;
        }
        if (!inRange) {
            fade(player);
            return;
        }
        MobEffectInstance cur = player.getEffect(MobEffects.NIGHT_VISION);
        // 没有 / 快到期就续上；玩家自己有更长的夜视药水则不打扰
        if (cur == null || cur.getDuration() < NV_REFRESH_TICKS) {
            player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION,
                    NV_REFRESH_TICKS, 0, true, false, true));
        }
        player.getPersistentData().putBoolean(TAG_NV_ON, true);
    }

    /**
     * 附近属于"队友"的九尾（不含自己的）。
     *
     * 队伍共享时只借它的光环（夜视这类被动），行囊、装备、升级仍然只属于主人，
     * 所以这里只拿"位置上有没有"这一个信息，不碰任何主人数据。
     */
    private static JiuweiFoxEntity squadFoxNear(ServerPlayer player, double range) {
        if (!(player.level() instanceof net.minecraft.server.level.ServerLevel level)) {
            return null;
        }
        java.util.List<JiuweiFoxEntity> list = level.getEntitiesOfClass(JiuweiFoxEntity.class,
                player.getBoundingBox().inflate(range), f -> {
                    if (!f.isAlive() || !f.isTame()) {
                        return false;
                    }
                    java.util.UUID owner = f.getOwnerUUID();
                    if (owner == null || owner.equals(player.getUUID())) {
                        return false;
                    }
                    if (level.getServer() == null) {
                        return false;
                    }
                    net.minecraft.server.level.ServerPlayer o =
                            level.getServer().getPlayerList().getPlayer(owner);
                    return o != null && Squad.sameSquad(player, o);
                });
        if (list.isEmpty()) {
            return null;
        }
        JiuweiFoxEntity best = list.get(0);
        double bestSqr = best.distanceToSqr(player);
        for (JiuweiFoxEntity f : list) {
            double d = f.distanceToSqr(player);
            if (d < bestSqr) {
                bestSqr = d;
                best = f;
            }
        }
        return best;
    }

    /** 出范围：把九尾给的夜视砍成 3 秒 */
    private static void fade(ServerPlayer player) {
        var data = player.getPersistentData();
        if (!data.getBoolean(TAG_NV_ON)) {
            return;
        }
        data.putBoolean(TAG_NV_ON, false);
        MobEffectInstance cur = player.getEffect(MobEffects.NIGHT_VISION);
        // 只砍"自己给的那段"，玩家自备的长夜视不动
        if (cur != null && cur.getDuration() <= NV_REFRESH_TICKS + 20) {
            player.removeEffect(MobEffects.NIGHT_VISION);
            player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION,
                    NV_FADE_TICKS, 0, true, false, true));
        }
    }
}
