package com.ziyete.jiuwei.worldgen;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * 辐射区维度（jiuwei:radiation_zone）的地形生成器。
 *
 * <p>结构：
 * <ul>
 *   <li>768×768 平铺平台（Y=64 为地面），界外是虚空断崖；</li>
 *   <li>平台最外一格 Y64~127 铺隐形屏障，掉下去由 Safeguard 兜底；</li>
 *   <li>32 格街区网格：8 格街道带 + 24 格建筑地块（内缩 2 格 → 20×20 楼体）；</li>
 *   <li>楼体是空心盒子：外墙 + 每层楼板 + 少量窗 + 一扇门 + 内部爬梯；</li>
 *   <li>物资箱（军绿 / 金色）街道路面上稀疏刷，楼里每栋必有一个；</li>
 *   <li>地下：矿脉 + 洞穴 + 可从地面走下去的竖井（见 {@link RadUnderground}）。</li>
 * </ul>
 *
 * <p><b>每轮换地盘</b>：第 round 轮的地图整体平移 {@code round * ROUND_SPACING} 格。
 * 这样"作废一张图"不用删文件、也不用卸载区块 —— 新一轮落在从未生成过的坐标上，
 * 玩家进去看到的必然是全新地形（同一台服务器、不重启也成立）。
 * 旧区域留在磁盘，由 {@link RadMapReset} 在服务器启动时清掉。
 */
public class RadiationChunkGenerator extends ChunkGenerator {

    /** 地面平台的高度（也是玩家落点高度） */
    public static final int GROUND_Y = 64;
    /** 屏障高度上限：Y64 到 Y127 全是 barrier */
    public static final int BARRIER_TOP = 127;

    /** 每轮地图之间的间距（平台 768 宽，留 256 的空档） */
    public static final int ROUND_SPACING = 1024;

    /**
     * 第 0 轮的地盘起点。<b>故意不放在原点</b>：
     * 0.5.x 的老存档里辐射图就在原点附近，起点挪到 X=4096 以后，
     * 玩家升级进图必然是"从没生成过"的地形 —— 不用要求用户重开存档，也不会再看到上一版的旧城市。
     */
    public static final int BASE_X = 4096;

    /** 第几轮。混进坐标哈希里，重建一次就换一套街区布局（楼高/材质/门向/箱位/内饰全换） */
    private static volatile int round;

    /** 由 RadMapReset / RadiationZone 在进场时写入 */
    public static void setRound(int value) {
        round = value;
    }

    // ---------------- 地块类型（0.6.10：不再整张图都只有高楼） -------------

    /** 高楼地块 */
    public static final int LOT_TOWER = 0;
    /** 村舍地块：一间小屋 + 田 + 干草垛 */
    public static final int LOT_VILLAGE = 1;
    /** 野地地块：草地 + 树 + 杂物 */
    public static final int LOT_EMPTY = 2;

    /**
     * 一个街区（32 格）是高楼、村舍还是野地。
     *
     * <p>分布：52% 高楼 / 20% 村舍 / 28% 野地 —— 街区之间成片交织，
     * 进去看到的是「城市边上连着村子、空地长树」，而不是一整片一模一样的水泥楼。
     */
    public static int lotType(int cellX, int cellZ) {
        long h = hash(cellX, cellZ, 0x9E3779B97F4A7C15L);
        int p = (int) Math.floorMod(h, 100);
        if (p < 52) {
            return LOT_TOWER;
        }
        if (p < 72) {
            return LOT_VILLAGE;
        }
        return LOT_EMPTY;
    }

    public static int currentRound() {
        return round;
    }

    /** 这一轮地图的原点（局部坐标 0,0 对应的世界坐标） */
    public static int originX() {
        return BASE_X + round * ROUND_SPACING;
    }

    public static int originZ() {
        return 0;
    }

    public static final Codec<RadiationChunkGenerator> CODEC = RecordCodecBuilder.create(inst -> inst.group(
            BiomeSource.CODEC.fieldOf("biome_source").forGetter(g -> g.biomeSource),
            Codec.INT.optionalFieldOf("size", 768).forGetter(g -> g.size),
            Codec.INT.optionalFieldOf("cell", 32).forGetter(g -> g.cell)
    ).apply(inst, RadiationChunkGenerator::new));

    private final int size;
    private final int cell;

    public RadiationChunkGenerator(BiomeSource biomeSource, int size, int cell) {
        super(biomeSource);
        this.size = size;
        this.cell = cell;
    }

    public int size() {
        return size;
    }

    public int cell() {
        return cell;
    }

    @Override
    protected Codec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    @Override
    public CompletableFuture<ChunkAccess> fillFromNoise(Executor executor, Blender blender,
                                                        RandomState randomState,
                                                        StructureManager structureManager,
                                                        ChunkAccess chunk) {
        int baseX = chunk.getPos().getMinBlockX();
        int baseZ = chunk.getPos().getMinBlockZ();
        int minY = chunk.getMinBuildHeight();
        int half = size / 2;
        int ox = originX();
        int oz = originZ();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int x = baseX + dx;
                int z = baseZ + dz;
                int lx = x - ox;
                int lz = z - oz;
                if (!insidePlatform(lx, lz)) {
                    fillOuterWall(chunk, x, z, lx, lz, half, pos);
                    continue;
                }
                fillColumn(chunk, x, z, lx, lz, half, minY, pos);
            }
        }
        return CompletableFuture.completedFuture(chunk);
    }

    private boolean insidePlatform(int lx, int lz) {
        int half = size / 2;
        return lx >= -half && lx < half && lz >= -half && lz < half;
    }

    /** 边界屏障外紧贴的两圈装饰围墙：屏障后面是石砖墙，不再是直通虚空的断崖 */
    private void fillOuterWall(ChunkAccess chunk, int x, int z, int lx, int lz,
                               int half, BlockPos.MutableBlockPos pos) {
        int ox = Math.max(0, Math.max(-half - lx, lx - (half - 1)));
        int oz = Math.max(0, Math.max(-half - lz, lz - (half - 1)));
        int ring = Math.max(ox, oz);
        if (ring < 1 || ring > 2) {
            return;
        }
        BlockState block = ring == 2
                ? Blocks.POLISHED_DEEPSLATE.defaultBlockState()
                : Blocks.STONE_BRICKS.defaultBlockState();
        int top = GROUND_Y + 10 + (int) Math.floorMod(hash(lx, lz, 0x51A3B7C9L) >>> 9, 5);
        for (int y = GROUND_Y - 2; y <= top; y++) {
            pos.set(x, y, z);
            chunk.setBlockState(pos, block, false);
        }
    }

    /** 一列：底下实心（含矿洞）、地面、屏障、以及可能的楼体 */
    private void fillColumn(ChunkAccess chunk, int x, int z, int lx, int lz,
                            int half, int minY, BlockPos.MutableBlockPos pos) {
        boolean onEdge = lx == -half || lx == half - 1 || lz == -half || lz == half - 1;
        int sinkKind = onEdge ? 0 : RadUnderground.columnKind(lx, lz, cell);
        int[] sinkCenter = onEdge ? null : RadUnderground.sinkCenter(lx, lz, cell);

        int lx2c = Math.floorMod(lx, cell);
        int lz2c = Math.floorMod(lz, cell);
        boolean streetCol = lx2c < 8 || lz2c < 8;
        int cellX = Math.floorDiv(lx, cell);
        int cellZ = Math.floorDiv(lz, cell);
        int lot = streetCol || onEdge ? -1 : lotType(cellX, cellZ);
        boolean green = lot == LOT_VILLAGE || lot == LOT_EMPTY;

        // 1. 实心基础：Y-64 ~ Y63（矿脉、洞穴、竖井都在这一层挖）
        for (int y = minY; y < GROUND_Y; y++) {
            pos.set(x, y, z);
            BlockState under = undergroundState(lx, y, lz, sinkKind, sinkCenter, onEdge);
            // 草地地块的地表下面铺一格土，别一挖就是石头
            if (green && y == GROUND_Y - 1 && sinkKind == 0
                    && under == Blocks.STONE.defaultBlockState()) {
                under = Blocks.DIRT.defaultBlockState();
            }
            chunk.setBlockState(pos, under, false);
        }

        // 2. 表面（Y64）：竖井口挖开；草地地块铺草；其余按街区材质铺
        pos.set(x, GROUND_Y, z);
        chunk.setBlockState(pos, sinkKind != 0
                ? Blocks.AIR.defaultBlockState()
                : (green ? Blocks.GRASS_BLOCK.defaultBlockState() : surfaceState(lx, lz, half)), false);

        // 3. 地面上一格
        pos.set(x, GROUND_Y + 1, z);
        chunk.setBlockState(pos, Blocks.AIR.defaultBlockState(), false);

        // 3.5 路灯：街道路面上每 16 格一根，四格铁栏杆柱 + 顶上海晶灯。
        // 以前整条街只有黑沥青，录像里看下去就是一片纯黑；加了灯柱夜里也有光点，街区才有街道的样子。
        int lx2l = Math.floorMod(lx, cell);
        int lz2l = Math.floorMod(lz, cell);
        boolean lampCol = sinkKind == 0 && ((lx2l == 3 && Math.floorMod(lz, 16) == 8)
                || (lz2l == 3 && Math.floorMod(lx, 16) == 8));
        if (lampCol) {
            for (int dy = 1; dy <= 4; dy++) {
                pos.set(x, GROUND_Y + dy, z);
                chunk.setBlockState(pos, (dy == 4 ? Blocks.SEA_LANTERN : Blocks.IRON_BARS)
                        .defaultBlockState(), false);
            }
            return;
        }

        // 4. 边界屏障（最外一圈，Y65~127）
        if (onEdge) {
            for (int y = GROUND_Y + 1; y <= BARRIER_TOP; y++) {
                pos.set(x, y, z);
                chunk.setBlockState(pos, Blocks.BARRIER.defaultBlockState(), false);
            }
            return;
        }

        // 5. 街道上的物资箱（竖井口不出箱，不然箱子吊在洞上）
        BlockState crate = sinkKind == 0 ? crateState(lx, lz) : null;
        if (crate != null) {
            BlockPos cratePos = new BlockPos(x, GROUND_Y + 1, z);
            pos.set(cratePos);
            chunk.setBlockState(pos, crate, false);
            chunk.setBlockEntity(new com.ziyete.jiuwei.block.SupplyCrateBlockEntity(cratePos, crate));
            return;
        }

        // 6. 地块内容：高楼 / 村舍 / 野地
        if (sinkKind != 0) {
            return; // 竖井口这一列下面就是洞，别在上面盖东西
        }
        if (lot == LOT_TOWER) {
            buildTower(chunk, x, z, lx, lz);
        } else if (lot == LOT_VILLAGE) {
            buildVillage(chunk, x, z, lx, lz, cellX, cellZ);
        } else if (lot == LOT_EMPTY) {
            buildWild(chunk, x, z, lx, lz, cellX, cellZ);
        }
    }

    /** 地下某一格该放什么：竖井/井底大厅/洞穴优先挖空，其次矿脉，最后是石头 */
    private BlockState undergroundState(int lx, int y, int lz, int sinkKind,
                                        int[] sinkCenter, boolean onEdge) {
        if (onEdge) {
            return y >= GROUND_Y - 3 ? Blocks.STONE.defaultBlockState()
                    : Blocks.DEEPSLATE.defaultBlockState();
        }
        BlockState sink = RadUnderground.sinkBlock(sinkKind, y);
        if (sink != null) {
            return sink;
        }
        if (sinkCenter != null && y >= RadUnderground.CAVE_LOW && y <= RadUnderground.LOBBY_TOP) {
            double dx = lx - (sinkCenter[0] + 0.5D);
            double dz = lz - (sinkCenter[1] + 0.5D);
            if (dx * dx + dz * dz <= 16.0D) {
                return Blocks.AIR.defaultBlockState();
            }
        }
        if (RadUnderground.caveAt(lx, y, lz)) {
            return Blocks.AIR.defaultBlockState();
        }
        BlockState ore = RadUnderground.oreAt(lx, y, lz);
        if (ore != null) {
            return ore;
        }
        return y >= GROUND_Y - 3 ? Blocks.STONE.defaultBlockState()
                : Blocks.DEEPSLATE.defaultBlockState();
    }

    /**
     * 物资箱的摆位。
     *
     * 只落在每个街区左上那 7×7 的街道路面上（lx / lz 2~6），既不压楼体也不碰边界；
     * 军绿箱按街区稀疏分布（0~2 个，约七成街区有），金箱全图只有 5 个上下。
     * 必须用坐标哈希，不能用 Random —— 同一区块重复生成要得到同一结果。
     */
    private BlockState crateState(int lx, int lz) {
        int lx2 = Math.floorMod(lx, cell);
        int lz2 = Math.floorMod(lz, cell);
        if (lx2 > 6 || lz2 > 6) {
            return null;
        }
        int cx = Math.floorDiv(lx, cell);
        int cz = Math.floorDiv(lz, cell);

        // 金箱：约 9/1000 的街区有一个 → 576 个街区里 5 个左右
        long gh = hash(cx, cz, 0x5DEECE66DL);
        if (Math.floorMod(gh, 1000) < 9) {
            int gx = 2 + (int) Math.floorMod(gh >>> 11, 4);
            int gz = 2 + (int) Math.floorMod(gh >>> 23, 4);
            if (lx2 == gx && lz2 == gz) {
                return com.ziyete.jiuwei.JiuweiMod.SUPPLY_CRATE_GOLD.get().defaultBlockState();
            }
        }

        // 军绿箱：25% 的街区 2 个、45% 的街区 1 个
        long h = hash(cx, cz, 0x27D4EB2FL);
        int pick = (int) Math.floorMod(h, 100);
        if (pick >= 70) {
            return null;
        }
        int ax = 2 + (int) Math.floorMod(h >>> 13, 4);
        int az = 2 + (int) Math.floorMod(h >>> 25, 4);
        if (lx2 == ax && lz2 == az) {
            return com.ziyete.jiuwei.JiuweiMod.SUPPLY_CRATE.get().defaultBlockState();
        }
        if (pick < 25) {
            int bx = 3 + (int) Math.floorMod(h >>> 37, 3);
            int bz = 3 + (int) Math.floorMod(h >>> 45, 3);
            if (lx2 == bx && lz2 == bz) {
                return com.ziyete.jiuwei.JiuweiMod.SUPPLY_CRATE.get().defaultBlockState();
            }
        }
        return null;
    }

    /** 地面材质：街道灰色路面 + 白色中线 + 深色路肩，外圈抛光安山岩，其余混凝土 */
    private BlockState surfaceState(int lx, int lz, int half) {
        int edge = half - 4;
        if (Math.abs(lx) >= edge || Math.abs(lz) >= edge) {
            return Blocks.POLISHED_ANDESITE.defaultBlockState();
        }
        if (isStreet(lx, lz)) {
            int lx2 = Math.floorMod(lx, cell);
            int lz2 = Math.floorMod(lz, cell);
            // 路肩：街道最外一圈深色，给路一个边界，避免整片糊成一块
            if (lx2 == 0 || lx2 == 7 || lz2 == 0 || lz2 == 7) {
                return Blocks.POLISHED_BLACKSTONE.defaultBlockState();
            }
            // 中线：纵向街 lx2==3、横向街 lz2==3 画白虚线（每 8 格断 2 格）
            if ((lx2 == 3 && Math.floorMod(lz, 8) < 6) || (lz2 == 3 && Math.floorMod(lx, 8) < 6)) {
                return Blocks.WHITE_CONCRETE.defaultBlockState();
            }
            return Blocks.GRAY_CONCRETE.defaultBlockState();
        }
        return Blocks.GRAY_CONCRETE.defaultBlockState();
    }

    private boolean isStreet(int lx, int lz) {
        int lx2 = Math.floorMod(lx, cell);
        int lz2 = Math.floorMod(lz, cell);
        return lx2 < 8 || lz2 < 8;
    }

    /**
     * 建筑地块内缩 2 格后的 20×20 楼体，空心盒子 + 每层楼板。
     *
     * <p>高度基准：Y64 是平台地面（第一层室内就直接站在上面），
     * 每 4 格一层、楼板占 1 格在 Y68 / Y72 / …，所以室内净高 3 格。
     * 门占 Y64（下半）+ Y65（上半），进门没有台阶。
     */
    private void buildTower(ChunkAccess chunk, int x, int z, int lx, int lz) {
        int lx2 = Math.floorMod(lx, cell);
        int lz2 = Math.floorMod(lz, cell);
        if (lx2 < 10 || lx2 > 29 || lz2 < 10 || lz2 > 29) {
            return; // 不在楼体占地内
        }

        int cellX = Math.floorDiv(lx, cell);
        int cellZ = Math.floorDiv(lz, cell);
        long h = hash(cellX, cellZ, 0x9E3779B97F4A7C15L);
        if (lotType(cellX, cellZ) != LOT_TOWER) {
            return;
        }

        int floors = 4 + (int) Math.floorMod(h >>> 7, 9); // 4~12 层
        int floorH = 4;
        int height = floors * floorH;
        BlockState wall = wallState(h);
        BlockState glass = Blocks.GLASS.defaultBlockState();
        BlockState ladder = Blocks.LADDER.defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST);

        boolean isShell = lx2 == 10 || lx2 == 29 || lz2 == 10 || lz2 == 29;

        // 门：某一面墙的正中开两格高。位置由 doorInfo 算（区块加载后的补门守卫用的是同一个方法，
        // 两边必须完全一致，否则守卫会把门补到别处）。
        int[] door = doorInfo(cellX, cellZ);
        boolean doorColumn = door != null && lx2 == door[0] && lz2 == door[1];
        Direction doorFacing = door == null ? Direction.NORTH : switch (door[2]) {
            case 0 -> Direction.NORTH;
            case 1 -> Direction.SOUTH;
            case 2 -> Direction.WEST;
            default -> Direction.EAST;
        };

        // 内部爬梯：贴西墙内侧，从地面一路通到顶（楼板那一格换成梯子，人就不会被楼板挡死）
        boolean isLadder = lx2 == 11 && lz2 == 13;

        // 室内物资箱：每栋楼必有一个，25% 的楼在另一层再放一个金箱
        long ch = hash(cellX, cellZ, 0x71C0DE11L);
        int crateLX = 13 + (int) Math.floorMod(ch >>> 7, 6);
        int crateLZ = 13 + (int) Math.floorMod(ch >>> 17, 6);
        int crateRel = (int) Math.floorMod(ch >>> 29, floors) * floorH + 1;
        boolean goldBonus = Math.floorMod(ch >>> 40, 100) < 25;
        int goldLX = 13 + (int) Math.floorMod(ch >>> 47, 6);
        int goldLZ = 13 + (int) Math.floorMod(ch >>> 53, 6);
        int goldRel = (int) Math.floorMod(ch >>> 59, floors) * floorH + 1;

        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int y = GROUND_Y; y <= GROUND_Y + height; y++) {
            int rel = y - GROUND_Y;
            if (rel == 0) {
                // 地面那一格：门列也保留平台表面（门架在地面之上），进门不用跨台阶
                continue;
            }
            p.set(x, y, z);
            {
                if (isLadder && rel < height) {
                    chunk.setBlockState(p, ladder, false);
                } else if (doorColumn && rel == 1) {
                    // 门的下半：架在 Y64 的地面上
                    chunk.setBlockState(p, Blocks.OAK_DOOR.defaultBlockState()
                            .setValue(BlockStateProperties.HORIZONTAL_FACING, doorFacing)
                            .setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER), false);
                } else if (doorColumn && rel == 2) {
                    // 门的上半
                    chunk.setBlockState(p, Blocks.OAK_DOOR.defaultBlockState()
                            .setValue(BlockStateProperties.HORIZONTAL_FACING, doorFacing)
                            .setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER), false);
                } else if (rel % floorH == 0) {
                    // 每层楼板（Y68 / Y72 / …）
                    chunk.setBlockState(p, wall, false);
                } else if (isShell) {
                    // 门洞上沿往上直接补墙，不留玻璃，免得门口看起来是破洞
                    if (!doorColumn && rel % floorH == 2 && isWindowSpot(lx2, lz2)) {
                        chunk.setBlockState(p, glass, false);
                    } else {
                        chunk.setBlockState(p, wall, false);
                    }
                } else if (rel == crateRel && lx2 == crateLX && lz2 == crateLZ) {
                    // 室内物资箱（每栋楼都有，方块实体一并建好，开箱才有东西）
                    BlockState crate = com.ziyete.jiuwei.JiuweiMod.SUPPLY_CRATE.get().defaultBlockState();
                    chunk.setBlockState(p, crate, false);
                    chunk.setBlockEntity(new com.ziyete.jiuwei.block.SupplyCrateBlockEntity(
                            new BlockPos(x, y, z), crate));
                } else if (goldBonus && rel == goldRel && lx2 == goldLX && lz2 == goldLZ
                        && !(goldLX == crateLX && goldLZ == crateLZ && goldRel == crateRel)) {
                    BlockState crate = com.ziyete.jiuwei.JiuweiMod.SUPPLY_CRATE_GOLD.get().defaultBlockState();
                    chunk.setBlockState(p, crate, false);
                    chunk.setBlockEntity(new com.ziyete.jiuwei.block.SupplyCrateBlockEntity(
                            new BlockPos(x, y, z), crate));
                } else {
                    // 室内陈设：桌椅、书架、地毯、吊灯，全部原版方块拼
                    BlockState deco = decoState(cellX, cellZ, floors, floorH, lx2, lz2, rel, h);
                    if (deco != null) {
                        chunk.setBlockState(p, deco, false);
                    }
                }
            }
        }

        // 楼顶天线：楼顶中心一格海晶灯 + 三格铁栏杆。夜里远看有灯点，
        // 整片楼顶不再是一模一样的灰方块（三栋里出两栋，避免太密）。
        if (Math.floorMod(h, 3) != 2 && lx2 == 19 && lz2 == 19) {
            int topY = GROUND_Y + height + 1;
            p.set(x, topY, z);
            chunk.setBlockState(p, Blocks.SEA_LANTERN.defaultBlockState(), false);
            for (int dy = 1; dy <= 3; dy++) {
                p.set(x, topY + dy, z);
                chunk.setBlockState(p, Blocks.IRON_BARS.defaultBlockState(), false);
            }
        }
    }

    /**
     * 楼内陈设（参考废墟城市那种"每层摆几件家具"的做法，但只用原版方块）。
     *
     * <p>规则全部是坐标哈希的纯函数：同一格永远同一个结果，区块重复生成不会打架；
     * 换轮次（round）整套家具的位置和种类也跟着换。
     * <p>局部高度：rel%4 == 1/2 是可站的两格，rel%4 == 3 是头顶那格（只挂吊灯）。
     */
    private static BlockState decoState(int cellX, int cellZ, int floors, int floorH,
                                        int lx, int lz, int rel, long towerHash) {
        int floor = rel / floorH;
        int local = rel % floorH;
        if (local < 1 || local > 3) {
            return null;
        }
        long fh = hash(cellX * 131 + floor, cellZ * 71, 0xDEC0A11EL + towerHash);

        // 每层的家具原点、颜色、杂项位置（全部落在 12..17 / 20..23，避开 11,13 的爬梯列）
        int dx = 12 + (int) Math.floorMod(fh >>> 3, 6);
        int dz = 12 + (int) Math.floorMod(fh >>> 11, 6);
        int sx = 12 + (int) Math.floorMod(fh >>> 19, 6);
        int sz = 20 + (int) Math.floorMod(fh >>> 27, 4);
        int colorPick = (int) Math.floorMod(fh >>> 35, 4);

        // 1) 书桌：桌腿 + 桌面
        if (lx == dx && lz == dz) {
            return local == 1 ? Blocks.OAK_FENCE.defaultBlockState() : Blocks.OAK_SLAB.defaultBlockState();
        }
        // 2) 椅子：紧挨书桌，朝桌子
        if (lx == dx && lz == dz + 1) {
            return local == 1 ? Blocks.OAK_STAIRS.defaultBlockState()
                    .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH) : null;
        }
        // 3) 地毯：桌面旁边铺 2×2
        if (local == 1 && lx >= dx + 1 && lx <= dx + 2 && lz >= dz && lz <= dz + 1) {
            return switch (colorPick) {
                case 0 -> Blocks.RED_CARPET.defaultBlockState();
                case 1 -> Blocks.BLUE_CARPET.defaultBlockState();
                case 2 -> Blocks.YELLOW_CARPET.defaultBlockState();
                default -> Blocks.WHITE_CARPET.defaultBlockState();
            };
        }
        // 4) 书架：贴东侧墙内一排两格
        if (lx == 28 && local == 1 && lz >= sx && lz <= sx + 1) {
            return Blocks.BOOKSHELF.defaultBlockState();
        }
        // 5) 杂项：工作台 / 铁砧 / 制图台 / 切石机 / 炼药锅 / 砂轮，每层随机一件
        //    （全部是不带方块实体的，生成阶段塞箱子/熔炉这类反而会留下没有 BE 的空壳）
        if (lx == sx && lz == sz && local == 1) {
            return switch ((int) Math.floorMod(fh >>> 41, 6)) {
                case 0 -> Blocks.CRAFTING_TABLE.defaultBlockState();
                case 1 -> Blocks.ANVIL.defaultBlockState();
                case 2 -> Blocks.CARTOGRAPHY_TABLE.defaultBlockState();
                case 3 -> Blocks.STONECUTTER.defaultBlockState();
                case 4 -> Blocks.CAULDRON.defaultBlockState();
                default -> Blocks.GRINDSTONE.defaultBlockState();
            };
        }
        // 6) 吊灯：挂在天花板下的那格。0.6.10 补光：除了书桌上方那组，再按 3×3 网格
        //    （14/19/24）铺一层，18×18 的楼层任意角落亮度都在 8 以上，夜里不会在楼内刷怪。
        if (local == 3 && (lx == 14 || lx == 19 || lx == 24)
                && (lz == 14 || lz == 19 || lz == 24)) {
            return Blocks.LANTERN.defaultBlockState().setValue(BlockStateProperties.HANGING, true);
        }
        if (local == 3 && lx >= dx && lx <= dx + 1 && lz >= dz && lz <= dz + 1) {
            return Blocks.LANTERN.defaultBlockState().setValue(BlockStateProperties.HANGING, true);
        }
        // 7) 再撒点碎石，免得楼层看起来太新
        if (local == 1 && Math.floorMod(fh >>> 47, 100) < 12
                && lx >= dx + 3 && lx <= dx + 5 && lz >= dz + 2 && lz <= dz + 4) {
            return switch ((int) Math.floorMod(fh >>> 51, 3)) {
                case 0 -> Blocks.COBWEB.defaultBlockState();
                case 1 -> Blocks.MOSSY_COBBLESTONE.defaultBlockState();
                default -> Blocks.GRAVEL.defaultBlockState();
            };
        }
        return null;
    }

    /**
     * 村舍地块：一间 9×9 的小屋（原木+圆石+木板，门口两格高，带窗），
     * 屋里有物资箱、工作台、书架、火把，屋外墙边一块 5×4 的麦田 + 水渠，再来两个干草垛和一圈栅栏。
     *
     * <p>跟高楼一样全部由坐标哈希决定，一格一格往上搭，区块重复生成结果一致。
     * 床不放：这个维度床会炸（跟下界一样），村里用羊毛台子代替。
     */
    private void buildVillage(ChunkAccess chunk, int x, int z, int lx, int lz, int cellX, int cellZ) {
        int lx2 = Math.floorMod(lx, cell);
        int lz2 = Math.floorMod(lz, cell);
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        long h = hash(cellX, cellZ, 0x5A17E11FL);

        BlockState plank = Blocks.OAK_PLANKS.defaultBlockState();
        BlockState wall = (Math.floorMod(h >>> 9, 3) == 0 ? Blocks.SPRUCE_PLANKS : Blocks.OAK_PLANKS)
                .defaultBlockState();
        BlockState glass = Blocks.GLASS.defaultBlockState();

        // ---- 小屋：16..24 ----
        if (lx2 >= 16 && lx2 <= 24 && lz2 >= 16 && lz2 <= 24) {
            boolean ring = lx2 == 16 || lx2 == 24 || lz2 == 16 || lz2 == 24;
            int doorX = 20;
            int doorZ = 16;
            boolean doorCol = lx2 == doorX && lz2 == doorZ;
            boolean window = ring && !(lx2 == 16 && lz2 == 16) && !(lx2 == 24 && lz2 == 16)
                    && !(lx2 == 16 && lz2 == 24) && !(lx2 == 24 && lz2 == 24)
                    && (lx2 == 18 || lx2 == 22 || lz2 == 18 || lz2 == 22);
            for (int y = GROUND_Y; y <= GROUND_Y + 4; y++) {
                int rel = y - GROUND_Y;
                p.set(x, y, z);
                if (rel == 0) {
                    chunk.setBlockState(p, ring ? Blocks.COBBLESTONE.defaultBlockState() : plank, false);
                } else if (rel == 1) {
                    if (doorCol) {
                        chunk.setBlockState(p, Blocks.OAK_DOOR.defaultBlockState()
                                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH)
                                .setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER), false);
                    } else if (ring) {
                        chunk.setBlockState(p, Blocks.COBBLESTONE.defaultBlockState(), false);
                    } else {
                        BlockState prop = villageProp(lx2, lz2, h);
                        if (prop != null) {
                            chunk.setBlockState(p, prop, false);
                            if (prop.is(com.ziyete.jiuwei.JiuweiMod.SUPPLY_CRATE.get())) {
                                chunk.setBlockEntity(new com.ziyete.jiuwei.block.SupplyCrateBlockEntity(
                                        new BlockPos(x, y, z), prop));
                            }
                        }
                    }
                } else if (rel == 2) {
                    if (doorCol) {
                        chunk.setBlockState(p, Blocks.OAK_DOOR.defaultBlockState()
                                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH)
                                .setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER), false);
                    } else if (ring) {
                        chunk.setBlockState(p, window ? glass : wall, false);
                    }
                } else if (rel == 3) {
                    if (ring) {
                        chunk.setBlockState(p, window ? glass : wall, false);
                    }
                } else {
                    // 屋顶
                    chunk.setBlockState(p, wall, false);
                }
            }
            return;
        }

        // ---- 麦田：16..20 / 26..29 ----
        BlockPos.MutableBlockPos pp = new BlockPos.MutableBlockPos();
        if (lx2 >= 16 && lx2 <= 20 && lz2 >= 26 && lz2 <= 29) {
            pp.set(x, GROUND_Y, z);
            boolean water = lx2 == 18 && lz2 == 28;
            if (water) {
                chunk.setBlockState(pp, Blocks.WATER.defaultBlockState(), false);
            } else {
                chunk.setBlockState(pp, Blocks.FARMLAND.defaultBlockState(), false);
                pp.set(x, GROUND_Y + 1, z);
                int age = (int) Math.floorMod(hash(lx2 * 31 + cellX, lz2 + cellZ, h), 4) + 4;
                chunk.setBlockState(pp, Blocks.WHEAT.defaultBlockState()
                        .setValue(BlockStateProperties.AGE_7, age), false);
            }
            return;
        }

        // ---- 干草垛 ----
        if (lx2 >= 23 && lx2 <= 24 && lz2 >= 26 && lz2 <= 27) {
            for (int dy = 1; dy <= 2; dy++) {
                p.set(x, GROUND_Y + dy, z);
                chunk.setBlockState(p, Blocks.HAY_BLOCK.defaultBlockState(), false);
            }
            return;
        }

        // ---- 栅栏：沿 z=25 的一排 ----
        if (lz2 == 25 && lx2 >= 16 && lx2 <= 24 && Math.floorMod(lx2, 2) == 0) {
            p.set(x, GROUND_Y + 1, z);
            chunk.setBlockState(p, Blocks.OAK_FENCE.defaultBlockState(), false);
            return;
        }

        // ---- 门口小路：z=14..15 一条土径 ----
        if (lx2 >= 19 && lx2 <= 21 && lz2 >= 14 && lz2 <= 15) {
            p.set(x, GROUND_Y, z);
            chunk.setBlockState(p, Blocks.DIRT_PATH.defaultBlockState(), false);
        }
    }

    /** 村舍室内陈设（相对小屋左下角 16,16 的偏移） */
    private static BlockState villageProp(int lx2, int lz2, long h) {
        if (lx2 == 21 && lz2 == 21) {
            return com.ziyete.jiuwei.JiuweiMod.SUPPLY_CRATE.get().defaultBlockState();
        }
        // 0.6.10：再放一个补给箱，室内不至于只有孤零零一个箱子
        if (lx2 == 20 && lz2 == 22) {
            return com.ziyete.jiuwei.JiuweiMod.SUPPLY_CRATE.get().defaultBlockState();
        }
        if (lx2 == 18 && lz2 == 21) {
            return Blocks.CRAFTING_TABLE.defaultBlockState();
        }
        if (lx2 == 22 && lz2 == 18) {
            return Blocks.BOOKSHELF.defaultBlockState();
        }
        if (lx2 == 17 && lz2 == 18) {
            return Blocks.TORCH.defaultBlockState();
        }
        // 炉子 / 木桶 / 箱子（原版没有衣柜，用这几个凑）
        if (lx2 == 19 && lz2 == 21) {
            return Blocks.FURNACE.defaultBlockState();
        }
        if (lx2 == 18 && lz2 == 23) {
            return Blocks.BARREL.defaultBlockState();
        }
        if (lx2 == 22 && lz2 == 23) {
            return Blocks.CHEST.defaultBlockState();
        }
        // 落地灯笼：夜里屋里也有光
        if (lx2 == 22 && lz2 == 16) {
            return Blocks.LANTERN.defaultBlockState();
        }
        // 0.6.10 补光：9×9 小屋只有门口一盏根本照不到里屋东侧，再补一盏落地灯笼
        // 和一盏挂西墙的壁火把（壁火把必须靠在 16 那圈墙上，朝东朝里）
        if (lx2 == 23 && lz2 == 20) {
            return Blocks.LANTERN.defaultBlockState();
        }
        if (lx2 == 17 && lz2 == 17) {
            return Blocks.WALL_TORCH.defaultBlockState()
                    .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST);
        }
        // 桌椅：矮台阶当桌面和凳子
        if ((lx2 == 20 || lx2 == 21) && lz2 == 19) {
            return Blocks.OAK_SLAB.defaultBlockState();
        }
        if ((lx2 == 19 || lx2 == 22) && lz2 == 19) {
            return Blocks.OAK_FENCE.defaultBlockState();
        }
        // 地毯：门口到箱子之间铺一条
        if (lx2 == 20 && lz2 >= 17 && lz2 <= 18) {
            return Blocks.WHITE_CARPET.defaultBlockState();
        }
        if (lx2 >= 21 && lx2 <= 22 && lz2 >= 22 && lz2 <= 23) {
            // 羊毛台子（代替床，这个维度床会炸）
            return (Math.floorMod(h, 2) == 0 ? Blocks.RED_WOOL : Blocks.BLUE_WOOL)
                    .defaultBlockState();
        }
        return null;
    }

    /**
     * 野地地块：几棵树 + 草丛 + 零星碎石。
     *
     * <p>树是"每列一问"的打法：先算这个街区里树的中心（3×3 网格里随机取 2~3 棵），
     * 这一列若落在某棵树的范围就长木头/叶子，所以不需要跨区块的延迟放置。
     */
    private void buildWild(ChunkAccess chunk, int x, int z, int lx, int lz, int cellX, int cellZ) {
        int lx2 = Math.floorMod(lx, cell);
        int lz2 = Math.floorMod(lz, cell);
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        if (lx2 < 12 || lx2 > 27 || lz2 < 12 || lz2 > 27) {
            return;
        }
        long h = hash(cellX, cellZ, 0x71EE5EEDL);
        int trees = 3;
        boolean spruce = Math.floorMod(h >>> 5, 2) == 0;
        for (int t = 0; t < trees; t++) {
            long th = hash(cellX * 31 + t, cellZ * 17 - t, h);
            int tx = 13 + (int) Math.floorMod(th >>> 7, 12);
            int tz = 13 + (int) Math.floorMod(th >>> 19, 12);
            int trunk = 4 + (int) Math.floorMod(th >>> 31, 3); // 4~6 高
            int dx = Math.abs(lx2 - tx);
            int dz = Math.abs(lz2 - tz);

            if (dx == 0 && dz == 0) {
                // 树干
                for (int dy = 1; dy <= trunk; dy++) {
                    p.set(x, GROUND_Y + dy, z);
                    chunk.setBlockState(p, (spruce ? Blocks.SPRUCE_LOG : Blocks.OAK_LOG)
                            .defaultBlockState(), false);
                }
                continue;
            }
            if (dx <= 2 && dz <= 2) {
                // 树冠：三层，越上越小
                for (int dy = trunk - 1; dy <= trunk + 1; dy++) {
                    int r = dy == trunk + 1 ? 1 : 2;
                    if (dx <= r && dz <= r && (dx != r || dz != r)) {
                        p.set(x, GROUND_Y + dy, z);
                        chunk.setBlockState(p, (spruce ? Blocks.SPRUCE_LEAVES : Blocks.OAK_LEAVES)
                                .defaultBlockState(), false);
                    }
                }
            }
        }

        // 草丛 / 花 / 碎石
        long gh = hash(lx2 * 7 + cellX, lz2 * 11 + cellZ, 0x2C1B3C4DL);
        int pick = (int) Math.floorMod(gh, 100);
        p.set(x, GROUND_Y + 1, z);
        if (pick < 26) {
            chunk.setBlockState(p, Blocks.GRASS.defaultBlockState(), false);
        } else if (pick < 34) {
            chunk.setBlockState(p, Blocks.FERN.defaultBlockState(), false);
        } else if (pick < 40) {
            chunk.setBlockState(p, switch ((int) Math.floorMod(gh >>> 9, 3)) {
                case 0 -> Blocks.DANDELION.defaultBlockState();
                case 1 -> Blocks.POPPY.defaultBlockState();
                default -> Blocks.CORNFLOWER.defaultBlockState();
            }, false);
        } else if (pick < 45) {
            chunk.setBlockState(p, Blocks.COBBLESTONE.defaultBlockState(), false);
        } else if (pick < 48) {
            chunk.setBlockState(p, Blocks.DEAD_BUSH.defaultBlockState(), false);
        }
    }

    /** 角柱与中段交替留窗，避免整面玻璃 */
    private boolean isWindowSpot(int lx, int lz) {
        if (lx == 10 || lx == 29) {
            return Math.floorMod(lz, 5) == 2 && lz > 10 && lz < 29;
        }
        return Math.floorMod(lx, 5) == 2 && lx > 10 && lx < 29;
    }

    private BlockState wallState(long h) {
        int pick = (int) Math.floorMod(h >>> 21, 4);
        return switch (pick) {
            case 0 -> Blocks.LIGHT_GRAY_CONCRETE.defaultBlockState();
            case 1 -> Blocks.STONE_BRICKS.defaultBlockState();
            case 2 -> Blocks.DEEPSLATE_TILES.defaultBlockState();
            default -> Blocks.GRAY_CONCRETE.defaultBlockState();
        };
    }

    /** 稳定的小哈希：同一格两次生成必须得到同一结果，不能用 Random；轮次一并混进来 */
    public static long stableHash(int x, int z, long salt) {
        return hash(x, z, salt);
    }

    /** 某街区楼体哈希（楼层数、材质、门向都由它派生；RadFrames 挂展示框也要用） */
    public static long towerHash(int cellX, int cellZ) {
        return hash(cellX, cellZ, 0x9E3779B97F4A7C15L);
    }

    /** 某街区高楼的总层数（4~12） */
    public static int towerFloors(int cellX, int cellZ) {
        return 4 + (int) Math.floorMod(towerHash(cellX, cellZ) >>> 7, 9);
    }

    private static long hash(int x, int z, long salt) {        long v = x * 0x1F1F1F1FL + z * 0x9E3779B1L + salt + round * 0x9E3779B97F4A7C15L;
        v ^= v >>> 33;
        v *= 0xFF51AFD7ED558CCDL;
        v ^= v >>> 33;
        v *= 0xC4CEB9FE1A85EC53L;
        v ^= v >>> 33;
        return v;
    }

    // ---------------- 门（生成与"补门守卫"共用同一套算法） -------------

    /**
     * 某个街区的门在哪：返回 {cell 内 lx, cell 内 lz, 朝向 0=北 1=南 2=西 3=东}。
     * 这个街区没有楼（62% 才有）就返回 null。
     *
     * <p>{@link RadDoorFix} 在区块加载后补门用的就是这个方法 —— 两边必须一致。
     */
    public static int[] doorInfo(int cellX, int cellZ) {
        long h = hash(cellX, cellZ, 0x9E3779B97F4A7C15L);
        if (lotType(cellX, cellZ) != LOT_TOWER) {
            return null;
        }
        int face = (int) Math.floorMod(h >>> 3, 4);
        int mid = 19 + (int) Math.floorMod(h >>> 5, 2);
        return switch (face) {
            case 0 -> new int[]{mid, 10, 0};
            case 1 -> new int[]{mid, 29, 1};
            case 2 -> new int[]{10, mid, 2};
            default -> new int[]{29, mid, 3};
        };
    }

    /** 门的方块状态：朝向编号 + 上下半 */
    public static BlockState doorBlockState(int face, DoubleBlockHalf half) {
        Direction facing = switch (face) {
            case 0 -> Direction.NORTH;
            case 1 -> Direction.SOUTH;
            case 2 -> Direction.WEST;
            default -> Direction.EAST;
        };
        return Blocks.OAK_DOOR.defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, facing)
                .setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, half);
    }

    @Override
    public void buildSurface(WorldGenRegion region, StructureManager structures, RandomState random,
                             ChunkAccess chunk) {
        // 表面已在 fillFromNoise 里铺好，这里不做事
    }

    @Override
    public void applyCarvers(WorldGenRegion region, long seed, RandomState random, BiomeManager biomeManager,
                             StructureManager structures, ChunkAccess chunk, GenerationStep.Carving step) {
        // 洞穴由 undergroundState 自己挖，这里不做事
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion region) {
        // 生物由本模组自己刷，原版刷怪器不参与
    }

    @Override
    public int getGenDepth() {
        // 必须和 data/jiuwei/dimension_type/radiation_zone.json 里的 height 一致（576）：
        // 从 -64 起算，最高到 511 —— 这样"地面 +400 格"的空投落点（Y464）才塞得下。
        return 576;
    }

    @Override
    public int getSeaLevel() {
        return GROUND_Y;
    }

    @Override
    public int getMinY() {
        return -64;
    }

    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor level, RandomState random) {
        return insidePlatform(x - originX(), z - originZ()) ? GROUND_Y : level.getMinBuildHeight();
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor level, RandomState random) {
        // 数组长度必须等于 genDepth，否则 iterateNoiseColumn 之类会越界；
        // 内容按本维度真实地形填：Y64 及以下实心、以上空气
        int depth = getGenDepth();
        BlockState[] states = new BlockState[depth];
        int minY = level.getMinBuildHeight();
        boolean inside = insidePlatform(x - originX(), z - originZ());
        for (int i = 0; i < depth; i++) {
            int y = minY + i;
            states[i] = y <= GROUND_Y && inside
                    ? Blocks.STONE.defaultBlockState()
                    : Blocks.AIR.defaultBlockState();
        }
        return new NoiseColumn(minY, states);
    }

    @Override
    public void addDebugScreenInfo(java.util.List<String> info, RandomState random, BlockPos pos) {
        info.add("jiuwei radiation_zone round=" + round
                + " origin=" + originX() + "," + originZ()
                + " " + size + "x" + size + " cell=" + cell);
    }
}
