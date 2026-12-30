package com.ziyete.jiuwei.link;

import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.UUID;

/**
 * 玩家与九尾的唯一绑定关系。
 *
 * 规则：一个玩家同一时间只能绑定一只九尾。
 * - 绑定记录存在玩家 NBT（跨存档、跨死亡保留）
 * - 绑定的九尾死亡/丢失后绑定自动失效，玩家可以再拿一只
 * - 蛋只能在"没有绑定"的情况下放置，从源头断掉多只
 */
public final class FoxBinding {

    public static final String TAG_BOUND = "jiuwei:bound_fox";

    private FoxBinding() {}

    public static UUID getBoundUUID(ServerPlayer player) {
        String raw = player.getPersistentData().getString(TAG_BOUND);
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** 取回玩家当前绑定的九尾；已死亡 / 不在本维度 / 换了玩家都会返回 null 并清掉绑定 */
    public static JiuweiFoxEntity getBound(ServerPlayer player) {
        UUID uuid = getBoundUUID(player);
        if (uuid == null) {
            return null;
        }
        if (!(player.level() instanceof ServerLevel level)) {
            return null;
        }
        List<JiuweiFoxEntity> list = level.getEntitiesOfClass(JiuweiFoxEntity.class,
                player.getBoundingBox().inflate(512.0D),
                fox -> uuid.equals(fox.getUUID()));
        if (list.isEmpty()) {
            return null;
        }
        JiuweiFoxEntity fox = list.get(0);
        if (!fox.isAlive() || !fox.isTame() || !player.getUUID().equals(fox.getOwnerUUID())) {
            return null;
        }
        return fox;
    }

    /** 全局搜索（含远处），用于判断"你已经有九尾了" */
    public static JiuweiFoxEntity findAnywhere(ServerPlayer player) {
        UUID uuid = getBoundUUID(player);
        if (uuid == null) {
            return null;
        }
        for (ServerLevel level : player.server.getAllLevels()) {
            var entity = level.getEntity(uuid);
            if (entity instanceof JiuweiFoxEntity fox && fox.isAlive()) {
                return fox;
            }
            // getEntity(uuid) 在实体刚被搬进新区块时可能查不到，再遍历一次实体表兜底
            for (Entity e : level.getAllEntities()) {
                if (e instanceof JiuweiFoxEntity fox && fox.isAlive() && uuid.equals(fox.getUUID())) {
                    return fox;
                }
            }
        }
        return null;
    }

    public static void bind(ServerPlayer player, JiuweiFoxEntity fox) {
        player.getPersistentData().putString(TAG_BOUND, fox.getUUID().toString());
    }

    public static void clear(ServerPlayer player) {
        player.getPersistentData().remove(TAG_BOUND);
    }

    public static boolean isBoundTo(ServerPlayer player, JiuweiFoxEntity fox) {
        UUID uuid = getBoundUUID(player);
        return uuid != null && uuid.equals(fox.getUUID());
    }

    /**
     * 去重：把同一个主人名下多出来的九尾清掉，只留绑定 UUID 那一只。
     *
     * 两个九尾的成因（0.3.74 实测）：跨维度搬运是"重建新实体 + 新 UUID"，绑定记录还指旧 UUID，
     * 复活兜底就把旧的当"丢了"，又补一只；玩家触发不死图腾时再来一次，就叠成两只。
     */
    public static int pruneDuplicates(ServerPlayer player) {
        if (player.server == null) {
            return 0;
        }
        UUID keep = getBoundUUID(player);
        List<JiuweiFoxEntity> owned = new java.util.ArrayList<>();
        for (ServerLevel level : player.server.getAllLevels()) {
            for (Entity e : level.getAllEntities()) {
                if (e instanceof JiuweiFoxEntity fox && fox.isTame()
                        && player.getUUID().equals(fox.getOwnerUUID())) {
                    owned.add(fox);
                }
            }
        }
        if (owned.isEmpty()) {
            return 0;
        }
        JiuweiFoxEntity keeper = null;
        for (JiuweiFoxEntity fox : owned) {
            if (keep != null && keep.equals(fox.getUUID())) {
                keeper = fox;
                break;
            }
        }
        if (keeper == null) {
            // 绑定 UUID 已经对不上任何实体：留下离玩家最近的那只，并把绑定改到它身上
            keeper = owned.get(0);
            double best = Double.MAX_VALUE;
            for (JiuweiFoxEntity fox : owned) {
                if (!fox.isAlive()) {
                    continue;
                }
                double d = fox.distanceToSqr(player);
                if (d < best) {
                    best = d;
                    keeper = fox;
                }
            }
            bind(player, keeper);
        }
        int removed = 0;
        for (JiuweiFoxEntity fox : owned) {
            if (fox != keeper) {
                fox.setRemoved(Entity.RemovalReason.DISCARDED);
                fox.discard();
                removed++;
            }
        }
        if (removed > 0) {
            com.mojang.logging.LogUtils.getLogger().info(
                    "[九尾去重] {} 名下多余的九尾已清理 {} 只，保留 uuid={}",
                    player.getName().getString(), removed, keeper.getUUID());
        }
        return removed;
    }
}
