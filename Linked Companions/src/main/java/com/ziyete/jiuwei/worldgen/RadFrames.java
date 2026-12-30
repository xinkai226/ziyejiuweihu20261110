package com.ziyete.jiuwei.worldgen;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * 室内的<b>武器展示框</b>（0.6.10）。
 *
 * <p>为什么不能直接在地形生成里摆：Minecraft 的展示框是<b>实体</b>不是方块，
 * 放进 ChunkAccess 里没法创建。所以改成"区块加载后延迟补挂"：
 * <ol>
 *   <li>区块加载（{@code ChunkEvent.Load} / Fabric {@code CHUNK_LOAD}）时，只把这个区块里
 *       该挂框的位置算出来（跟楼体一样是坐标哈希，纯函数），丢进队列；</li>
 *   <li>下一个服务端 tick 再真正 spawn —— 绝不在"区块正在加载"的回调里碰 level
 *       （那一套在 0.6.9 已经吃过自锁的亏）；</li>
 *   <li>同一个位置已经有框就跳过，重复加载不会越挂越多。</li>
 * </ol>
 *
 * <p>框里挂什么：55% 抽 TACZ 的枪（运行期遍历注册表里 tacz 命名空间的物品，
 * 不写死 ID，装没装这个模组都不会出错），否则抽原版近战/远程武器。
 */
public final class RadFrames {

    /** 待挂位置：{x, y, z, facingOrdinal} */
    private static final ConcurrentLinkedQueue<int[]> PENDING = new ConcurrentLinkedQueue<>();
    private static final ArrayDeque<Long> SEEN = new ArrayDeque<>();
    private static volatile List<Item> taczItems;

    private RadFrames() {}

    /** 区块加载时调用：只入队，不动世界 */
    public static void onChunkLoad(ServerLevel level, int chunkX, int chunkZ) {
        if (level.dimension() != com.ziyete.jiuwei.command.JiuweiCommands.RAD_DIM) {
            return;
        }
        int ox = RadiationChunkGenerator.originX();
        int oz = RadiationChunkGenerator.originZ();
        int cell = 32;
        int minX = chunkX * 16 - ox;
        int minZ = chunkZ * 16 - oz;
        int c0x = Math.floorDiv(minX, cell);
        int c0z = Math.floorDiv(minZ, cell);
        int c1x = Math.floorDiv(minX + 15, cell);
        int c1z = Math.floorDiv(minZ + 15, cell);
        for (int cx = c0x; cx <= c1x; cx++) {
            for (int cz = c0z; cz <= c1z; cz++) {
                int lot = RadiationChunkGenerator.lotType(cx, cz);
                if (lot == RadiationChunkGenerator.LOT_TOWER) {
                    towerFrames(ox, oz, cell, cx, cz);
                } else if (lot == RadiationChunkGenerator.LOT_VILLAGE) {
                    villageFrame(ox, oz, cell, cx, cz);
                }
            }
        }
    }

    /** 高楼：2~3 个框，挂在东墙内侧（墙在 lx2=28，框在 27，朝西） */
    private static void towerFrames(int ox, int oz, int cell, int cx, int cz) {
        long h = RadiationChunkGenerator.towerHash(cx, cz);
        int floors = RadiationChunkGenerator.towerFloors(cx, cz);
        int count = 2 + (int) Math.floorMod(h >>> 11, 2);
        for (int i = 0; i < count; i++) {
            long fh = RadiationChunkGenerator.stableHash(cx * 29 + i, cz * 37 - i, 0xF00D5EEDL);
            int floor = (int) Math.floorMod(fh >>> 7, floors);
            int lz2 = 13 + (int) Math.floorMod(fh >>> 17, 13);
            int x = ox + cx * cell + 27;
            int z = oz + cz * cell + lz2;
            int y = RadiationChunkGenerator.GROUND_Y + floor * 4 + 2;
            enqueue(x, y, z, Direction.WEST);
        }
    }

    /** 村舍：屋里东墙挂一个框 */
    private static void villageFrame(int ox, int oz, int cell, int cx, int cz) {
        int x = ox + cx * cell + 23;
        int z = oz + cz * cell + 20;
        int y = RadiationChunkGenerator.GROUND_Y + 2;
        enqueue(x, y, z, Direction.WEST);
    }

    private static void enqueue(int x, int y, int z, Direction facing) {
        long key = ((long) x & 0x3FFFFFFL) << 38 | ((long) z & 0x3FFFFFFL) << 12 | (y & 0xFFFL);
        if (SEEN.contains(key)) {
            return;
        }
        SEEN.addLast(key);
        while (SEEN.size() > 20000) {
            SEEN.pollFirst();
        }
        PENDING.add(new int[]{x, y, z, facing.get3DDataValue()});
    }

    /** 每 10 tick 消化 12 个，避免一次性 spawn 一堆实体把线程带顿 */
    public static void tick(MinecraftServer server) {
        if (PENDING.isEmpty()) {
            return;
        }
        if (server.getTickCount() % 10 != 0) {
            return;
        }
        ServerLevel level = server.getLevel(com.ziyete.jiuwei.command.JiuweiCommands.RAD_DIM);
        if (level == null) {
            PENDING.clear();
            return;
        }
        int budget = 12;
        while (budget-- > 0 && !PENDING.isEmpty()) {
            int[] f = PENDING.poll();
            if (f == null) {
                break;
            }
            try {
                spawn(level, f);
            } catch (Throwable t) {
                log("挂展示框失败 ({},{},{}): {}", f[0], f[1], f[2], t.toString());
            }
        }
    }

    private static void spawn(ServerLevel level, int[] f) {
        BlockPos pos = new BlockPos(f[0], f[1], f[2]);
        BlockState here = level.getBlockState(pos);
        if (!here.isAir()) {
            return; // 这一格被家具/箱子占了就不挂
        }
        Direction facing = Direction.from3DDataValue(f[3]);
        // 背后必须有实心墙，否则框会掉
        BlockPos behind = pos.relative(facing.getOpposite());
        if (!level.getBlockState(behind).isFaceSturdy(level, behind, facing)) {
            return;
        }
        // 已经有框（重复加载区块）就别再挂
        if (!level.getEntitiesOfClass(ItemFrame.class,
                new net.minecraft.world.phys.AABB(pos).inflate(0.6D)).isEmpty()) {
            return;
        }
        ItemFrame frame = new ItemFrame(level, pos, facing);
        frame.setItem(pickWeapon(level.getRandom()), false);
        level.addFreshEntity(frame);
    }

    /** 抽一件武器：过半概率是 TACZ 的枪，其余原版 */
    public static ItemStack pickWeapon(RandomSource random) {
        List<Item> guns = guns();
        if (!guns.isEmpty() && random.nextInt(100) < 55) {
            Item gun = guns.get(random.nextInt(guns.size()));
            ItemStack stack = new ItemStack(gun);
            if (stack.isDamageableItem()) {
                stack.setDamageValue(random.nextInt(Math.max(1, stack.getMaxDamage() / 3)));
            }
            return stack;
        }
        return new ItemStack(switch (random.nextInt(9)) {
            case 0 -> Items.IRON_SWORD;
            case 1 -> Items.IRON_AXE;
            case 2 -> Items.BOW;
            case 3 -> Items.CROSSBOW;
            case 4 -> Items.TRIDENT;
            case 5 -> Items.SHIELD;
            case 6 -> Items.STONE_SWORD;
            case 7 -> Items.ARROW;
            default -> Items.DIAMOND_SWORD;
        });
    }

    /** 运行期扫一遍注册表里 tacz 命名空间的物品（没装 TACZ 就是空表） */
    private static List<Item> guns() {
        List<Item> cached = taczItems;
        if (cached != null) {
            return cached;
        }
        List<Item> found = new ArrayList<>();
        for (ResourceLocation id : BuiltInRegistries.ITEM.keySet()) {
            if (id.getNamespace().equals("tacz")) {
                Item item = BuiltInRegistries.ITEM.get(id);
                if (item != null && item != Items.AIR) {
                    found.add(item);
                }
            }
        }
        taczItems = found;
        if (!found.isEmpty()) {
            log("检测到 {} 件 TACZ 枪械，会挂进展示框", found.size());
        }
        return found;
    }

    private static void log(String fmt, Object... args) {
        com.mojang.logging.LogUtils.getLogger().info("[展示框] " + fmt, args);
    }
}
