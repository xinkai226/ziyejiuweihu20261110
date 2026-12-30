package com.ziyete.jiuwei.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 物资箱的方块实体：27 格容器 + 定时刷新。
 *
 * 刷新规则（记在 getGameTime 上，不依赖真实时钟，存档读档都连续）：
 *   放下来第一次 tick 就填满一次；
 *   军绿箱每 5 分钟、金箱每 8 分钟到点换一批（0.6.10 起不再要求先被掏空）；
 *   每次补货有概率刷出武器：军绿 12%、金箱 30%，武器池里混有 TACZ 的枪械。
 */
public class SupplyCrateBlockEntity extends BaseContainerBlockEntity {

    public static final int SIZE = 27;
    /** 军绿箱：5 分钟（6000 tick） */
    public static final long GREEN_INTERVAL = 6000L;
    /** 金箱：8 分钟（9600 tick） */
    public static final long GOLD_INTERVAL = 9600L;

    private NonNullList<ItemStack> items = NonNullList.withSize(SIZE, ItemStack.EMPTY);
    /** -1 表示还没定过时间，第一次 tick 会立刻补一批 */
    private long nextRefill = -1L;

    public SupplyCrateBlockEntity(BlockPos pos, BlockState state) {
        super(com.ziyete.jiuwei.JiuweiMod.SUPPLY_CRATE_BE.get(), pos, state);
    }

    public boolean isGolden() {
        return getBlockState().is(com.ziyete.jiuwei.JiuweiMod.SUPPLY_CRATE_GOLD.get());
    }

    // ===== 容器接口 =====

    @Override
    public int getContainerSize() {
        return SIZE;
    }

    @Override
    public boolean isEmpty() {
        for (ItemStack stack : items) {
            if (!stack.isEmpty()) {
                return false;
            }
        }
        return true;
    }

    @Override
    public ItemStack getItem(int slot) {
        return items.get(slot);
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        ItemStack stack = ContainerHelper.removeItem(items, slot, amount);
        if (!stack.isEmpty()) {
            setChanged();
        }
        return stack;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        return ContainerHelper.takeItem(items, slot);
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        items.set(slot, stack);
        setChanged();
    }

    @Override
    public void clearContent() {
        // 不能直接 items.clear()：NonNullList 会被清成 0 格，容器大小就乱了
        for (int i = 0; i < SIZE; i++) {
            items.set(i, ItemStack.EMPTY);
        }
        setChanged();
    }

    @Override
    public boolean stillValid(Player player) {
        return Container.stillValidBlockEntity(this, player);
    }

    @Override
    protected Component getDefaultName() {
        return Component.translatable(isGolden() ? "block.jiuwei.supply_crate_gold" : "block.jiuwei.supply_crate");
    }

    /** 不开原版箱子那种 GUI：右键直接领走（见 SupplyCrateBlock#use），所以这里没有菜单 */
    @Override
    protected AbstractContainerMenu createMenu(int containerId, Inventory playerInventory) {
        return null;
    }

    // ===== 存档 =====

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        items = NonNullList.withSize(SIZE, ItemStack.EMPTY);
        ContainerHelper.loadAllItems(tag, items);
        nextRefill = tag.getLong("NextRefill");
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        ContainerHelper.saveAllItems(tag, items);
        tag.putLong("NextRefill", nextRefill);
    }

    // ===== 定时刷新 =====

    public static void tick(Level level, BlockPos pos, BlockState state, SupplyCrateBlockEntity be) {
        if (level.isClientSide()) {
            return;
        }
        long now = level.getGameTime();
        if (be.nextRefill < 0L) {
            be.refill(level.getRandom(), now);
            return;
        }
        // 0.6.10：改成"到点就换一批"，不再要求箱子先被掏空 —— 你之前说的"箱子定时刷新"就是这个。
        // 手里还有东西也会被换掉，所以补给箱是"限时补给点"，不是仓库。
        if (now >= be.nextRefill) {
            boolean hadLoot = !be.isEmpty();
            be.refill(level.getRandom(), now);
            if (hadLoot) {
                be.setChanged();
            }
        }
    }

    /** 补一批物资：先清空，再随机撒 4~8 格（金箱多一格） */
    public void refill(RandomSource random, long now) {
        for (int i = 0; i < SIZE; i++) {
            items.set(i, ItemStack.EMPTY);
        }
        boolean golden = isGolden();
        int slots = 4 + random.nextInt(4) + (golden ? 1 : 0);
        for (int n = 0; n < slots; n++) {
            ItemStack stack = roll(random, golden);
            if (stack.isEmpty()) {
                continue;
            }
            int slot = firstFreeSlot(random);
            if (slot < 0) {
                break;
            }
            items.set(slot, stack);
        }
        nextRefill = now + (golden ? GOLD_INTERVAL : GREEN_INTERVAL);
        setChanged();
    }

    /** 地图重建时用：不管现在空不空，立刻按这一轮重新补满 */
    public void forceRefill(net.minecraft.world.level.Level level) {
        refill(level.getRandom(), level.getGameTime());
    }

    private int firstFreeSlot(RandomSource random) {
        int start = random.nextInt(SIZE);
        for (int i = 0; i < SIZE; i++) {
            int slot = (start + i) % SIZE;
            if (items.get(slot).isEmpty()) {
                return slot;
            }
        }
        return -1;
    }

    /** 物品池：军绿是日用物资，金箱是好东西；两种箱子都有概率刷出武器（含 TACZ 枪械） */
    private static ItemStack roll(RandomSource random, boolean golden) {
        // 武器：军绿箱 12%，金箱 30%。武器池由 RadFrames 统一提供
        // （原版近战/远程 + 运行期扫到的 TACZ 枪械，没装 TACZ 就只有原版的）
        if (random.nextInt(100) < (golden ? 30 : 12)) {
            return com.ziyete.jiuwei.worldgen.RadFrames.pickWeapon(random);
        }
        if (golden) {
            return switch (random.nextInt(10)) {
                case 0 -> new ItemStack(Items.DIAMOND, 1 + random.nextInt(3));
                case 1 -> new ItemStack(Items.GOLD_INGOT, 3 + random.nextInt(6));
                case 2 -> new ItemStack(Items.EMERALD, 2 + random.nextInt(4));
                case 3 -> new ItemStack(Items.NETHERITE_INGOT, 1);
                case 4 -> new ItemStack(Items.GOLDEN_APPLE, 1 + random.nextInt(2));
                case 5 -> new ItemStack(Items.ENCHANTED_GOLDEN_APPLE, 1);
                case 6 -> new ItemStack(Items.DIAMOND, 1 + random.nextInt(2));
                case 7 -> new ItemStack(Items.LAPIS_LAZULI, 8 + random.nextInt(8));
                case 8 -> new ItemStack(Items.EXPERIENCE_BOTTLE, 4 + random.nextInt(8));
                default -> new ItemStack(Items.GOLD_INGOT, 2 + random.nextInt(4));
            };
        }
        return switch (random.nextInt(10)) {
            case 0, 1 -> new ItemStack(Items.IRON_INGOT, 2 + random.nextInt(5));
            case 2 -> new ItemStack(Items.BREAD, 2 + random.nextInt(4));
            case 3 -> new ItemStack(Items.TORCH, 4 + random.nextInt(9));
            case 4 -> new ItemStack(Items.ARROW, 8 + random.nextInt(17));
            case 5 -> new ItemStack(Items.LEATHER, 1 + random.nextInt(4));
            case 6 -> new ItemStack(Items.IRON_NUGGET, 8 + random.nextInt(9));
            case 7 -> new ItemStack(Items.COAL, 4 + random.nextInt(9));
            case 8 -> new ItemStack(Items.STRING, 2 + random.nextInt(5));
            default -> new ItemStack(Items.DIAMOND, 1);
        };
    }

    /** 右键领走：能塞进背包的塞进去，塞不下的掉在玩家脚下，返回领到的件数 */
    public int lootAll(Player player) {
        int taken = 0;
        for (int i = 0; i < SIZE; i++) {
            ItemStack stack = items.get(i);
            if (stack.isEmpty()) {
                continue;
            }
            ItemStack copy = stack.copy();
            items.set(i, ItemStack.EMPTY);
            if (!player.getInventory().add(copy)) {
                player.drop(copy, false);
            }
            taken++;
        }
        if (taken > 0) {
            long now = level != null ? level.getGameTime() : 0L;
            nextRefill = now + (isGolden() ? GOLD_INTERVAL : GREEN_INTERVAL);
            setChanged();
        }
        return taken;
    }

    /** 还要等多少秒才能刷新（已经空了才计时，否则返回 0） */
    public long refillSecondsLeft(Level level) {
        if (nextRefill < 0L || !isEmpty()) {
            return 0L;
        }
        long left = nextRefill - level.getGameTime();
        return left <= 0L ? 0L : (left / 20L) + 1L;
    }
}
