package com.ziyete.jiuwei.dialogue;

import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;

/**
 * 任务点光柱：不放信标、不放铁块，只放一个"隐形标记方块"（QuestBeamBlock），
 * 由客户端方块实体渲染器画一根绿色光柱（原版 beaconBeam 那套渲染）。
 *
 * 所以玩家看到的是光，不是方块：挖不到材料、也炸不掉；任务结束把这一格还原。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID)
public final class QuestBeacon {

    private static final Map<BlockPos, BlockState> SAVED = new HashMap<>();
    private static ServerLevel savedLevel;
    private static BlockPos beamPos;

    private QuestBeacon() {}

    /** 只立一根（其余旧的全部撤掉），据点 / 运输 / 猎杀用 */
    public static void place(ServerLevel level, BlockPos center) {
        remove(level);
        add(level, center);
    }

    /** 再立一根，不动别的：破坏目标任务要用 A/B/C 三根 */
    public static void add(ServerLevel level, BlockPos center) {
        savedLevel = level;
        if (!SAVED.containsKey(center)) {
            SAVED.put(center, level.getBlockState(center));
        }
        level.setBlockAndUpdate(center, JiuweiMod.QUEST_BEAM.get().defaultBlockState());
        beamPos = center;
    }

    /** 炸掉一个点就撤那一根，其余继续亮着 */
    public static void removeAt(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null) {
            return;
        }
        BlockState old = SAVED.remove(pos);
        if (old != null) {
            level.setBlockAndUpdate(pos, old);
        }
        if (beamPos != null && beamPos.equals(pos)) {
            beamPos = SAVED.isEmpty() ? null : beamPos;
        }
    }

    public static void move(ServerLevel level, BlockPos oldCenter, BlockPos newCenter) {
        remove(level);
        place(level, newCenter);
    }

    public static void remove(ServerLevel level) {
        for (Map.Entry<BlockPos, BlockState> entry : SAVED.entrySet()) {
            level.setBlockAndUpdate(entry.getKey(), entry.getValue());
        }
        SAVED.clear();
        beamPos = null;
    }

    /** 兜底：万一有别的模组绕过了硬度（比如某些破坏手段），这里再挡一次 */
    @SubscribeEvent
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (isQuestBlock(event.getLevel(), event.getPos())) {
            event.setCanceled(true);
            event.getPlayer().displayClientMessage(
                    Component.literal("这是任务光柱，拆不掉。"), true);
        }
    }

    @SubscribeEvent
    public static void onExplode(ExplosionEvent.Detonate event) {
        Level level = event.getLevel();
        event.getAffectedBlocks().removeIf(pos -> isQuestBlock(level, pos));
    }

    @SubscribeEvent
    public static void onRightClick(net.minecraftforge.event.entity.player.PlayerInteractEvent.RightClickBlock event) {
        if (isQuestBlock(event.getLevel(), event.getPos())) {
            event.setCanceled(true);
        }
    }

    private static boolean isQuestBlock(net.minecraft.world.level.LevelAccessor level, BlockPos pos) {
        return level != null && level == savedLevel && SAVED.containsKey(pos);
    }

    /** 退游戏时把标记方块还原，别在世界里留一格隐形块 */
    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        if (savedLevel != null && !SAVED.isEmpty()) {
            remove(savedLevel);
        }
        savedLevel = null;
        beamPos = null;
    }
}
