package com.ziyete.jiuwei.worldgen;

import com.ziyete.jiuwei.command.JiuweiCommands;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.Parrot;
import net.minecraft.world.entity.monster.Monster;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * 辐射图里的乌鸦：某个地方死得多了、或者有人在那里倒下，就有一群乌鸦在<strong>那块地方</strong>盘旋。
 *
 * <p>0.5.20 起改成"围着死亡地点转"，不再跟着玩家跑：地狱一样的战场上尸横遍野，
 * 鸟该在尸体上面盘，而不是追着活人飞。
 *
 * <p>累计按 24 格一格分区：同一格 60 秒内死够 {@link #KILLS_TO_CALL} 只怪 → 在这一格盘旋；
 * 玩家在哪倒下 → 立刻在他倒下的位置盘旋。盘旋不用 AI：每 2 tick 按圆周重摆一次位置，
 * 半径 6~11 格、离地 6~12 格，转 20~30 秒自己散。
 *
 * <p>实体直接借整合包里现成的乌鸦：优先墓园的 corvid / crow，其次暮色森林的 raven，
 * 都取不到就退回原版灰鹦鹉（至少有只鸟在飞）。运行时按注册名找，不硬依赖那些模组。
 */
public final class RadCrow {

    /** 60 秒内同一片区域死到这个数就召唤 */
    public static final int KILLS_TO_CALL = 6;
    /** 击杀窗口（tick） */
    public static final long KILL_WINDOW = 1200L;
    /** 盘旋时长（tick） */
    public static final long CIRCLE_TICKS = 480L;
    /** 死亡计数分区边长（格） */
    private static final int CELL = 24;

    /** 正在盘旋的乌鸦 */
    private static final List<Flight> FLIGHTS = new ArrayList<>();
    /** 分区 → 最近一次死亡窗口 */
    private static final Map<Long, Spot> SPOTS = new HashMap<>();

    private static EntityType<?> crowType;

    private RadCrow() {}

    private static final class Flight {
        Entity entity;
        double centerX;
        double centerY;
        double centerZ;
        double angle;
        double radius;
        double dir;
        long end;
    }

    private static final class Spot {
        long windowStart;
        int count;
        double x;
        double y;
        double z;
    }

    /** 有人死了：玩家倒下就在他倒下的地方招呼一群，怪物死得多的地方也会聚一群 */
    public static void noteKill(ServerLevel level, LivingEntity dead) {
        if (!level.dimension().equals(JiuweiCommands.RAD_DIM)) {
            return;
        }
        if (dead instanceof ServerPlayer) {
            callAt(level, dead.getX(), dead.getY(), dead.getZ(), 6, CIRCLE_TICKS);
            notifyNear(level, dead.getX(), dead.getZ(), "§8鸦群聚了过来");
            return;
        }
        if (!(dead instanceof Monster)) {
            return;
        }
        long now = level.getGameTime();
        long key = cellKey(dead.getX(), dead.getZ());
        Spot spot = SPOTS.computeIfAbsent(key, k -> new Spot());
        if (now - spot.windowStart > KILL_WINDOW) {
            spot.windowStart = now;
            spot.count = 0;
        }
        spot.count++;
        // 记录最近一具尸体的位置，鸦群绕它转
        spot.x = dead.getX();
        spot.y = dead.getY();
        spot.z = dead.getZ();
        if (spot.count >= KILLS_TO_CALL) {
            spot.count = 0;
            spot.windowStart = now;
            callAt(level, spot.x, spot.y, spot.z, 4, CIRCLE_TICKS);
            notifyNear(level, spot.x, spot.z, "§8这地方死得太多了，鸦群开始在尸体上方打转");
        }
    }

    /** 在指定坐标上方召唤一群乌鸦（不跟人走） */
    public static void callAt(ServerLevel level, double x, double y, double z, int count, long ticks) {
        EntityType<?> type = crowType(level);
        for (int i = 0; i < count; i++) {
            Entity crow = type.create(level);
            if (crow == null) {
                continue;
            }
            Flight f = new Flight();
            f.entity = crow;
            f.centerX = x;
            f.centerY = y;
            f.centerZ = z;
            f.angle = level.random.nextDouble() * Math.PI * 2.0D;
            f.radius = 6.0D + level.random.nextDouble() * 5.0D;
            f.dir = level.random.nextBoolean() ? 1.0D : -1.0D;
            f.end = level.getGameTime() + ticks;
            if (crow instanceof Parrot parrot) {
                parrot.setVariant(Parrot.Variant.GRAY);
            }
            if (crow instanceof Mob mob) {
                mob.setNoAi(true);
                mob.setPersistenceRequired();
                mob.setInvulnerable(true);
                mob.setCustomName(Component.literal(" "));
                mob.setCustomNameVisible(false);
            }
            crow.setNoGravity(true);
            crow.moveTo(x + Math.cos(f.angle) * f.radius,
                    y + 9.0D,
                    z + Math.sin(f.angle) * f.radius,
                    0.0F, 0.0F);
            level.addFreshEntity(crow);
            FLIGHTS.add(f);
        }
    }

    /** 每 tick 调：乌鸦绕死亡地点转，到时间自己消失 */
    public static void tick(ServerLevel level) {
        if (!level.dimension().equals(JiuweiCommands.RAD_DIM)) {
            return;
        }
        long now = level.getGameTime();
        if (now % 20L == 0L) {
            // 过期分区顺手清掉，别让表一直长
            SPOTS.entrySet().removeIf(e -> now - e.getValue().windowStart > KILL_WINDOW * 2L);
        }
        Iterator<Flight> it = FLIGHTS.iterator();
        while (it.hasNext()) {
            Flight f = it.next();
            if (f.entity == null || !f.entity.isAlive()) {
                it.remove();
                continue;
            }
            if (now >= f.end) {
                f.entity.discard();
                it.remove();
                continue;
            }
            if (now % 2L != 0L) {
                continue;
            }
            f.angle += 0.11D * f.dir;
            double y = f.centerY + 9.0D + Math.sin(f.angle * 1.7D) * 2.2D
                    + Math.sin(f.angle * 0.9D) * 0.8D;
            f.entity.setPos(f.centerX + Math.cos(f.angle) * f.radius, y,
                    f.centerZ + Math.sin(f.angle) * f.radius);
            f.entity.setDeltaMovement(0.0D, 0.0D, 0.0D);
        }
    }

    /** 借用整合包里的乌鸦；没有就退化成原版灰鹦鹉 */
    private static EntityType<?> crowType(ServerLevel level) {
        if (crowType != null) {
            return crowType;
        }
        for (String id : new String[]{"graveyard:corvid", "graveyard:crow", "twilightforest:raven"}) {
            ResourceLocation rl = new ResourceLocation(id);
            if (BuiltInRegistries.ENTITY_TYPE.containsKey(rl)) {
                EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.get(rl);
                if (type != null && type.create(level) != null) {
                    crowType = type;
                    return type;
                }
            }
        }
        crowType = EntityType.PARROT;
        return crowType;
    }

    /** 地图重建 / 换轮时清掉所有乌鸦 */
    public static void clear(ServerLevel level) {
        for (Flight f : FLIGHTS) {
            if (f.entity != null && f.entity.isAlive()) {
                f.entity.discard();
            }
        }
        FLIGHTS.clear();
        SPOTS.clear();
    }

    private static long cellKey(double x, double z) {
        int cx = (int) Math.floor(x / CELL);
        int cz = (int) Math.floor(z / CELL);
        return ((long) cx << 32) | (cz & 0xFFFFFFFFL);
    }

    /** 只通知事发地点附近 64 格内的人，别让全图都收到 */
    private static void notifyNear(ServerLevel level, double x, double z, String text) {
        for (ServerPlayer player : level.players()) {
            double dx = player.getX() - x;
            double dz = player.getZ() - z;
            if (dx * dx + dz * dz <= 64.0D * 64.0D) {
                player.displayClientMessage(Component.literal(text), true);
            }
        }
    }
}
