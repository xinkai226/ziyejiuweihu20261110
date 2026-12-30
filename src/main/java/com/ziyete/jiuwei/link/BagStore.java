package com.ziyete.jiuwei.link;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.economy.Wallet;
import com.ziyete.jiuwei.network.JiuweiNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * 九尾行囊：跟玩家背包完全独立的一套存储，存在玩家 NBT 里（jiuwei:bag）。
 * 容量 = 20 + 20 × 等级（0~20 级，最多 420 格，21 页）。
 * 8 / 9 / 10 级各多一个"护身黄格"：放进去的东西死亡不掉落（存在 jiuwei:bag_secure 里）。
 * 升级材料不够的部分可以花经济补（缺口 × 单价 × 1.5 向上取整），
 * 单价与倍率写在 config/jiuwei-bag-cost.txt，服主可改。
 * 面板里左键格子 = 取出到玩家背包；潜行左键 = 把主手物品存进行囊。
 */
public final class BagStore {

    public static final int BASE_SIZE = 20;
    public static final int PER_LEVEL = 20;
    public static final int MAX_LEVEL = 20;
    /** 第一页固定 20 格（面板 5×4），多的部分翻页 */
    public static final int PAGE_SIZE = 20;

    private static final String TAG = "jiuwei:bag";
    private static final String TAG_SLOT = "Slot";
    private static final String TAG_LEVEL = "jiuwei:bag_level";
    private static final String TAG_SECURE = "jiuwei:bag_secure";

    private BagStore() {}

    // ---------------- 等级 / 容量 ----------------

    public static int level(ServerPlayer player) {
        int lv = player.getPersistentData().getInt(TAG_LEVEL);
        return Math.max(0, Math.min(MAX_LEVEL, lv));
    }

    public static int size(ServerPlayer player) {
        return size(level(player));
    }

    /** 容量只跟等级有关，客户端也要算（面板显示 XX / YY） */
    public static int size(int level) {
        return BASE_SIZE + PER_LEVEL * Math.max(0, Math.min(MAX_LEVEL, level));
    }

    /** 8 / 9 / 10 级各给 1 个护身黄格，最多 3 个 */
    public static int secureSlots(ServerPlayer player) {
        return Math.max(0, Math.min(3, level(player) - 7));
    }

    public static int pages(ServerPlayer player) {
        return Math.max(1, (size(player) + PAGE_SIZE - 1) / PAGE_SIZE);
    }

    // ---------------- 存 / 取 ----------------

    /** 读出全部格子（空位是 EMPTY） */
    public static List<ItemStack> load(ServerPlayer player) {
        int size = size(player);
        List<ItemStack> list = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            list.add(ItemStack.EMPTY);
        }
        ListTag tags = player.getPersistentData().getList(TAG, Tag.TAG_COMPOUND);
        for (int i = 0; i < tags.size(); i++) {
            CompoundTag entry = tags.getCompound(i);
            int slot = entry.getByte(TAG_SLOT) & 0xFF;
            if (slot >= size) {
                continue;
            }
            ItemStack stack = ItemStack.of(entry);
            if (!stack.isEmpty()) {
                list.set(slot, stack);
            }
        }
        return list;
    }

    public static void save(ServerPlayer player, List<ItemStack> list) {
        int size = size(player);
        ListTag tags = new ListTag();
        for (int i = 0; i < size; i++) {
            ItemStack stack = i < list.size() ? list.get(i) : ItemStack.EMPTY;
            if (stack.isEmpty()) {
                continue;
            }
            CompoundTag entry = new CompoundTag();
            entry.putByte(TAG_SLOT, (byte) i);
            stack.save(entry);
            tags.add(entry);
        }
        player.getPersistentData().put(TAG, tags);
    }

    /** 把行囊内容同步给客户端面板（顺带把玩家背包摆好一起推，面板才能像箱子一样显示） */
    public static void sync(ServerPlayer player) {
        JiuweiNetwork.CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
                new JiuweiNetwork.BagSyncPacket(load(player), snapshotInventory(player),
                        level(player), secure(player)));
    }

    /**
     * 玩家背包快照，共 36 格，按箱子面板的摆法：
     * 0~26 = 主背包（vanilla 槽 9~35），27~35 = 快捷栏（vanilla 槽 0~8）。
     */
    public static List<ItemStack> snapshotInventory(ServerPlayer player) {
        List<ItemStack> list = new ArrayList<>(36);
        for (int i = 9; i <= 35; i++) {
            list.add(player.getInventory().getItem(i).copy());
        }
        for (int i = 0; i <= 8; i++) {
            list.add(player.getInventory().getItem(i).copy());
        }
        return list;
    }

    /** 快照下标 -> vanilla 背包槽号 */
    private static int toInvSlot(int view) {
        if (view < 0 || view >= 36) {
            return -1;
        }
        return view < 27 ? view + 9 : view - 27;
    }

    /**
     * 箱子式"点背包格子存进行囊"：优先往同物品没满的格子堆，堆不下再找空格。
     * viewSlot 是面板里的 0~35（主背包 27 + 快捷栏 9）。
     */
    public static void quickStore(ServerPlayer player, int viewSlot, int amount) {
        int inv = toInvSlot(viewSlot);
        if (inv < 0) {
            return;
        }
        ItemStack src = player.getInventory().getItem(inv);
        if (src.isEmpty()) {
            return;
        }
        int size = size(player);
        int move = amount <= 0 ? src.getCount() : Math.min(amount, src.getCount());
        List<ItemStack> bag = load(player);
        int left = move;
        // 先堆同类
        for (int i = 0; i < size && left > 0; i++) {
            ItemStack in = bag.get(i);
            if (!in.isEmpty() && ItemStack.isSameItemSameTags(in, src) && in.getCount() < in.getMaxStackSize()) {
                int space = in.getMaxStackSize() - in.getCount();
                int real = Math.min(space, left);
                in.grow(real);
                left -= real;
            }
        }
        // 再找空格
        for (int i = 0; i < size && left > 0; i++) {
            if (bag.get(i).isEmpty()) {
                bag.set(i, src.copyWithCount(left));
                left = 0;
            }
        }
        int moved = move - left;
        if (moved <= 0) {
            player.displayClientMessage(Component.literal("行囊满了，塞不进去")
                    .withStyle(ChatFormatting.RED), true);
            return;
        }
        src.shrink(moved);
        save(player, bag);
        player.displayClientMessage(Component.literal("已存入行囊 ×" + moved)
                .withStyle(ChatFormatting.AQUA), true);
    }

    public static void action(ServerPlayer player, int index, boolean store, int amount) {
        int size = size(player);
        if (index < 0 || index >= size) {
            return;
        }
        List<ItemStack> bag = load(player);
        ItemStack inSlot = bag.get(index);

        if (store) {
            ItemStack hand = player.getMainHandItem();
            if (hand.isEmpty()) {
                player.displayClientMessage(Component.literal("主手没有物品，手里的东西才能放进行囊")
                        .withStyle(ChatFormatting.GRAY), true);
                return;
            }
            int move = amount <= 0 ? hand.getCount() : Math.min(amount, hand.getCount());
            if (inSlot.isEmpty()) {
                bag.set(index, hand.copyWithCount(move));
            } else if (ItemStack.isSameItemSameTags(inSlot, hand) && inSlot.getCount() < inSlot.getMaxStackSize()) {
                int space = inSlot.getMaxStackSize() - inSlot.getCount();
                int real = Math.min(space, move);
                inSlot.grow(real);
                move = real;
            } else {
                player.displayClientMessage(Component.literal("这一格已经有别的物品了")
                        .withStyle(ChatFormatting.RED), true);
                return;
            }
            hand.shrink(move);
            save(player, bag);
            player.displayClientMessage(Component.literal("已存入行囊 · 第 " + (index + 1) + " 格")
                    .withStyle(ChatFormatting.AQUA), true);
            return;
        }

        if (inSlot.isEmpty()) {
            return;
        }
        ItemStack out = inSlot.copyWithCount(amount <= 0 ? inSlot.getCount() : Math.min(amount, inSlot.getCount()));
        // 先记住取出的数量：Inventory#add 会把 out 剩余（没塞进去的）改小，
        // 之前直接 shrink(out.getCount()) 在背包能全塞下时等于 shrink(0) → 行囊不清空 = 复制。
        int taken = out.getCount();
        if (!player.getInventory().add(out)) {
            // 背包满了，掉在脚下比直接消失好
            player.drop(out, false);
        }
        inSlot.shrink(taken);
        if (inSlot.isEmpty()) {
            bag.set(index, ItemStack.EMPTY);
        }
        save(player, bag);
        player.displayClientMessage(Component.literal("已取出行囊 · 第 " + (index + 1) + " 格")
                .withStyle(ChatFormatting.AQUA), true);
    }

    // ---------------- 护身黄格（死亡不掉落） ----------------

    /** 黄格内容：只有解锁的数量才有位置，没解锁的返回 EMPTY */
    public static List<ItemStack> secure(ServerPlayer player) {
        int slots = secureSlots(player);
        List<ItemStack> list = new ArrayList<>(3);
        ListTag tags = player.getPersistentData().getList(TAG_SECURE, Tag.TAG_COMPOUND);
        for (int i = 0; i < 3; i++) {
            list.add(ItemStack.EMPTY);
        }
        for (int i = 0; i < tags.size(); i++) {
            CompoundTag entry = tags.getCompound(i);
            int slot = entry.getByte(TAG_SLOT) & 0xFF;
            if (slot >= 3) {
                continue;
            }
            ItemStack stack = ItemStack.of(entry);
            if (!stack.isEmpty()) {
                list.set(slot, stack);
            }
        }
        for (int i = slots; i < 3; i++) {
            list.set(i, ItemStack.EMPTY);
        }
        return list;
    }

    public static void saveSecure(ServerPlayer player, List<ItemStack> list) {
        ListTag tags = new ListTag();
        for (int i = 0; i < 3; i++) {
            ItemStack stack = i < list.size() ? list.get(i) : ItemStack.EMPTY;
            if (stack.isEmpty()) {
                continue;
            }
            CompoundTag entry = new CompoundTag();
            entry.putByte(TAG_SLOT, (byte) i);
            stack.save(entry);
            tags.add(entry);
        }
        player.getPersistentData().put(TAG_SECURE, tags);
    }

    /** 把面板里某一格背包整叠塞进护身黄格；secureIndex<0 表示自动找一格能塞的 */
    public static void secureStore(ServerPlayer player, int secureIndex, int viewSlot) {
        int slots = secureSlots(player);
        if (slots <= 0) {
            player.displayClientMessage(Component.literal("黄格还没解锁（行囊 8 / 9 / 10 级各开 1 个）")
                    .withStyle(ChatFormatting.RED), true);
            return;
        }
        int inv = toInvSlot(viewSlot);
        if (inv < 0) {
            return;
        }
        ItemStack src = player.getInventory().getItem(inv);
        if (src.isEmpty()) {
            return;
        }
        List<ItemStack> secure = secure(player);
        if (secureIndex < 0) {
            secureIndex = -1;
            for (int i = 0; i < slots; i++) {
                if (secure.get(i).isEmpty()) {
                    secureIndex = i;
                    break;
                }
            }
            if (secureIndex < 0) {
                for (int i = 0; i < slots; i++) {
                    ItemStack in = secure.get(i);
                    if (ItemStack.isSameItemSameTags(in, src) && in.getCount() < in.getMaxStackSize()) {
                        secureIndex = i;
                        break;
                    }
                }
            }
            if (secureIndex < 0) {
                player.displayClientMessage(Component.literal("护身黄格都占满了")
                        .withStyle(ChatFormatting.RED), true);
                return;
            }
        }
        if (secureIndex >= slots) {
            player.displayClientMessage(Component.literal("黄格还没解锁（行囊 8 / 9 / 10 级各开 1 个）")
                    .withStyle(ChatFormatting.RED), true);
            return;
        }
        ItemStack inSlot = secure.get(secureIndex);
        if (!inSlot.isEmpty()) {
            if (!ItemStack.isSameItemSameTags(inSlot, src) || inSlot.getCount() >= inSlot.getMaxStackSize()) {
                player.displayClientMessage(Component.literal("这个黄格已经有别的物品了")
                        .withStyle(ChatFormatting.RED), true);
                return;
            }
            int space = inSlot.getMaxStackSize() - inSlot.getCount();
            int move = Math.min(space, src.getCount());
            inSlot.grow(move);
            src.shrink(move);
        } else {
            secure.set(secureIndex, src.copy());
            src.setCount(0);
        }
        saveSecure(player, secure);
        player.displayClientMessage(Component.literal("已放入护身黄格 · 第 " + (secureIndex + 1) + " 格（死亡不掉落）")
                .withStyle(ChatFormatting.YELLOW), true);
    }

    /** 从护身黄格取回背包 */
    public static void secureWithdraw(ServerPlayer player, int secureIndex) {
        int slots = secureSlots(player);
        if (secureIndex < 0 || secureIndex >= slots) {
            return;
        }
        List<ItemStack> secure = secure(player);
        ItemStack inSlot = secure.get(secureIndex);
        if (inSlot.isEmpty()) {
            return;
        }
        ItemStack out = inSlot.copy();
        int taken = out.getCount();
        if (!player.getInventory().add(out)) {
            player.drop(out, false);
        }
        inSlot.shrink(taken);
        if (inSlot.isEmpty()) {
            secure.set(secureIndex, ItemStack.EMPTY);
        }
        saveSecure(player, secure);
        player.displayClientMessage(Component.literal("已从护身黄格取回")
                .withStyle(ChatFormatting.AQUA), true);
    }

    /** 死亡时把黄格快照兜住，复活后写回（不依赖 persistent data 在死亡时是否被复制） */
    private static final java.util.Map<java.util.UUID, ListTag> DEATH_SECURE = new java.util.concurrent.ConcurrentHashMap<>();

    public static void onDeath(ServerPlayer player) {
        ListTag tags = player.getPersistentData().getList(TAG_SECURE, Tag.TAG_COMPOUND);
        DEATH_SECURE.put(player.getUUID(), tags.copy());
    }

    public static void onRespawn(ServerPlayer player) {
        ListTag keep = DEATH_SECURE.remove(player.getUUID());
        if (keep == null) {
            return;
        }
        player.getPersistentData().put(TAG_SECURE, keep.copy());
    }

    // ---------------- 升级 ----------------

    /** 一条升级材料：match 判定、count 需要多少、price 缺 1 个折多少 $（再乘手续费倍率） */
    private record Need(Predicate<ItemStack> match, int count, String name, int price) {
        boolean ok(ItemStack stack) {
            return !stack.isEmpty() && match.test(stack);
        }
    }

    private static Need need(Item item, int count, String name, int price) {
        return new Need(stack -> stack.is(item), count, name, price);
    }

    private static final Need PLANKS = new Need(stack -> stack.is(ItemTags.PLANKS), 0, "木板", 20);

    private static Need planks(int count) {
        return new Need(PLANKS.match, count, "木板", PLANKS.price);
    }

    // 缺料单价（默认值；config/jiuwei-bag-cost.txt 里的同名键会覆盖它）
    private static final int P_IRON = 60;
    private static final int P_LEATHER = 80;
    private static final int P_PLATE = 40;
    private static final int P_NUGGET = 1;
    private static final int P_EMERALD = 200;
    private static final int P_LAPIS = 30;
    private static final int P_GOLD = 150;
    private static final int P_IRONBLOCK = 560;

    /** 下标 = 当前等级；升级到 等级+1 所需材料（20 条，覆盖 0 → 20 级） */
    private static final List<List<Need>> COSTS = List.of(
            // 0 → 1
            List.of(planks(10), need(Items.IRON_INGOT, 1, "铁锭", P_IRON)),
            // 1 → 2
            List.of(planks(15), need(Items.LEATHER, 6, "皮革", P_LEATHER),
                    need(Items.IRON_INGOT, 3, "铁锭", P_IRON)),
            // 2 → 3
            List.of(planks(20), need(Items.LEATHER, 6, "皮革", P_LEATHER),
                    need(JiuweiMod.IRON_PLATE.get(), 16, "铁片", P_PLATE)),
            // 3 → 4
            List.of(planks(20), need(JiuweiMod.IRON_PLATE.get(), 16, "铁片", P_PLATE),
                    need(Items.IRON_NUGGET, 64, "铁粒", P_NUGGET)),
            // 4 → 5
            List.of(planks(20), need(JiuweiMod.IRON_PLATE.get(), 16, "铁片", P_PLATE),
                    need(Items.IRON_NUGGET, 64, "铁粒", P_NUGGET),
                    need(Items.EMERALD, 10, "绿宝石", P_EMERALD)),
            // 5 → 6
            List.of(need(JiuweiMod.IRON_PLATE.get(), 16, "铁片", P_PLATE),
                    need(Items.IRON_NUGGET, 64, "铁粒", P_NUGGET),
                    need(Items.EMERALD, 10, "绿宝石", P_EMERALD)),
            // 6 → 7
            List.of(need(JiuweiMod.IRON_PLATE.get(), 16, "铁片", P_PLATE),
                    need(Items.EMERALD, 10, "绿宝石", P_EMERALD),
                    need(Items.GOLD_INGOT, 10, "金锭", P_GOLD)),
            // 7 → 8
            List.of(need(Items.IRON_BLOCK, 1, "铁块", P_IRONBLOCK),
                    need(Items.EMERALD, 3, "绿宝石", P_EMERALD),
                    need(Items.LAPIS_LAZULI, 10, "青金石", P_LAPIS)),
            // 8 → 9
            List.of(need(Items.IRON_BLOCK, 10, "铁块", P_IRONBLOCK),
                    need(Items.EMERALD, 12, "绿宝石", P_EMERALD),
                    need(Items.LAPIS_LAZULI, 30, "青金石", P_LAPIS)),
            // 9 → 10
            List.of(need(Items.IRON_BLOCK, 10, "铁块", P_IRONBLOCK),
                    need(Items.EMERALD, 32, "绿宝石", P_EMERALD),
                    need(Items.LAPIS_LAZULI, 64, "青金石", P_LAPIS)),
            // 10 → 11
            List.of(need(Items.IRON_BLOCK, 12, "铁块", P_IRONBLOCK),
                    need(Items.EMERALD, 40, "绿宝石", P_EMERALD),
                    need(Items.LAPIS_LAZULI, 64, "青金石", P_LAPIS),
                    need(Items.GOLD_INGOT, 16, "金锭", P_GOLD)),
            // 11 → 12
            List.of(need(Items.IRON_BLOCK, 14, "铁块", P_IRONBLOCK),
                    need(Items.EMERALD, 48, "绿宝石", P_EMERALD),
                    need(Items.LAPIS_LAZULI, 64, "青金石", P_LAPIS),
                    need(Items.GOLD_INGOT, 24, "金锭", P_GOLD)),
            // 12 → 13
            List.of(need(Items.IRON_BLOCK, 16, "铁块", P_IRONBLOCK),
                    need(Items.EMERALD, 56, "绿宝石", P_EMERALD),
                    need(Items.LAPIS_LAZULI, 64, "青金石", P_LAPIS),
                    need(Items.GOLD_INGOT, 32, "金锭", P_GOLD)),
            // 13 → 14
            List.of(need(Items.IRON_BLOCK, 18, "铁块", P_IRONBLOCK),
                    need(Items.EMERALD, 64, "绿宝石", P_EMERALD),
                    need(Items.LAPIS_LAZULI, 64, "青金石", P_LAPIS),
                    need(Items.GOLD_INGOT, 40, "金锭", P_GOLD)),
            // 14 → 15
            List.of(need(Items.IRON_BLOCK, 20, "铁块", P_IRONBLOCK),
                    need(Items.EMERALD, 64, "绿宝石", P_EMERALD),
                    need(Items.LAPIS_LAZULI, 64, "青金石", P_LAPIS),
                    need(Items.GOLD_INGOT, 48, "金锭", P_GOLD)),
            // 15 → 16
            List.of(need(Items.IRON_BLOCK, 24, "铁块", P_IRONBLOCK),
                    need(Items.EMERALD, 64, "绿宝石", P_EMERALD),
                    need(Items.LAPIS_LAZULI, 64, "青金石", P_LAPIS),
                    need(Items.GOLD_INGOT, 56, "金锭", P_GOLD)),
            // 16 → 17
            List.of(need(Items.IRON_BLOCK, 28, "铁块", P_IRONBLOCK),
                    need(Items.EMERALD, 64, "绿宝石", P_EMERALD),
                    need(Items.LAPIS_LAZULI, 64, "青金石", P_LAPIS),
                    need(Items.GOLD_INGOT, 64, "金锭", P_GOLD)),
            // 17 → 18
            List.of(need(Items.IRON_BLOCK, 32, "铁块", P_IRONBLOCK),
                    need(Items.EMERALD, 64, "绿宝石", P_EMERALD),
                    need(Items.LAPIS_LAZULI, 64, "青金石", P_LAPIS),
                    need(Items.GOLD_INGOT, 64, "金锭", P_GOLD)),
            // 18 → 19
            List.of(need(Items.IRON_BLOCK, 36, "铁块", P_IRONBLOCK),
                    need(Items.EMERALD, 64, "绿宝石", P_EMERALD),
                    need(Items.LAPIS_LAZULI, 64, "青金石", P_LAPIS),
                    need(Items.GOLD_INGOT, 64, "金锭", P_GOLD)),
            // 19 → 20
            List.of(need(Items.IRON_BLOCK, 40, "铁块", P_IRONBLOCK),
                    need(Items.EMERALD, 64, "绿宝石", P_EMERALD),
                    need(Items.LAPIS_LAZULI, 64, "青金石", P_LAPIS),
                    need(Items.GOLD_INGOT, 64, "金锭", P_GOLD)));

    /**
     * 每级固定要花的经济：
     * 7~9 级各 5000（原来 9→10 是 1 万，终点挪到 20 级后这档降回 5 千）；
     * 10 级起逐段涨，19→20 满级 3 万。
     */
    private static int coinCost(int level) {
        return switch (level) {
            case 7, 8, 9 -> 5000;
            case 10, 11 -> 6000;
            case 12, 13 -> 8000;
            case 14, 15 -> 10000;
            case 16, 17 -> 12000;
            case 18 -> 15000;
            case 19 -> 30000;
            default -> 0;
        };
    }

    /** 面板上显示"下一级要什么" */
    public static String nextCostText(ServerPlayer player) {
        return costText(level(player));
    }

    /** 客户端也能调（只读材料表，不碰服务端对象） */
    public static String costText(int level) {
        if (level >= MAX_LEVEL) {
            return "已满级";
        }
        StringBuilder sb = new StringBuilder();
        int coins = coinCost(level);
        if (coins > 0) {
            sb.append("$").append(coins).append(" ");
        }
        for (Need need : COSTS.get(level)) {
            sb.append(need.name).append("×").append(need.count).append(" ");
        }
        return sb.toString().trim();
    }

    /** 升级行囊：材料够的直接扣，缺的部分按「单价 × 手续费」折成钱，一次校验通过后一起扣 */
    public static boolean upgrade(ServerPlayer player) {
        int level = level(player);
        if (level >= MAX_LEVEL) {
            player.displayClientMessage(Component.literal("行囊已经满级了（" + size(level) + " 格）")
                    .withStyle(ChatFormatting.GRAY), true);
            return false;
        }
        loadCosts();
        List<Need> needs = COSTS.get(level);
        int coins = coinCost(level);

        // 1) 先算缺口和折价：缺什么、补多少，都列出来
        StringBuilder gap = new StringBuilder();
        int gapCoins = 0;
        for (Need need : needs) {
            int have = Math.min(count(player, need), need.count);
            int lack = need.count - have;
            if (lack <= 0) {
                continue;
            }
            int pay = (int) Math.ceil(lack * (double) priceOf(need) * costMultiplier());
            gapCoins += pay;
            gap.append(need.name).append("×").append(lack)
                    .append("($").append(pay).append("可补) ");
        }
        int total = coins + gapCoins;
        if (total > 0 && !Wallet.has(player, total)) {
            StringBuilder msg = new StringBuilder("升级还差：");
            if (coins > 0) {
                msg.append("$").append(coins).append(" ");
            }
            msg.append(gap);
            msg.append("· 共需 $").append(total)
                    .append("（现有 $").append(Wallet.get(player)).append("）");
            player.displayClientMessage(Component.literal(msg.toString().trim())
                    .withStyle(ChatFormatting.RED), true);
            return false;
        }

        // 2) 一次扣完：钱 + 你手上已有的那部分材料（缺的那份不再扣材料）
        if (total > 0) {
            Wallet.spend(player, total);
        }
        for (Need need : needs) {
            int have = Math.min(count(player, need), need.count);
            if (have > 0) {
                consumeAmount(player, need, have);
            }
        }
        player.getPersistentData().putInt(TAG_LEVEL, level + 1);
        sync(player);
        int nl = level + 1;
        String extra = nl >= 8 && nl <= 10 ? "（新开 1 个护身黄格）" : "";
        String paid = gapCoins > 0 ? " · 缺料折 $" + gapCoins : "";
        player.displayClientMessage(Component.literal("行囊升级到 " + nl + " 级 · "
                        + size(player) + " 格" + extra + paid)
                .withStyle(ChatFormatting.LIGHT_PURPLE), false);
        return true;
    }

    private static int count(ServerPlayer player, Need need) {
        int n = 0;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (need.ok(stack)) {
                n += stack.getCount();
            }
        }
        return n;
    }

    /** 只扣自己的那一份（缺口那部分已经用钱补了，不再扣材料） */
    private static void consumeAmount(ServerPlayer player, Need need, int amount) {
        int left = amount;
        for (int i = 0; i < player.getInventory().getContainerSize() && left > 0; i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (!need.ok(stack)) {
                continue;
            }
            int take = Math.min(left, stack.getCount());
            stack.shrink(take);
            left -= take;
        }
    }

    // ---------------- 缺料折价（单价 + 手续费，可配置） ----------------

    private static final String COST_FILE = "jiuwei-bag-cost.txt";
    private static final double DEFAULT_MULT = 1.5D;

    private static final String DEFAULT_COST_TEXT = String.join("\n",
            "# 九尾行囊：升级时材料不够，可以花经济补",
            "# 每行「材料名=缺 1 个折多少 $」，改完下次点升级就生效，不用重启",
            "木板=20",
            "铁锭=60",
            "皮革=80",
            "铁片=40",
            "铁粒=1",
            "青金石=30",
            "绿宝石=200",
            "金锭=150",
            "铁块=560",
            "# 缺口加收比例（1.5 = 缺料时贵一半；1.0 = 不加价，最高 5.0）",
            "手续费=1.5",
            "");

    private static volatile java.util.Map<String, Integer> PRICES = null;
    private static volatile double MULT = DEFAULT_MULT;
    private static volatile long PRICE_STAMP = -1L;

    /** 读 config/jiuwei-bag-cost.txt；文件改了才重读，读坏了回落到内置单价 */
    private static void loadCosts() {
        try {
            java.nio.file.Path path = net.minecraftforge.fml.loading.FMLPaths.CONFIGDIR.get()
                    .resolve(COST_FILE);
            if (!java.nio.file.Files.exists(path)) {
                java.nio.file.Files.createDirectories(path.getParent());
                java.nio.file.Files.writeString(path, DEFAULT_COST_TEXT,
                        java.nio.charset.StandardCharsets.UTF_8);
            }
            long stamp = java.nio.file.Files.getLastModifiedTime(path).toMillis();
            if (PRICES != null && stamp == PRICE_STAMP) {
                return;
            }
            java.util.Map<String, Integer> map = new java.util.HashMap<>();
            double mult = DEFAULT_MULT;
            for (String raw : java.nio.file.Files.readAllLines(path,
                    java.nio.charset.StandardCharsets.UTF_8)) {
                String line = raw.trim();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                int eq = line.indexOf('=');
                if (eq <= 0) {
                    continue;
                }
                String key = line.substring(0, eq).trim();
                String val = line.substring(eq + 1).trim();
                if (key.equals("手续费") || key.equalsIgnoreCase("mult")) {
                    try {
                        mult = clampMult(Double.parseDouble(val));
                    } catch (NumberFormatException ignored) {
                        mult = DEFAULT_MULT;
                    }
                    continue;
                }
                try {
                    map.put(key, Math.max(0, Integer.parseInt(val)));
                } catch (NumberFormatException ignored) {
                    // 这一行写坏了就跳过，用内置单价
                }
            }
            PRICES = map;
            MULT = mult;
            PRICE_STAMP = stamp;
        } catch (Throwable t) {
            if (PRICES == null) {
                PRICES = java.util.Map.of();
                MULT = DEFAULT_MULT;
            }
        }
    }

    private static double clampMult(double v) {
        if (Double.isNaN(v)) {
            return DEFAULT_MULT;
        }
        return Math.max(1.0D, Math.min(5.0D, v));
    }

    private static int priceOf(Need need) {
        java.util.Map<String, Integer> map = PRICES;
        if (map != null) {
            Integer v = map.get(need.name);
            if (v != null) {
                return v;
            }
        }
        return need.price;
    }

    private static double costMultiplier() {
        return MULT;
    }
}
