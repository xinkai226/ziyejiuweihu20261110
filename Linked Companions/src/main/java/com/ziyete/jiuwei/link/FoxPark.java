package com.ziyete.jiuwei.link;

import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.entity.Entity;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 0.6.16：宠物停放。
 * <p>
 * 触发：
 * - 主人离线满 60 秒（真实时间 wall clock，不是游戏 tick）→ 狐狸实体移出世界；
 * - 主人切旁观者 → 立刻移出世界。
 * <p>
 * 表现与恢复：
 * - 不是隐身 + 关碰撞，是直接 discard 掉实体，别的模组看不到"幽灵狐狸"；
 * - 左下宠物头像保持原样（绑定记录不动）；
 * - 狐狸复活倒计时照走、不暂停；倒计时走完主人还没回来就继续隐藏，回来了直接重建；
 * - 半途回来按剩余秒继续等（倒计时没走完就不补生成）。
 */
public final class FoxPark {

    /** 玩家 NBT：这只狐狸当前处于停放态（世界里没有它的实体） */
    public static final String TAG_PARKED = "jiuwei:fox_parked";
    /** 主人离线满多久才停放（真实时间，用户口径 60 秒） */
    public static final long OFFLINE_WAIT_MS = 60_000L;
    private static final String DATA_NAME = "jiuwei_fox_park";

    private FoxPark() {
    }

    public static boolean isParked(ServerPlayer player) {
        return player.getPersistentData().getBoolean(TAG_PARKED);
    }

    /** 登录：离线超过 60 秒的，世界里的狐狸直接按停放处理 */
    public static void onLogin(ServerPlayer player) {
        Data data = data(player.server);
        if (data == null) {
            return;
        }
        Long since = data.remove(player.getUUID());
        if (since != null && System.currentTimeMillis() - since >= OFFLINE_WAIT_MS) {
            player.getPersistentData().putBoolean(TAG_PARKED, true);
            com.mojang.logging.LogUtils.getLogger().info(
                    "[停放] {} 离线 {} 秒，回来先按停放处理（等 tick 把旧实体移出世界）",
                    player.getName().getString(), (System.currentTimeMillis() - since) / 1000L);
        }
    }

    /** 下线：记真实时间戳，供 60 秒判定 */
    public static void onLogout(ServerPlayer player) {
        Data data = data(player.server);
        if (data != null) {
            data.put(player.getUUID(), System.currentTimeMillis());
        }
    }

    /** 把狐狸移出世界（不是杀死，不发死亡事件，不碰复活倒计时） */
    public static void park(ServerPlayer player, String why) {
        if (player == null || isParked(player)) {
            return;
        }
        JiuweiFoxEntity fox = FoxBinding.findAnywhere(player);
        if (fox == null) {
            fox = FoxBinding.getBound(player);
        }
        if (fox != null) {
            fox.setTarget(null);
            fox.discard();
        }
        player.getPersistentData().putBoolean(TAG_PARKED, true);
        com.mojang.logging.LogUtils.getLogger().info(
                "[停放] {} 的九尾已移出世界（{}），复活倒计时照走",
                player.getName().getString(), why);
    }

    /** 恢复：倒计时没走完就继续等，走完了（或压根没挂）就重建 */
    public static void restore(ServerPlayer player) {
        if (player == null || !isParked(player)) {
            return;
        }
        player.getPersistentData().remove(TAG_PARKED);
        if (FoxRevive.pending(player)) {
            com.mojang.logging.LogUtils.getLogger().info(
                    "[停放] {} 回来了，但复活倒计时还剩 {} 秒，继续等",
                    player.getName().getString(), FoxRevive.secondsLeft(player));
            return;
        }
        FoxRevive.respawnAt(player);
        com.mojang.logging.LogUtils.getLogger().info(
                "[停放] {} 回来了，九尾重建", player.getName().getString());
    }

    /** 每 tick（只对在线玩家）：旁观者 / 倒下立刻停放，退出旁观或复活立刻恢复 */
    public static void tick(ServerPlayer player) {
        if (player.isSpectator()) {
            park(player, "切到旁观者");
            return;
        }
        // 0.6.41（用户口径）：死亡界面期间也收，别让它在没人的情况下留在世界里挨揍；
        // 复活那一帧 isAlive 变真，下面的 restore 会把它放回来
        if (!player.isAlive()) {
            park(player, "玩家已倒下");
            return;
        }
        if (isParked(player)) {
            restore(player);
        }
    }

    /** 每 20 tick：主人已经不在线、且离线超过 60 秒的狐狸，从世界里移走 */
    public static void tickServer(MinecraftServer server) {
        if (server == null) {
            return;
        }
        Data data = data(server);
        if (data == null || data.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        for (ServerLevel level : server.getAllLevels()) {
            for (Entity e : level.getAllEntities()) {
                if (!(e instanceof JiuweiFoxEntity fox) || !fox.isTame() || fox.getOwnerUUID() == null) {
                    continue;
                }
                if (server.getPlayerList().getPlayer(fox.getOwnerUUID()) != null) {
                    continue;
                }
                Long since = data.get(fox.getOwnerUUID());
                if (since == null) {
                    continue;
                }
                if (now - since >= OFFLINE_WAIT_MS) {
                    com.mojang.logging.LogUtils.getLogger().info(
                            "[停放] 主人离线 {} 秒，九尾 {} 移出世界",
                            (now - since) / 1000L, fox.getUUID());
                    fox.setTarget(null);
                    fox.discard();
                }
            }
        }
    }

    private static Data data(MinecraftServer server) {
        if (server == null) {
            return null;
        }
        ServerLevel overworld = server.overworld();
        return overworld.getDataStorage().computeIfAbsent(
                Data::load, Data::new, DATA_NAME);
    }

    /** 世界级账本（玩家离线时写不进他的 NBT） */
    public static class Data extends SavedData {

        private final Map<UUID, Long> offlineAt = new HashMap<>();

        public static Data load(CompoundTag tag) {
            Data data = new Data();
            ListTag list = tag.getList("players", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag one = list.getCompound(i);
                try {
                    data.offlineAt.put(UUID.fromString(one.getString("id")), one.getLong("at"));
                } catch (IllegalArgumentException ignored) {
                }
            }
            return data;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            ListTag list = new ListTag();
            for (Map.Entry<UUID, Long> e : offlineAt.entrySet()) {
                CompoundTag one = new CompoundTag();
                one.putString("id", e.getKey().toString());
                one.putLong("at", e.getValue());
                list.add(one);
            }
            tag.put("players", list);
            return tag;
        }

        public Long get(UUID id) {
            return offlineAt.get(id);
        }

        public void put(UUID id, long at) {
            offlineAt.put(id, at);
            setDirty();
        }

        public Long remove(UUID id) {
            Long old = offlineAt.remove(id);
            if (old != null) {
                setDirty();
            }
            return old;
        }

        public boolean isEmpty() {
            return offlineAt.isEmpty();
        }
    }
}
