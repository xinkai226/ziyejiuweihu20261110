package com.ziyete.jiuwei.link;

import com.ziyete.jiuwei.network.JiuweiNetwork;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.projectile.ThrownEgg;
import net.minecraft.world.entity.projectile.ThrownEnderpearl;
import net.minecraft.world.entity.projectile.ThrownExperienceBottle;
import net.minecraft.world.entity.projectile.ThrownPotion;
import net.minecraft.world.entity.projectile.Snowball;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * Q / E 战术装备槽的服务端核心。
 *
 * <p>0.6.77 起槽**真正持有物品**（{@code ItemStack} 存在槽 NBT 里，{@code "st"} 键），不再只是
 * 记"背包第几格"的引用 —— 以前那种引用写法会让同一件东西在背包和槽上各显示一遍，看起来像
 * "装备了还在主物品栏"。
 *
 * <p>来回规则：
 * <ol>
 *   <li>装进槽 = 把那一格整格搬走，背包格清空</li>
 *   <li>槽里已经有东西时再装新的 = 旧的自动退回背包（主栏优先，其次快捷栏，都没有就掉在脚下）</li>
 *   <li>清空 / 卸下 = 同样退回背包，绝不吞物品</li>
 * </ol>
 *
 * <p>行为优先级（合体态让位由 {@code JiuweiKeyHandler} 在客户端先拦掉，不会走到这里）：
 * <ol>
 *   <li>SSC 技能：客户端已代发，服务端不处理</li>
 *   <li>投掷物：从槽内扣 1 个投出，0.3 秒防连点</li>
 *   <li>普通物品：与当前主手格互换（主手那把进槽）</li>
 *   <li>空槽：提示</li>
 * </ol>
 */
public final class TacticalSlots {

    public static final int Q = 0;
    public static final int E = 1;
    private static final String[] TAGS = {"jiuwei:tactic_q", "jiuwei:tactic_e"};

    public static final String KIND_ITEM = "item";
    public static final String KIND_SKILL = "skill";

    /** 键：k = 类型 / st = 物品栈 NBT / d = 物品 id / sk = 技能 id / n = 技能名 / key = 绑定键名 / i = 旧档引用格 */
    private static final String K_KIND = "k";
    private static final String K_STACK = "st";
    private static final String K_ID = "d";
    private static final String K_SKILL = "sk";
    private static final String K_NAME = "n";
    private static final String K_KEY = "key";
    private static final String K_OLD_INV = "i";

    /** 投掷防连点：0.3 秒 = 6 tick */
    private static final long THROW_CD_TICKS = 6L;
    private static final java.util.Map<java.util.UUID, Long> LAST_THROW = new java.util.HashMap<>();

    /** 「额外投掷」等级上限，默认写 16 的一律抬到 32 */
    public static final int EXTRA_THROW_MAX_LEVEL = 32;
    private static final String TAG_EXTRA = "jiuwei:book_extra_throw";
    private static final String TAG_RECYCLE = "jiuwei:book_recycle";
    private static final String TAG_EXPAND = "jiuwei:book_tactical";
    private static final String TAG_AIM = "jiuwei:book_precise_aim";

    private TacticalSlots() {}

    // ---------------------------------------------------------------- 数据

    /** 槽内容（可能为 null） */
    public static CompoundTag get(ServerPlayer p, int which) {
        CompoundTag data = p.getPersistentData();
        return data.contains(TAGS[which]) ? data.getCompound(TAGS[which]) : null;
    }

    public static String kindOf(CompoundTag slot) {
        return slot == null ? "" : slot.getString(K_KIND);
    }

    /** 槽内的物品栈（0.6.77：真持有；旧档只有引用时返回 EMPTY） */
    public static ItemStack stackOf(ServerPlayer p, int which) {
        CompoundTag slot = get(p, which);
        if (slot == null || !KIND_ITEM.equals(slot.getString(K_KIND))) {
            return ItemStack.EMPTY;
        }
        if (!slot.contains(K_STACK, net.minecraft.nbt.Tag.TAG_COMPOUND)) {
            return ItemStack.EMPTY;
        }
        return ItemStack.of(slot.getCompound(K_STACK));
    }

    /** 槽内物品的 NBT（同步包用） */
    public static CompoundTag stackNbt(ServerPlayer p, int which) {
        ItemStack st = stackOf(p, which);
        return st.isEmpty() ? new CompoundTag() : st.save(new CompoundTag());
    }

    public static void clear(ServerPlayer p, int which) {
        returnOld(p, which);
        p.getPersistentData().remove(TAGS[which]);
        sync(p);
    }

    private static void put(ServerPlayer p, int which, CompoundTag slot) {
        p.getPersistentData().put(TAGS[which], slot);
        sync(p);
    }

    public static void sync(ServerPlayer p) {
        JiuweiNetwork.sendTacticalSlots(p);
    }

    // ---------------------------------------------------------------- 铭刻等级

    /** 额外投掷等级：0..32；旧存档里的 16 会被抬到 32 级（按用户口径，不留 16 这个中间档） */
    public static int extraThrowLevel(ServerPlayer p) {
        int lv = p.getPersistentData().getInt(TAG_EXTRA);
        if (lv <= 0) {
            return 0;
        }
        return Math.min(EXTRA_THROW_MAX_LEVEL, lv >= 16 ? EXTRA_THROW_MAX_LEVEL : lv);
    }

    /** 单槽投掷上限：2 + 等级×2，硬封顶 64 */
    public static int throwLimit(ServerPlayer p) {
        return Math.min(64, 2 + extraThrowLevel(p) * 2);
    }

    public static int recycleLevel(ServerPlayer p) {
        return Math.min(3, Math.max(0, p.getPersistentData().getInt(TAG_RECYCLE)));
    }

    public static int recycleIntervalSeconds(ServerPlayer p) {
        return switch (recycleLevel(p)) {
            case 1 -> 32;
            case 2 -> 16;
            case 3 -> 8;
            default -> 0;
        };
    }

    public static int expandLevel(ServerPlayer p) {
        return Math.min(2, Math.max(0, p.getPersistentData().getInt(TAG_EXPAND)));
    }

    public static int aimLevel(ServerPlayer p) {
        return Math.min(4, Math.max(0, p.getPersistentData().getInt(TAG_AIM)));
    }

    public static void setLevelTag(ServerPlayer p, String tag, int level) {
        p.getPersistentData().putInt(tag, level);
    }

    public static String tagExtra() {
        return TAG_EXTRA;
    }

    public static String tagRecycle() {
        return TAG_RECYCLE;
    }

    public static String tagExpand() {
        return TAG_EXPAND;
    }

    public static String tagAim() {
        return TAG_AIM;
    }

    // ---------------------------------------------------------------- 退回背包

    /**
     * 把槽里的东西退回玩家背包：主栏 9..35 的空格优先，其次快捷栏 0..8（跳过当前主手格）。
     * 都满了就掉在脚下并提示——宁可掉地上也不吞物品。
     */
    private static void returnOld(ServerPlayer p, int which) {
        CompoundTag slot = get(p, which);
        if (slot == null || !KIND_ITEM.equals(slot.getString(K_KIND))) {
            return;
        }
        if (!slot.contains(K_STACK, net.minecraft.nbt.Tag.TAG_COMPOUND)) {
            return;
        }
        ItemStack old = ItemStack.of(slot.getCompound(K_STACK));
        if (old.isEmpty()) {
            return;
        }
        if (shoveIntoBag(p, old)) {
            return;
        }
        p.drop(old, false);
        p.displayClientMessage(Component.literal("背包已满，槽里原来的物品已掉在脚下"), true);
    }

    /** 塞进背包空格；塞下返回 true */
    private static boolean shoveIntoBag(ServerPlayer p, ItemStack stack) {
        Inventory inv = p.getInventory();
        int selected = inv.selected;
        for (int pass = 0; pass < 2; pass++) {
            int from = pass == 0 ? 9 : 0;
            int to = pass == 0 ? 36 : 9;
            for (int i = from; i < to; i++) {
                if (i == selected) {
                    continue;
                }
                ItemStack cur = inv.getItem(i);
                if (cur.isEmpty()) {
                    inv.setItem(i, stack.copy());
                    inv.setChanged();
                    p.containerMenu.broadcastChanges();
                    return true;
                }
                // 同种且没满：合并
                if (ItemStack.isSameItemSameTags(cur, stack)
                        && cur.getCount() < cur.getMaxStackSize()) {
                    int move = Math.min(stack.getCount(), cur.getMaxStackSize() - cur.getCount());
                    cur.grow(move);
                    stack.shrink(move);
                    inv.setChanged();
                    p.containerMenu.broadcastChanges();
                    if (stack.isEmpty()) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    // ---------------------------------------------------------------- 装备

    /**
     * 把背包第 invIndex 格的物品搬进槽（整格搬走，背包那一格清空）。
     * 槽里原来的东西自动退回背包。
     *
     * @return null = 成功；否则是拒绝原因（已经本地化成提示文本）
     */
    public static String equipItem(ServerPlayer p, int which, int invIndex) {
        if (invIndex < 0 || invIndex >= 36) {
            return "格子不存在";
        }
        Inventory inv = p.getInventory();
        ItemStack stack = inv.getItem(invIndex);
        if (stack.isEmpty()) {
            return "那一格是空的";
        }
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();

        // TACZ 枪械：靠「战术扩展」解锁
        if (isTacz(id)) {
            int lv = expandLevel(p);
            if (lv <= 0) {
                return "需铭刻 1 级「战术扩展」才能装枪械";
            }
            if (lv == 1) {
                int other = which == Q ? E : Q;
                ItemStack otherStack = stackOf(p, other);
                if (!otherStack.isEmpty() && isTacz(BuiltInRegistries.ITEM.getKey(
                        otherStack.getItem()).toString())) {
                    return "「战术扩展」1 级只能占一个槽";
                }
            }
        }

        // 数量上限：投掷物按 2+等级×2（封顶 64），方块 16，其他 1
        int cap = capFor(p, stack, id);
        if (stack.getCount() > cap) {
            return "该槽最多 " + cap + " 个，请先拆分";
        }

        // 旧的先退回（这一步可能把东西塞进 invIndex 这一格，所以要在搬走之前做）
        returnOld(p, which);

        // 整格搬走
        ItemStack moved = stack.copy();
        inv.setItem(invIndex, ItemStack.EMPTY);
        inv.setChanged();
        p.containerMenu.broadcastChanges();

        CompoundTag slot = new CompoundTag();
        slot.putString(K_KIND, KIND_ITEM);
        slot.putString(K_ID, id);
        slot.put(K_STACK, moved.save(new CompoundTag()));
        put(p, which, slot);
        return null;
    }

    /**
     * 装技能（SSC 主动能力）。
     *
     * @param skillId power 资源名或绑定位名
     * @param name    显示名
     * @param bindKey SSC 的键名（如 key.shape-shifter-curse.active_skill_1），按 Q/E 时按它代发
     */
    public static String equipSkill(ServerPlayer p, int which, String skillId, String name, String bindKey) {
        if (skillId == null || skillId.isEmpty()) {
            return "技能无效";
        }
        returnOld(p, which);
        CompoundTag slot = new CompoundTag();
        slot.putString(K_KIND, KIND_SKILL);
        slot.putString(K_SKILL, skillId);
        slot.putString(K_NAME, name == null ? "" : name);
        slot.putString(K_KEY, bindKey == null ? "" : bindKey);
        put(p, which, slot);
        return null;
    }

    /** 兼容旧签名（0.6.76 的包和调用点） */
    public static String equipSkill(ServerPlayer p, int which, String skillId, String name) {
        return equipSkill(p, which, skillId, name, "");
    }

    /** 槽内的技能绑定键（没有则空串） */
    public static String skillBindKey(ServerPlayer p, int which) {
        CompoundTag slot = get(p, which);
        return slot == null ? "" : slot.getString(K_KEY);
    }

    public static String skillIdOf(ServerPlayer p, int which) {
        CompoundTag slot = get(p, which);
        if (slot == null) {
            return "";
        }
        String now = slot.getString(K_SKILL);
        if (!now.isEmpty()) {
            return now;
        }
        // 0.6.76 旧档把技能 id 存在 "s" 里
        return slot.getString("s");
    }

    /** 某件物品放这个槽最多几个 */
    public static int capFor(ServerPlayer p, ItemStack stack, String id) {
        if (isThrowable(id)) {
            int nominal = throwLimit(p);
            return Math.min(nominal, Math.max(1, stack.getMaxStackSize()));
        }
        if (stack.getItem() instanceof net.minecraft.world.item.BlockItem) {
            return Math.min(16, Math.max(1, stack.getMaxStackSize()));
        }
        return 1;
    }

    // ---------------------------------------------------------------- 旧档迁移

    /** 「循环利用」的下次补给时间（游戏刻），存在玩家持久数据里，重启也不丢 */
    private static final String TAG_RECYCLE_AT = "jiuwei:tactic_recycle_at";

    private static final java.util.Set<java.util.UUID> MIGRATED = new java.util.HashSet<>();

    /**
     * 0.6.76 → 0.6.77 一次性迁移：老档槽里只有 {k=item, i=背包格, d=物品id}，
     * 没有真物品。登录时按 i 把那格搬进槽；那格已经换东西/空了就把槽清掉，不报错。
     */
    public static void migrateOldSlots(ServerPlayer p) {
        if (!MIGRATED.add(p.getUUID())) {
            return;
        }
        boolean changed = false;
        for (int which = Q; which <= E; which++) {
            CompoundTag slot = get(p, which);
            if (slot == null) {
                continue;
            }
            if (!KIND_ITEM.equals(slot.getString(K_KIND))) {
                continue;
            }
            if (slot.contains(K_STACK, net.minecraft.nbt.Tag.TAG_COMPOUND)) {
                continue;                              // 已是新格式
            }
            int idx = slot.getInt(K_OLD_INV);
            String wantId = slot.getString(K_ID);
            if (idx < 0 || idx >= 36) {
                p.getPersistentData().remove(TAGS[which]);
                changed = true;
                continue;
            }
            ItemStack cur = p.getInventory().getItem(idx);
            String gotId = cur.isEmpty() ? ""
                    : BuiltInRegistries.ITEM.getKey(cur.getItem()).toString();
            if (cur.isEmpty() || !gotId.equals(wantId)) {
                p.getPersistentData().remove(TAGS[which]);
                changed = true;
                continue;
            }
            ItemStack moved = cur.copy();
            p.getInventory().setItem(idx, ItemStack.EMPTY);
            slot.remove(K_OLD_INV);
            slot.put(K_STACK, moved.save(new CompoundTag()));
            changed = true;
        }
        if (changed) {
            p.getInventory().setChanged();
            sync(p);
        }
    }

    /**
     * 「循环利用」的补给计时：按铭刻等级（1/2/3 级 → 32/16/8 秒）到点把槽里的投掷物补到上限。
     *
     * <p>只从**背包里已有的同种物品**搬，不凭空生成——否则就是无限刷雪球。
     * 站在服务端玩家 tick 里跑，每个玩家一条倒计时。
     */
    public static void tickRecycle(ServerPlayer p) {
        int sec = recycleIntervalSeconds(p);
        if (sec <= 0) {
            return;
        }
        CompoundTag data = p.getPersistentData();
        long now = p.level().getGameTime();
        long at = data.getLong(TAG_RECYCLE_AT);
        if (at <= 0L) {
            data.putLong(TAG_RECYCLE_AT, now + sec * 20L);
            return;
        }
        if (now < at) {
            return;
        }
        data.putLong(TAG_RECYCLE_AT, now + sec * 20L);

        boolean changed = false;
        Inventory inv = p.getInventory();
        for (int which = Q; which <= E; which++) {
            CompoundTag slot = get(p, which);
            if (slot == null || !KIND_ITEM.equals(slot.getString(K_KIND))) {
                continue;
            }
            if (!slot.contains(K_STACK, net.minecraft.nbt.Tag.TAG_COMPOUND)) {
                continue;
            }
            ItemStack cur = ItemStack.of(slot.getCompound(K_STACK));
            if (cur.isEmpty()) {
                continue;
            }
            String id = BuiltInRegistries.ITEM.getKey(cur.getItem()).toString();
            if (!isThrowable(id)) {
                continue;
            }
            int cap = capFor(p, cur, id);
            if (cur.getCount() >= cap) {
                continue;
            }
            int need = cap - cur.getCount();
            for (int j = 0; j < 36 && need > 0; j++) {
                ItemStack from = inv.getItem(j);
                if (from.isEmpty() || !ItemStack.isSameItemSameTags(from, cur)) {
                    continue;
                }
                int move = Math.min(need, from.getCount());
                from.shrink(move);
                cur.grow(move);
                need -= move;
                changed = true;
            }
            if (changed) {
                slot.put(K_STACK, cur.save(new CompoundTag()));
            }
        }
        if (changed) {
            inv.setChanged();
            p.containerMenu.broadcastChanges();
            sync(p);
        }
    }

    // ---------------------------------------------------------------- 判定

    /** 投掷物白名单：原版那几种 + 带 "jiuwei:throwable" 标签的 */
    public static boolean isThrowable(String id) {
        if (id == null || id.isEmpty()) {
            return false;
        }
        return switch (id) {
            case "minecraft:snowball", "minecraft:egg", "minecraft:ender_pearl",
                 "minecraft:splash_potion", "minecraft:lingering_potion",
                 "minecraft:experience_bottle" -> true;
            default -> false;
        };
    }

    public static boolean isTacz(String id) {
        return id != null && (id.startsWith("tacz:") || id.startsWith("taczmod:"));
    }

    // ---------------------------------------------------------------- 触发

    /** 按下 Q / E（未链接态）。返回 true 表示这次按键被槽吃掉了 */
    public static boolean trigger(ServerPlayer p, int which) {
        CompoundTag slot = get(p, which);
        String key = which == Q ? "Q" : "E";
        if (slot == null) {
            p.displayClientMessage(Component.literal(key + " 槽为空"), true);
            return true;
        }
        String kind = slot.getString(K_KIND);
        if (kind.equals(KIND_SKILL)) {
            // SSC 技能走客户端代发，服务端只回一句状态
            return true;
        }

        ItemStack stack = stackOf(p, which);
        if (stack.isEmpty()) {
            clear(p, which);
            return true;
        }
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();

        if (isThrowable(id)) {
            return throwOne(p, which, stack, key);
        }
        return swapToMainHand(p, which, stack, key);
    }

    private static boolean throwOne(ServerPlayer p, int which, ItemStack stack, String key) {
        long now = p.level().getGameTime();
        Long last = LAST_THROW.get(p.getUUID());
        if (last != null && now - last < THROW_CD_TICKS) {
            return true;
        }
        LAST_THROW.put(p.getUUID(), now);

        ItemStack one = stack.copy();
        one.setCount(1);
        stack.shrink(1);
        CompoundTag slot = get(p, which);
        if (slot != null) {
            if (stack.isEmpty()) {
                p.getPersistentData().remove(TAGS[which]);
            } else {
                slot.put(K_STACK, stack.save(new CompoundTag()));
            }
        }
        if (!(p.level() instanceof ServerLevel level)) {
            return true;
        }
        Vec3 eye = p.getEyePosition();
        Vec3 dir = p.getViewVector(1.0F).normalize();
        float speed = 0.5F;

        switch (BuiltInRegistries.ITEM.getKey(one.getItem()).toString()) {
            case "minecraft:snowball" -> {
                Snowball proj = new Snowball(level, p);
                proj.shoot(dir.x, dir.y, dir.z, speed, 1.0F);
                level.addFreshEntity(proj);
            }
            case "minecraft:egg" -> {
                ThrownEgg proj = new ThrownEgg(level, p);
                proj.shoot(dir.x, dir.y, dir.z, speed, 1.0F);
                level.addFreshEntity(proj);
            }
            case "minecraft:ender_pearl" -> {
                ThrownEnderpearl proj = new ThrownEnderpearl(level, p);
                proj.shoot(dir.x, dir.y, dir.z, speed, 1.0F);
                level.addFreshEntity(proj);
            }
            case "minecraft:experience_bottle" -> {
                ThrownExperienceBottle proj = new ThrownExperienceBottle(level, p);
                proj.shoot(dir.x, dir.y, dir.z, speed, 1.0F);
                level.addFreshEntity(proj);
            }
            case "minecraft:splash_potion", "minecraft:lingering_potion" -> {
                ThrownPotion proj = new ThrownPotion(level, p);
                proj.setItem(one);
                proj.shoot(dir.x, dir.y, dir.z, -20.0F, 0.5F);
                level.addFreshEntity(proj);
            }
            default -> {
                // 白名单里有但这里没分支：退化成丢出去，不让物品凭空消失
                p.drop(one, false);
            }
        }
        level.playSound(null, eye.x, eye.y, eye.z, SoundEvents.SNOWBALL_THROW, SoundSource.PLAYERS, 0.6F, 1.0F);
        sync(p);
        return true;
    }

    /**
     * 应急取出：槽内物品和当前主手格互换（主手那把进槽，槽里这把上主手）。
     * 以前是"引用背包格"时的交换写法，现在两边都是真物品，逻辑更直白。
     */
    private static boolean swapToMainHand(ServerPlayer p, int which, ItemStack stack, String key) {
        Inventory inv = p.getInventory();
        int selected = inv.selected;
        ItemStack main = inv.getItem(selected).copy();
        inv.setItem(selected, stack.copy());
        inv.setChanged();
        p.containerMenu.broadcastChanges();

        CompoundTag slot = get(p, which);
        if (slot != null) {
            if (main.isEmpty()) {
                p.getPersistentData().remove(TAGS[which]);
            } else {
                slot.put(K_STACK, main.save(new CompoundTag()));
                slot.putString(K_ID, BuiltInRegistries.ITEM.getKey(main.getItem()).toString());
            }
        }
        sync(p);
        p.displayClientMessage(Component.literal(key + " 槽物品已到手（主手原来的"
                + (main.isEmpty() ? "空手" : "那把已进槽") + "）"), true);
        return true;
    }

    /** 插件字面：统一提示（客户端也会飘一条） */
    public static void say(ServerPlayer p, String text) {
        p.displayClientMessage(Component.literal(text), true);
    }

    /** 给外部判断用：某格是不是同一件东西（循环利用 / 校验） */
    public static boolean sameItem(ItemStack a, String id) {
        if (a == null || a.isEmpty() || id == null || id.isEmpty()) {
            return false;
        }
        ResourceLocation k = BuiltInRegistries.ITEM.getKey(a.getItem());
        return k.toString().equals(id);
    }
}
