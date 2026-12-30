package com.ziyete.jiuwei.item;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.lang.reflect.Method;

/**
 * 永恒枪械工坊（tacz）联动 —— 全部走反射，没装 tacz 也照常启动。
 *
 * 做的事：
 * - 读某把枪的"基础弹匣量"（TimelessAPI → CommonGunIndex → GunData.getAmmoAmount）
 * - 把某把枪的当前弹量直接设成目标值（IGun.setCurrentAmmoCount）
 * - 补满：按强化等级扩容后的弹匣量填满
 *
 * 弹匣扩容是"软实现"：tacz 换弹时会把弹量写回基础弹匣量，
 * 所以这里在 tick 里盯着主手，发现刚好等于基础弹匣量（刚换完弹）就补成扩容后的量。
 */
public final class TaczLink {

    private static boolean ready;
    private static boolean available;

    private static Method mGetGunOrNull;
    private static Method mGetCurrentAmmo;
    private static Method mSetCurrentAmmo;
    private static Method mGetGunId;
    private static Method mGetCommonGunIndex;
    private static Method mGetGunData;
    private static Method mGetAmmoAmount;
    private static Method mSetGunId;
    private static Method mGetDummyAmmo;
    private static Method mSetDummyAmmo;
    private static Method mGetMaxDummyAmmo;
    private static Method mSetMaxDummyAmmo;
    private static Method mUseDummyAmmo;
    private static Method mHasMaxDummyAmmo;

    /** GunData.getAmmoId —— 这把枪吃什么弹（如 tacz:9mm） */
    private static Method mGunAmmoId;

    /** 弹药物品：IAmmo.getIAmmoOrNull / IAmmo.getAmmoId */
    private static Method mAmmoOrNull;
    private static Method mAmmoGetId;

    /** 造弹药：AmmoItemBuilder.create()/setId()/setCount()/build() */
    private static Method mAmmoBuilderCreate;
    private static Method mAmmoBuilderSetId;
    private static Method mAmmoBuilderSetCount;
    private static Method mAmmoBuilderBuild;

    /** 弹药索引：CommonAmmoIndex.getStackSize() */
    private static Method mGetCommonAmmoIndex;
    private static Method mAmmoStackSize;

    /** GunData.ammoAmount —— 主弹匣（真正打出去的那个弹匣）的容量字段，mixin 之后保持原值不再改写 */
    private static java.lang.reflect.Field fAmmoAmount;
    /** AttachmentDataUtils.getAmmoCountWithAttachment —— tacz 自己算"含配件实际容量"的入口 */
    private static Method mGetAmmoCountWithAttachment;

    /** 过热：IGun.getHeatAmount / setHeatAmount / isOverheatLocked / setOverheatLocked */
    private static Method mHasHeatData;
    private static Method mGetHeat;
    private static Method mSetHeat;
    private static Method mIsOverheatLocked;
    private static Method mSetOverheatLocked;
    /** GunData.getHeatData() → GunHeatData.getHeatMax() */
    private static Method mGunHeatData;
    private static Method mHeatMax;    /** gunId -> 原始弹匣容量，避免改过之后又按改后的值再乘一次 */
    private static final java.util.Map<String, Integer> ORIGINAL_AMMO = new java.util.HashMap<>();
    /** gunId -> GunData 实例，省得每次反射都走一遍 API */
    private static final java.util.Map<String, Object> GUN_DATA = new java.util.HashMap<>();

    private TaczLink() {}

    private static void init() {
        if (ready) {
            return;
        }
        ready = true;
        try {
            Class<?> igun = Class.forName("com.tacz.guns.api.item.IGun");
            Class<?> api = Class.forName("com.tacz.guns.api.TimelessAPI");
            Class<?> index = Class.forName("com.tacz.guns.resource.index.CommonGunIndex");
            Class<?> gunData = Class.forName("com.tacz.guns.resource.pojo.data.gun.GunData");

            mGetGunOrNull = igun.getMethod("getIGunOrNull", ItemStack.class);
            mGetCurrentAmmo = igun.getMethod("getCurrentAmmoCount", ItemStack.class);
            mSetCurrentAmmo = igun.getMethod("setCurrentAmmoCount", ItemStack.class, int.class);
            mGetGunId = igun.getMethod("getGunId", ItemStack.class);
            mSetGunId = igun.getMethod("setGunId", ItemStack.class, ResourceLocation.class);
            mGetDummyAmmo = igun.getMethod("getDummyAmmoAmount", ItemStack.class);
            mSetDummyAmmo = igun.getMethod("setDummyAmmoAmount", ItemStack.class, int.class);
            mGetMaxDummyAmmo = igun.getMethod("getMaxDummyAmmoAmount", ItemStack.class);

            mGetCommonGunIndex = api.getMethod("getCommonGunIndex", ResourceLocation.class);
            mGetGunData = index.getMethod("getGunData");
            mGetAmmoAmount = gunData.getMethod("getAmmoAmount");
            try {
                fAmmoAmount = gunData.getDeclaredField("ammoAmount");
                fAmmoAmount.setAccessible(true);
            } catch (Throwable ignored) {
                fAmmoAmount = null;
            }
            available = true;

            // 弹药相关（缺哪块就只是那块不可用，不影响上面的弹匣功能）
            try {
                mUseDummyAmmo = igun.getMethod("useDummyAmmo", ItemStack.class);
                mHasMaxDummyAmmo = igun.getMethod("hasMaxDummyAmmo", ItemStack.class);
                mGunAmmoId = gunData.getMethod("getAmmoId");

                Class<?> iammo = Class.forName("com.tacz.guns.api.item.IAmmo");
                mAmmoOrNull = iammo.getMethod("getIAmmoOrNull", ItemStack.class);
                mAmmoGetId = iammo.getMethod("getAmmoId", ItemStack.class);

                Class<?> builder = Class.forName("com.tacz.guns.api.item.builder.AmmoItemBuilder");
                mAmmoBuilderCreate = builder.getMethod("create");
                mAmmoBuilderSetId = builder.getMethod("setId", ResourceLocation.class);
                mAmmoBuilderSetCount = builder.getMethod("setCount", int.class);
                mAmmoBuilderBuild = builder.getMethod("build");

                Class<?> ammoIndex = Class.forName("com.tacz.guns.resource.index.CommonAmmoIndex");
                mGetCommonAmmoIndex = api.getMethod("getCommonAmmoIndex", ResourceLocation.class);
                mAmmoStackSize = ammoIndex.getMethod("getStackSize");

                // "含配件实际容量"：tacz 自己算枪+弹匣的入口，用来回读校验我们缩放后的结果
                Class<?> attachUtils = Class.forName("com.tacz.guns.util.AttachmentDataUtils");
                mGetAmmoCountWithAttachment = attachUtils.getMethod("getAmmoCountWithAttachment",
                        ItemStack.class, gunData);
            } catch (Throwable ignored) {
                // tacz 版本不同/没开弹药系统：留空，走下面的兜底
            }

            // 过热（加特林专用）：缺哪块就那块不可用
            try {
                mHasHeatData = igun.getMethod("hasHeatData", ItemStack.class);
                mGetHeat = igun.getMethod("getHeatAmount", ItemStack.class);
                mSetHeat = igun.getMethod("setHeatAmount", ItemStack.class, float.class);
                mIsOverheatLocked = igun.getMethod("isOverheatLocked", ItemStack.class);
                mSetOverheatLocked = igun.getMethod("setOverheatLocked", ItemStack.class, boolean.class);

                Class<?> heatData = Class.forName("com.tacz.guns.resource.pojo.data.gun.GunHeatData");
                mGunHeatData = gunData.getMethod("getHeatData");
                mHeatMax = heatData.getMethod("getHeatMax");
            } catch (Throwable ignored) {
            }
        } catch (Throwable t) {
            available = false;
        }
    }

    public static boolean available() {
        init();
        return available;
    }

    /** 不是 tacz 枪械就返回 null */
    private static Object gunOf(ItemStack stack) {
        init();
        if (!available || stack == null || stack.isEmpty()) {
            return null;
        }
        try {
            return mGetGunOrNull.invoke(null, stack);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 枪械 ID（不是枪返回 null） */
    public static String gunIdOf(ItemStack stack) {
        Object gun = gunOf(stack);
        if (gun == null) {
            return null;
        }
        try {
            Object id = mGetGunId.invoke(gun, stack);
            return id == null ? null : id.toString();
        } catch (Throwable t) {
            return null;
        }
    }

    /** 枪械的 GunData（配置数据，弹匣容量就存在这里） */
    private static Object gunDataOf(ItemStack stack) {
        String id = gunIdOf(stack);
        if (id == null) {
            return null;
        }
        Object cached = GUN_DATA.get(id);
        if (cached != null) {
            return cached;
        }
        try {
            Object opt = mGetCommonGunIndex.invoke(null, new ResourceLocation(id));
            if (!(opt instanceof java.util.Optional<?> o) || o.isEmpty()) {
                return null;
            }
            Object gunData = mGetGunData.invoke(o.get());
            if (gunData != null) {
                GUN_DATA.put(id, gunData);
            }
            return gunData;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 基础弹匣量（原始值，不受强化影响），读不到返回 -1 */
    public static int baseAmmo(ItemStack stack) {
        String id = gunIdOf(stack);
        if (id == null) {
            return -1;
        }
        Integer cached = ORIGINAL_AMMO.get(id);
        if (cached != null) {
            return cached;
        }
        Object gunData = gunDataOf(stack);
        if (gunData == null) {
            return -1;
        }
        try {
            Object ammo = mGetAmmoAmount.invoke(gunData);
            if (ammo instanceof Integer i) {
                ORIGINAL_AMMO.put(id, i);
                return i;
            }
            return -1;
        } catch (Throwable t) {
            return -1;
        }
    }

    /**
     * 直接把这把枪的主弹匣容量改成 value（写 tacz 的 GunData.ammoAmount）。
     * 是全局同型号共享的配置对象，单人局里等价于"永久扩容"，换弹会填到新容量。
     */
    public static boolean applyCapacity(ItemStack stack, int value) {
        if (fAmmoAmount == null) {
            return false;
        }
        Object gunData = gunDataOf(stack);
        if (gunData == null) {
            return false;
        }
        try {
            fAmmoAmount.setInt(gunData, Math.max(1, value));
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 直接读 tacz 配置里"现在"的弹匣容量（不看缓存，用于自检） */
    public static int liveAmmo(ItemStack stack) {
        Object gunData = gunDataOf(stack);
        if (gunData == null) {
            return -1;
        }
        try {
            Object v = mGetAmmoAmount.invoke(gunData);
            return v instanceof Integer i ? i : -1;
        } catch (Throwable t) {
            return -1;
        }
    }

    /**
     * 读取这把枪当前的实际弹匣容量（失败 -1）。
     *
     * <p>扩容不再改写 GunData：容量由 jiuwei.tacz.mixins.json 里的 TaczAmmoCapacityMixin
     * 在 tacz 自己的计算出口按"这把枪的等级"乘倍率，GunData 永远保持原值，
     * 所以同型号、不同等级的枪不会互相覆盖。
     */
    public static int applyLevelCapacity(ItemStack stack) {
        int cap = capacityFor(stack);
        if (cap > 0) {
            return cap;
        }
        int base = baseAmmo(stack);
        return base > 0 ? base : -1;
    }

    /** tacz 自己算的"含当前配件"的实际容量，用于回读校验；读不到返回 -1 */
    public static int liveAmmoWithAttachment(ItemStack stack) {
        if (mGetAmmoCountWithAttachment == null) {
            return -1;
        }
        Object gunData = gunDataOf(stack);
        if (gunData == null) {
            return -1;
        }
        try {
            Object v = mGetAmmoCountWithAttachment.invoke(null, stack, gunData);
            return v instanceof Integer i ? i : -1;
        } catch (Throwable t) {
            return -1;
        }
    }

    /**
     * 把这份 tacz 配置的弹匣容量对齐到这把枪的强化等级（0 级就是还原原始值）。
     * 客户端也要调：tacz 的 canReload 用的是客户端自己那份 GunData，
     * 只改服务端的话客户端会认为"弹匣还是 18 发、现在 107 发是满的"，于是死活不给换弹。
     */
    public static void syncCapacity(ItemStack stack) {
        if (!available() || stack == null || stack.isEmpty()) {
            return;
        }
        if (baseAmmo(stack) <= 0) {
            return;
        }
        applyLevelCapacity(stack);
    }

    /** 按玩家主手的枪同步一次容量（服务端每 20 tick、客户端每 10 tick 各调一次） */
    public static void syncHeldCapacity(Player player) {
        if (player == null) {
            return;
        }
        syncCapacity(player.getMainHandItem());
    }

    public static int currentAmmo(ItemStack stack) {
        Object gun = gunOf(stack);
        if (gun == null) {
            return -1;
        }
        try {
            Object v = mGetCurrentAmmo.invoke(gun, stack);
            return v instanceof Integer i ? i : -1;
        } catch (Throwable t) {
            return -1;
        }
    }

    public static boolean setAmmo(ItemStack stack, int value) {
        Object gun = gunOf(stack);
        if (gun == null) {
            return false;
        }
        try {
            mSetCurrentAmmo.invoke(gun, stack, Math.max(0, value));
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 给一个空的 tacz 枪械物品写枪械 ID（测试/发放用），返回是否成功 */
    public static boolean setGunId(ItemStack stack, String gunId) {
        Object gun = gunOf(stack);
        if (gun == null) {
            return false;
        }
        try {
            mSetGunId.invoke(gun, stack, new ResourceLocation(gunId));
            return gunId.equals(String.valueOf(mGetGunId.invoke(gun, stack)));
        } catch (Throwable t) {
            return false;
        }
    }

    /** 备用弹（备弹/假弹）当前数量，不支持的枪返回 -1 */
    public static int dummyAmmo(ItemStack stack) {
        Object gun = gunOf(stack);
        if (gun == null) {
            return -1;
        }
        try {
            Object v = mGetDummyAmmo.invoke(gun, stack);
            return v instanceof Integer i ? i : -1;
        } catch (Throwable t) {
            return -1;
        }
    }

    /** 备用弹上限，不支持的枪返回 -1 */
    public static int maxDummyAmmo(ItemStack stack) {
        Object gun = gunOf(stack);
        if (gun == null) {
            return -1;
        }
        try {
            Object v = mGetMaxDummyAmmo.invoke(gun, stack);
            return v instanceof Integer i ? i : -1;
        } catch (Throwable t) {
            return -1;
        }
    }

    /** 这把枪的备用弹是不是存在枪上（而不是消耗背包里的弹药物品） */
    public static boolean usesDummyAmmo(ItemStack stack) {
        Object gun = gunOf(stack);
        if (gun == null || mUseDummyAmmo == null) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(mUseDummyAmmo.invoke(gun, stack));
        } catch (Throwable t) {
            return false;
        }
    }

    /** 这把枪吃哪种弹药（如 tacz:9mm）；读不到返回 null */
    public static String ammoIdOf(ItemStack stack) {
        Object gunData = gunDataOf(stack);
        if (gunData == null || mGunAmmoId == null) {
            return null;
        }
        try {
            Object v = mGunAmmoId.invoke(gunData);
            return v == null ? null : v.toString();
        } catch (Throwable t) {
            return null;
        }
    }

    /** 背包里某种弹药的总数 */
    public static int inventoryAmmoCount(Player player, String ammoId) {
        if (ammoId == null || mAmmoOrNull == null) {
            return 0;
        }
        int total = 0;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.isEmpty()) {
                continue;
            }
            try {
                Object ammo = mAmmoOrNull.invoke(null, stack);
                if (ammo == null) {
                    continue;
                }
                Object id = mAmmoGetId.invoke(ammo, stack);
                if (id != null && ammoId.equals(id.toString())) {
                    total += stack.getCount();
                }
            } catch (Throwable ignored) {
            }
        }
        return total;
    }

    /** 某种弹药的单组上限（读不到按 60） */
    public static int ammoStackSize(String ammoId) {
        if (ammoId != null && mGetCommonAmmoIndex != null && mAmmoStackSize != null) {
            try {
                Object opt = mGetCommonAmmoIndex.invoke(null, new ResourceLocation(ammoId));
                if (opt instanceof java.util.Optional<?> o && o.isPresent()) {
                    Object n = mAmmoStackSize.invoke(o.get());
                    if (n instanceof Integer i && i > 0) {
                        return i;
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return 60;
    }

    /** 造一个弹药物品（tacz 的弹药都是同一个物品 + NBT 记弹药 id） */
    public static ItemStack makeAmmo(String ammoId, int count) {
        if (ammoId == null || count <= 0 || mAmmoBuilderCreate == null) {
            return ItemStack.EMPTY;
        }
        try {
            Object b = mAmmoBuilderCreate.invoke(null);
            b = mAmmoBuilderSetId.invoke(b, new ResourceLocation(ammoId));
            b = mAmmoBuilderSetCount.invoke(b, count);
            Object s = mAmmoBuilderBuild.invoke(b);
            return s instanceof ItemStack is ? is : ItemStack.EMPTY;
        } catch (Throwable t) {
            return ItemStack.EMPTY;
        }
    }

    /** 往背包塞弹药，背包满了掉在脚下 */
    /** 塞 count 发某类弹药进背包（按堆叠上限自动分包），返回实际给出的数量 */
    public static int giveAmmo(Player player, String ammoId, int count) {
        int stackSize = Math.max(1, ammoStackSize(ammoId));
        int left = count;
        int given = 0;
        while (left > 0) {
            int size = Math.min(left, stackSize);
            ItemStack stack = makeAmmo(ammoId, size);
            if (stack.isEmpty()) {
                break;
            }
            if (!player.getInventory().add(stack)) {
                player.drop(stack, false);
            }
            left -= size;
            given += size;
        }
        return given;
    }


    /** 把备用弹设到指定数量 */
    public static boolean setDummyAmmo(ItemStack stack, int value) {
        Object gun = gunOf(stack);
        if (gun == null) {
            return false;
        }
        try {
            mSetDummyAmmo.invoke(gun, stack, Math.max(0, value));
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 设置备用弹上限（写 NBT MaxDummyAmmo）：不抬高上限的话 addDummyAmmo 会被旧上限截断 */
    public static boolean setMaxDummyAmmo(ItemStack stack, int value) {
        Object gun = gunOf(stack);
        if (gun == null) {
            return false;
        }
        try {
            if (mSetMaxDummyAmmo == null) {
                mSetMaxDummyAmmo = gun.getClass().getMethod("setMaxDummyAmmoAmount", ItemStack.class, int.class);
            }
            mSetMaxDummyAmmo.invoke(gun, stack, Math.max(1, value));
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 当前实际弹匣容量（含装上的弹匣，已带强化倍率）；不是枪或读不到返回 -1 */
    public static int capacityFor(ItemStack stack) {
        int live = liveAmmoWithAttachment(stack);
        if (live > 0) {
            return live;
        }
        int base = baseAmmo(stack);
        if (base <= 0) {
            return -1;
        }
        int level = WeaponUpgrade.getLevel(stack);
        return (int) Math.round(base * WeaponUpgrade.magMultiplier(level));
    }

    /**
     * 补给：背包里所有 tacz 枪械
     * - 弹匣填满（按强化扩容后的容量）
     * - 备用弹：直接写到枪的 NBT（DummyAmmo / MaxDummyAmmo），不占背包格子
     *   数值 = 弹匣容量 × (4 + 等级)，下限 96、上限 3000
     * - 写不进去的老枪 / 近战：才退回发放弹药物品
     * 返回补过的枪数量。
     */
    public static int refillAll(Player player) {
        return refillAll(player, null);
    }

    /**
     * 补给备弹：按枪自己的弹匣容量 × (4 + 等级) 算，下限 96、上限 3000。
     * 之前固定 64+9×等级（3 级枪只有 91 发），升级后弹匣变大、消耗变快就不够用了。
     */
    public static int dummySupplyTarget(int level, int magazine) {
        int lv = Math.max(0, Math.min(WeaponUpgrade.MAX_LEVEL, level));
        int base = Math.max(6, magazine);
        long n = (long) base * (4L + lv);
        return (int) Math.max(96, Math.min(n, 3000));
    }

    /** 不知道弹匣容量时按 30 发（步枪常见值）估算 */
    public static int dummySupplyTarget(int level) {
        return dummySupplyTarget(level, 30);
    }

    /** note 不为 null 时把补了什么写进去（给行动栏提示用） */
    public static int refillAll(Player player, StringBuilder note) {
        if (!available()) {
            return 0;
        }
        int n = 0;
        java.util.Set<String> handledAmmo = new java.util.HashSet<>();
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            int base = baseAmmo(stack);
            if (base <= 0) {
                continue;
            }
            boolean touched = false;
            int cap = capacityFor(stack);
            if (cap <= 0) {
                cap = base;
            }
            if (currentAmmo(stack) < cap) {
                touched |= setAmmo(stack, cap);
            }
            if (usesDummyAmmo(stack)) {
                int maxDummy = maxDummyAmmo(stack);
                if (maxDummy > 0 && dummyAmmo(stack) < maxDummy) {
                    touched |= setDummyAmmo(stack, maxDummy);
                }
            }
            // 备用弹一律走枪内虚拟弹（写 NBT 的 DummyAmmo / MaxDummyAmmo），不动背包格子。
            // TACZ 的 useDummyAmmo 判定 = NBT 里有没有 DummyAmmo 这个 int，写进去换弹就只吃备弹。
            int lv = com.ziyete.jiuwei.item.WeaponUpgrade.getLevel(stack);
            int target = dummySupplyTarget(lv, cap);
            boolean dummyOk = setMaxDummyAmmo(stack, target) && setDummyAmmo(stack, target);
            if (dummyOk) {
                if (note != null) {
                    note.append(" · 备弹 ×").append(target);
                }
            }
            // 兜底：每个口径补到"正好一组"物品弹药（换枪 / 转给别人时用），同口径只给一次
            String ammoId = ammoIdOf(stack);
            if (ammoId != null && handledAmmo.add(ammoId)) {
                int group = Math.max(1, ammoStackSize(ammoId));
                int have = inventoryAmmoCount(player, ammoId);
                if (have < group) {
                    giveAmmo(player, ammoId, group - have);
                    touched = true;
                    if (note != null) {
                        note.append(" · ").append(shortAmmoName(ammoId))
                                .append(" 一组(").append(group).append(")");
                    }
                }
            }
            if (touched) {
                n++;
            }
        }
        return n;
    }

    /** tacz:9mm → 9mm，只用于提示 */
    public static String shortAmmoName(String ammoId) {
        int s = ammoId.indexOf(':');
        return s >= 0 ? ammoId.substring(s + 1) : ammoId;
    }

    // ===== 加特林（过热 / 无限子弹）=====

    /** 这把枪是不是加特林（minigun / gatling / m134 都算） */
    public static boolean isMinigun(ItemStack stack) {
        String id = gunIdOf(stack);
        if (id == null) {
            return false;
        }
        String low = id.toLowerCase(java.util.Locale.ROOT);
        return low.contains("minigun") || low.contains("gatling") || low.contains("m134");
    }

    /** 过热上限（没有过热数据的枪返回 -1） */
    public static float heatMaxOf(ItemStack stack) {
        init();
        if (!available || mHasHeatData == null || mGunHeatData == null || mHeatMax == null) {
            return -1.0F;
        }
        try {
            Object gun = gunOf(stack);
            if (gun == null || !Boolean.TRUE.equals(mHasHeatData.invoke(gun, stack))) {
                return -1.0F;
            }
            Object gunData = gunDataOf(stack);
            if (gunData == null) {
                return -1.0F;
            }
            Object heatData = mGunHeatData.invoke(gunData);
            if (heatData == null) {
                return -1.0F;
            }
            Object v = mHeatMax.invoke(heatData);
            return v instanceof Float f ? f : -1.0F;
        } catch (Throwable t) {
            return -1.0F;
        }
    }

    /** 当前过热值（读不到返回 -1） */
    public static float heatOf(ItemStack stack) {
        init();
        if (mGetHeat == null) {
            return -1.0F;
        }
        try {
            Object gun = gunOf(stack);
            if (gun == null) {
                return -1.0F;
            }
            Object v = mGetHeat.invoke(gun, stack);
            return v instanceof Float f ? f : -1.0F;
        } catch (Throwable t) {
            return -1.0F;
        }
    }

    public static boolean setHeat(ItemStack stack, float value) {
        init();
        if (mSetHeat == null) {
            return false;
        }
        try {
            Object gun = gunOf(stack);
            if (gun == null) {
                return false;
            }
            mSetHeat.invoke(gun, stack, Math.max(0.0F, value));
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 解除“过热锁枪”（过热打满后 tacz 会把枪锁住不让开枪） */
    public static boolean unlockOverheat(ItemStack stack) {
        init();
        if (mIsOverheatLocked == null || mSetOverheatLocked == null) {
            return false;
        }
        try {
            Object gun = gunOf(stack);
            if (gun == null) {
                return false;
            }
            if (Boolean.TRUE.equals(mIsOverheatLocked.invoke(gun, stack))) {
                mSetOverheatLocked.invoke(gun, stack, false);
                return true;
            }
            return false;
        } catch (Throwable t) {
            return false;
        }
    }
}
