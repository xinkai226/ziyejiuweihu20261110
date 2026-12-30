package com.ziyete.jiuwei.link;

import com.ziyete.jiuwei.entity.FrostwolfEntity;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 霜风狼的"停放"：玩家切旁观 / 玩家倒下时，把狼移出世界收进兜里，玩家回来再放出来。
 *
 * 和九尾那边 {@link FoxPark} 是同一套口径（0.6.41 对齐）：
 * 旁观者 → 收，死亡界面 → 收（用户口径"一死就隐藏、重生再放"），活了且非旁观 → 放。
 *
 * 收 = {@link FrostwolfLink#store}（存血 + discard + 解绑），不是杀死：不发死亡事件、
 * 不挂复活倒计时、不扣血。放 = {@link FrostwolfLink#restore}，按存档血量重新召回来。
 *
 * <p>注意别和 {@code FrostwolfEntity#isParked()} 搞混：那个是"合体态收在玩家身上"
 * （缩碰撞箱 + 隐形 + 玩家身上画影子狼），这里的停放是整只移出世界，两个标记各管一段。
 */
public final class WolfPark {

    /** 玩家 NBT：霜风狼当前被收着（世界里没有它） */
    public static final String TAG_PARKED = "jiuwei:wolf_parked_out";
    /** 主人离线满多久把狼收进兜里（真实时间，与九尾同口径 60 秒） */
    public static final long OFFLINE_WAIT_MS = 60_000L;
    private static final String DATA_NAME = "jiuwei_wolf_park";

    private WolfPark() {}

    public static boolean isParked(ServerPlayer player) {
        return player != null && player.getPersistentData().getBoolean(TAG_PARKED);
    }

    /** 把狼移出世界（不是杀死，不发死亡事件，不碰复活倒计时） */
    public static void park(ServerPlayer player, String why) {
        if (player == null || isParked(player)) {
            return;
        }
        // 狼已经死了、正在等复活：交给 WolfRevive，别在这里再 store 一遍
        // （store 会清 UUID 与血量，重复调用会把复活后的血量弄丢）
        if (WolfRevive.pending(player)) {
            player.getPersistentData().putBoolean(TAG_PARKED, true);
            return;
        }
        FrostwolfLink.store(player);
        player.getPersistentData().putBoolean(TAG_PARKED, true);
        com.mojang.logging.LogUtils.getLogger().info(
                "[停放] {} 的霜风狼已收进兜里（{}）",
                player.getName().getString(), why);
    }

    /** 放回来：复活没走完就继续等，走完了（或压根没挂）就重建 */
    public static void restore(ServerPlayer player) {
        if (player == null || !isParked(player)) {
            return;
        }
        player.getPersistentData().remove(TAG_PARKED);
        // 还在等复活 → 交给 WolfRevive.tick 到点放
        if (WolfRevive.pending(player)) {
            com.mojang.logging.LogUtils.getLogger().info(
                    "[停放] {} 回来了，但霜风狼复活还剩 {} 秒，继续等",
                    player.getName().getString(), WolfRevive.secondsLeft(player));
            return;
        }
        // 当前上场的是九尾 → 狼继续收着，等切过来再放
        if (!Companions.isWolf(player)) {
            return;
        }
        FrostwolfLink.restore(player);
        com.mojang.logging.LogUtils.getLogger().info(
                "[停放] {} 回来了，霜风狼重建", player.getName().getString());
    }

    /** 每 tick（只对在线玩家）：旁观者 / 倒下 → 立刻收，活了 → 放 */
    public static void tick(ServerPlayer player) {
        if (player == null) {
            return;
        }
        if (player.isSpectator()) {
            park(player, "切到旁观者");
            return;
        }
        // 死亡界面 / 复活动画期间：用户口径"一死就隐藏"
        if (!player.isAlive()) {
            park(player, "玩家已倒下");
            return;
        }
        if (isParked(player)) {
            restore(player);
        }
    }

    // ------------------------------------------------------------ 退出 / 重进（0.6.47）

    /**
     * 下线：人被请下狼背，狼留在原地。
     * <p>
     * 用户报"退出后坐在宠物上，宠物也一同消失"：原版 {@code Player} 存档在乘客状态下会写
     * {@code RootVehicle}，那只狼就被打包进玩家存档、重进前世界里的狼不见了。
     * 这里先 {@code stopRiding()}，并把当前血量记进账本，重进后按剩余血量重建。
     */
    public static void onLogout(ServerPlayer player) {
        if (player == null) {
            return;
        }
        Data data = data(player.server);
        if (data == null) {
            return;
        }
        float hp = 0F;
        if (player.getVehicle() instanceof FrostwolfEntity wolf) {
            hp = wolf.getHealth();
            player.getPersistentData().putFloat(FrostwolfLink.TAG_WOLF_HEALTH, hp);
            player.stopRiding();
            com.mojang.logging.LogUtils.getLogger().info(
                    "[停放] {} 下线时正骑着霜风狼，先把人请下来（狼留在原地 · 血 {}）",
                    player.getName().getString(), (int) hp);
        }
        FrostwolfEntity bound = FrostwolfLink.findBound(player);
        if (bound != null && hp <= 0F) {
            hp = bound.getHealth();
        }
        // 0.6.66：单人存档一退出，服务端跟着停，tickServer 根本没机会把狼收走 ——
        // 狼会连着存档留在世界里，下次进来"找不到就新建"就叠成第二只（重进 4 次 = 4 只）。
        // 非合体态直接收进兜里（合体态不动，免得把合体关系打断）。
        if (player.server != null && player.server.isSingleplayer()
                && !FrostwolfLink.isLinked(player)) {
            park(player, "单人世界下线");
        }
        data.put(player.getUUID(), System.currentTimeMillis(), hp);
    }

    /**
     * 重进：先兜底清掉存档里残留的 RootVehicle（上次骑在狼上退出的话，
     * 原版会让玩家一进世界就坐回狼背上），再按离线时长决定是留在原地还是收进兜里。
     */
    public static void onLogin(ServerPlayer player) {
        if (player == null) {
            return;
        }
        if (player.getVehicle() instanceof FrostwolfEntity wolf) {
            player.stopRiding();
            com.mojang.logging.LogUtils.getLogger().info(
                    "[停放] {} 重进时带着存档里的骑乘关系，已请下狼背", player.getName().getString());
        }
        Data data = data(player.server);
        if (data == null) {
            return;
        }
        long[] rec = data.remove(player.getUUID());
        if (rec == null) {
            return;
        }
        if (rec[1] > 0F) {
            player.getPersistentData().putFloat(FrostwolfLink.TAG_WOLF_HEALTH, (float) rec[1]);
        }
        if (System.currentTimeMillis() - rec[0] >= OFFLINE_WAIT_MS) {
            // 0.6.66：离线久不等于狼已经被收走。先按锚点读区块找一遍 —— 找得到就照常跟随；
            // 摸不到才按停放处理。旧逻辑无条件置停放，会走 restore 重建，而旧狼还躺在世界里，
            // 于是每重进一次多一只（用户报"重进世界出现 4 只霜风狼 + 1 只九尾"）。
            if (FrostwolfLink.findBound(player) != null || WolfFollow.locate(player) != null) {
                com.mojang.logging.LogUtils.getLogger().info(
                        "[停放] {} 离线 {} 秒，霜风狼仍在世界里，按正常跟随处理",
                        player.getName().getString(), (System.currentTimeMillis() - rec[0]) / 1000L);
            } else {
                player.getPersistentData().putBoolean(TAG_PARKED, true);
                com.mojang.logging.LogUtils.getLogger().info(
                        "[停放] {} 离线 {} 秒，霜风狼摸不到，按停放处理（等 tick 重建）",
                        player.getName().getString(), (System.currentTimeMillis() - rec[0]) / 1000L);
            }
        }
    }

    /** 每 20 tick：主人已经离线满 60 秒的霜风狼，从世界收走（血记进账本，重进按血量重建） */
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
                if (!(e instanceof FrostwolfEntity wolf) || !wolf.isTame() || wolf.getOwnerUUID() == null) {
                    continue;
                }
                if (server.getPlayerList().getPlayer(wolf.getOwnerUUID()) != null) {
                    continue;
                }
                long[] rec = data.get(wolf.getOwnerUUID());
                if (rec == null || now - rec[0] < OFFLINE_WAIT_MS) {
                    continue;
                }
                data.put(wolf.getOwnerUUID(), rec[0], wolf.getHealth());
                wolf.setTarget(null);
                wolf.discard();
                com.mojang.logging.LogUtils.getLogger().info(
                        "[停放] 主人离线 {} 秒，霜风狼 {} 移出世界（血 {}）",
                        (now - rec[0]) / 1000L, wolf.getUUID(), (int) wolf.getHealth());
            }
        }
    }

    private static Data data(MinecraftServer server) {
        if (server == null) {
            return null;
        }
        return server.overworld().getDataStorage().computeIfAbsent(Data::load, Data::new, DATA_NAME);
    }

    /** 世界级账本：[下线时间戳, 收走时的血量] —— 玩家离线时写不进他的 NBT */
    public static class Data extends SavedData {

        private final Map<UUID, long[]> entries = new HashMap<>();

        public static Data load(CompoundTag tag) {
            Data data = new Data();
            ListTag list = tag.getList("players", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag one = list.getCompound(i);
                try {
                    data.entries.put(UUID.fromString(one.getString("id")),
                            new long[]{one.getLong("at"), (long) one.getFloat("hp")});
                } catch (IllegalArgumentException ignored) {
                }
            }
            return data;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            ListTag list = new ListTag();
            for (Map.Entry<UUID, long[]> e : entries.entrySet()) {
                CompoundTag one = new CompoundTag();
                one.putString("id", e.getKey().toString());
                one.putLong("at", e.getValue()[0]);
                one.putFloat("hp", (float) e.getValue()[1]);
                list.add(one);
            }
            tag.put("players", list);
            return tag;
        }

        public long[] get(UUID id) {
            return entries.get(id);
        }

        public void put(UUID id, long at, float hp) {
            entries.put(id, new long[]{at, (long) hp});
            setDirty();
        }

        public long[] remove(UUID id) {
            long[] old = entries.remove(id);
            if (old != null) {
                setDirty();
            }
            return old;
        }

        public boolean isEmpty() {
            return entries.isEmpty();
        }
    }
}