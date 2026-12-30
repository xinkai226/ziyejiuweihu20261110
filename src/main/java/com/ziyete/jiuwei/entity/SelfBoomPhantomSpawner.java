package com.ziyete.jiuwei.entity;

import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Phantom;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 自爆幻翼的刷新规则：
 * - 原版幻翼自然刷出来时，每只按 30% 概率换成自爆幻翼（等价于"10 只普通幻翼里有 3 只是自爆的"）
 * - 保底：同一批（6 秒窗口内）已经有 3 只普通幻翼却一只自爆的都没有，就额外补 1~2 只自爆的
 * 刷怪蛋 / 命令生成的普通幻翼也会走这里，效果一样能用。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class SelfBoomPhantomSpawner {

    /** 每只普通幻翼换成自爆幻翼的概率 */
    private static final double BOOM_CHANCE = 0.30D;
    /** 多久没新幻翼算换批：6 秒 */
    private static final long BATCH_WINDOW = 120L;
    /** 一批里普通幻翼到这个数还没自爆的，就补保底 */
    private static final int GUARANTEE_AFTER = 3;

    private static final Map<UUID, Batch> BATCHES = new ConcurrentHashMap<>();

    private SelfBoomPhantomSpawner() {}

    @SubscribeEvent
    public static void onPhantomJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) {
            return;
        }
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        if (!(event.getEntity() instanceof Phantom phantom) || phantom instanceof SelfBoomPhantom) {
            return;
        }
        // 报错堆里的幻翼可能还没定位，用最近玩家做批次归属
        Player owner = level.getNearestPlayer(phantom, 96.0D);
        if (owner == null) {
            return;
        }

        Batch batch = BATCHES.computeIfAbsent(owner.getUUID(), k -> new Batch());
        long now = level.getGameTime();
        if (now - batch.lastTick > BATCH_WINDOW) {
            batch.normal = 0;
            batch.boom = 0;
        }
        batch.lastTick = now;
        batch.normal++;

        if (level.random.nextDouble() < BOOM_CHANCE) {
            // 一对一换：这只普通幻翼取消，原地换一只自爆的
            event.setCanceled(true);
            batch.boom++;
            spawnBoom(level, phantom, 1);
            return;
        }
        if (batch.normal >= GUARANTEE_AFTER && batch.boom == 0) {
            int count = 1 + level.random.nextInt(2); // 1~2 只
            batch.boom += count;
            spawnBoom(level, phantom, count);
        }
    }

    private static void spawnBoom(ServerLevel level, Phantom origin, int count) {
        for (int i = 0; i < count; i++) {
            SelfBoomPhantom boom = JiuweiMod.SELF_BOOM_PHANTOM.get().create(level);
            if (boom == null) {
                continue;
            }
            double dx = (level.random.nextDouble() - 0.5D) * 3.0D;
            double dz = (level.random.nextDouble() - 0.5D) * 3.0D;
            double dy = (level.random.nextDouble() - 0.5D) * 2.0D;
            boom.moveTo(origin.getX() + dx, origin.getY() + dy, origin.getZ() + dz,
                    level.random.nextFloat() * 360.0F, 0.0F);
            if (origin.getTarget() != null) {
                boom.setTarget(origin.getTarget());
            }
            level.addFreshEntity(boom);
        }
    }

    private static final class Batch {
        private int normal;
        private int boom;
        private long lastTick;
    }
}
