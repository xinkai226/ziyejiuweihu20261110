package com.ziyete.jiuwei.compat;

import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.server.ServerLifecycleHooks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 给 The God（modid {@code god}）的两个 1000 血 Boss 挂顶部 BOSS 血条。
 *
 * <p>为什么只给这两位：{@code fallen_god} 和 {@code seraphine} 是 1000 血的关卡级实体，
 * {@code follower} 只有 50 血、{@code watcher} 只有 10 血，都是杂兵，上条会糊屏。
 *
 * <p>做法：服务端每 5 tick 扫一遍所有玩家周围 64 格，命中就给该玩家开一条
 * {@link ServerBossEvent}（红色 · PROGRESS），名字里带实时数字 {@code 血量/上限}；
 * Boss 死掉、被抹除、或玩家走远，条自动撤掉。条只在服务端建，客户端原版就会渲染，
 * 不需要自己做 HUD 贴图。
 *
 * <p>和任务血条不冲突：原版会把多条 BossEvent 纵向堆起来。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class GodBossBar {

    private static final Logger LOG = LoggerFactory.getLogger("jiuwei-god");

    /** 发现范围：64 格，和九尾追踪距离同档 */
    private static final double RANGE = 64.0D;
    private static final int SCAN_INTERVAL = 5;

    /** 上条的两个 Boss（完整实体 ID） */
    private static final Set<String> BOSS_IDS = Set.of(
            "god:fallen_god",
            "god:seraphine");

    private static final Map<UUID, ServerBossEvent> BARS = new HashMap<>();
    private static final Set<UUID> ANNOUNCED = new HashSet<>();
    private static long lastScan = -1000L;

    private GodBossBar() {
    }

    /** 是不是需要上条的 Boss（活着、且 ID 命中） */
    public static boolean isBoss(LivingEntity entity) {
        if (entity == null || !entity.isAlive() || entity.isRemoved()) {
            return false;
        }
        try {
            String id = ForgeRegistries.ENTITY_TYPES.getKey(entity.getType()).toString();
            return BOSS_IDS.contains(id);
        } catch (Throwable ignored) {
            return false;
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }
        long now = server.getTickCount();
        if (now - lastScan < SCAN_INTERVAL) {
            return;
        }
        lastScan = now;

        Set<UUID> seen = new HashSet<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            java.util.List<LivingEntity> bosses = player.level().getEntitiesOfClass(LivingEntity.class,
                    player.getBoundingBox().inflate(RANGE), GodBossBar::isBoss);
            for (LivingEntity boss : bosses) {
                UUID id = boss.getUUID();
                seen.add(id);
                ServerBossEvent bar = BARS.computeIfAbsent(id, ignored -> {
                    ServerBossEvent created = new ServerBossEvent(boss.getName(),
                            BossEvent.BossBarColor.RED, BossEvent.BossBarOverlay.PROGRESS);
                    created.setVisible(true);
                    return created;
                });
                int hp = (int) Math.ceil(boss.getHealth());
                int max = (int) Math.ceil(boss.getMaxHealth());
                bar.setName(Component.literal(boss.getName().getString() + " · BOSS  " + hp + "/" + max));
                bar.setProgress(max <= 0 ? 0.0F
                        : Math.min(1.0F, Math.max(0.0F, boss.getHealth() / boss.getMaxHealth())));
                if (!bar.getPlayers().contains(player)) {
                    bar.addPlayer(player);
                }
                if (ANNOUNCED.add(id)) {
                    LOG.info("[九尾] God BOSS 血条接管：{}（{}）· {} 格",
                            boss.getName().getString(),
                            ForgeRegistries.ENTITY_TYPES.getKey(boss.getType()),
                            (int) player.distanceTo(boss));
                }
            }
        }

        // Boss 死 / 被抹除 / 玩家走远：撤条
        Iterator<Map.Entry<UUID, ServerBossEvent>> it = BARS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, ServerBossEvent> entry = it.next();
            if (seen.contains(entry.getKey())) {
                continue;
            }
            entry.getValue().removeAllPlayers();
            entry.getValue().setVisible(false);
            ANNOUNCED.remove(entry.getKey());
            it.remove();
        }
    }
}
