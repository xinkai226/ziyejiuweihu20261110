package com.ziyete.jiuwei.world;

import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashSet;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * 红色破损衣服的"自然生成"。
 *
 * 规则：除了村庄（village*）之外，所有带结构的地方（遗迹、地牢、要塞、神殿、试炼塔、mod 加的结构……）
 * 都会在结构里随机摊一件这件衣服。每个结构只放一次，位置由"世界种子 ^ 结构所在区块"决定，
 * 同一个存档里永远是同一处，不会因为区块来回加载而越刷越多。
 *
 * 重要：区块加载是后台线程在跑的，绝对不能在那里改方块或碰存档数据，否则创建世界时
 * 会卡在"准备生成区域"（上一个版本就是这么卡死的）。所以这里拆成两步：
 * 加载时只登记排队，动方块全部交给服务器主线程每 tick 处理几件。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class RedClothesWorldGen {

    /** 每个结构最多放几件 */
    private static final int PER_STRUCTURE = 2;
    /** 每个结构最多向下找多少格地面，防止在要塞/古城那种大盒子里空转 */
    private static final int SCAN_DEPTH = 24;
    /** 每 tick 处理几件，积压时慢慢消化，不占用加载时间 */
    private static final int PER_TICK = 3;

    private static final Queue<Pending> QUEUE = new ConcurrentLinkedQueue<>();

    private RedClothesWorldGen() {}

    @SubscribeEvent
    public static void onChunkLoad(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        if (!(event.getChunk() instanceof LevelChunk chunk)) {
            return;
        }
        // 只读结构表、只登记，不读方块也不写方块
        Map<Structure, StructureStart> starts = chunk.getAllStarts();
        if (starts.isEmpty()) {
            return;
        }
        for (StructureStart start : starts.values()) {
            if (start.isValid()) {
                QUEUE.add(new Pending(level, start));
            }
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        for (int i = 0; i < PER_TICK; i++) {
            Pending pending = QUEUE.poll();
            if (pending == null) {
                return;
            }
            try {
                pending.run();
            } catch (Throwable ignored) {
                // 单个结构失败就跳过，别把服务器拖下水
            }
        }
    }

    private static final class Pending {
        private final ServerLevel level;
        private final StructureStart start;

        private Pending(ServerLevel level, StructureStart start) {
            this.level = level;
            this.start = start;
        }

        private void run() {
            ResourceLocation id = level.registryAccess()
                    .registryOrThrow(net.minecraft.core.registries.Registries.STRUCTURE)
                    .getKey(start.getStructure());
            if (id == null) {
                return;
            }
            // 正常村不刷
            if (id.getPath().toLowerCase().contains("village")) {
                return;
            }
            long key = new ChunkPos(start.getChunkPos().x, start.getChunkPos().z).toLong();
            Data data = Data.get(level);
            if (!data.mark(key)) {
                return;
            }
            data.setDirty();
            placeIn(level, start, key);
        }
    }

    private static void placeIn(ServerLevel level, StructureStart start, long key) {
        BoundingBox box = start.getBoundingBox();
        int width = Math.max(1, box.maxX() - box.minX() + 1);
        int depth = Math.max(1, box.maxZ() - box.minZ() + 1);
        RandomSource rand = RandomSource.create(level.getSeed() ^ key);

        int placed = 0;
        for (int attempt = 0; attempt < 6 && placed < PER_STRUCTURE; attempt++) {
            int x = box.minX() + rand.nextInt(width);
            int z = box.minZ() + rand.nextInt(depth);
            // 只往已经加载的区块里放，绝不为了一件装饰去触发新区块加载
            if (!level.hasChunkAt(new BlockPos(x, box.minY(), z))) {
                continue;
            }
            for (int y = box.maxY(); y >= Math.max(box.minY(), box.maxY() - SCAN_DEPTH); y--) {
                BlockPos pos = new BlockPos(x, y, z);
                if (!level.hasChunkAt(pos)) {
                    break;
                }
                if (!level.isEmptyBlock(pos)) {
                    continue;
                }
                BlockPos below = pos.below();
                if (!level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) {
                    continue;
                }
                // flag 2：只同步客户端，不做邻居更新，轻量
                if (level.setBlock(pos, JiuweiMod.RED_TORN_CLOTHES.get().defaultBlockState(), 2)) {
                    placed++;
                }
                break;
            }
        }
    }

    /** 记下哪些结构已经处理过，避免区块反复加载时重复铺 */
    private static final class Data extends SavedData {
        private static final String NAME = "jiuwei_red_clothes";
        private final Set<Long> seen = new HashSet<>();

        private Data() {}

        private Data(CompoundTag tag) {
            for (long l : tag.getLongArray("seen")) {
                seen.add(l);
            }
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            tag.putLongArray("seen", seen.stream().mapToLong(Long::longValue).toArray());
            return tag;
        }

        private boolean mark(long key) {
            return seen.add(key);
        }

        private static Data get(ServerLevel level) {
            return level.getDataStorage().computeIfAbsent(tag -> new Data(tag), Data::new, NAME);
        }
    }
}
