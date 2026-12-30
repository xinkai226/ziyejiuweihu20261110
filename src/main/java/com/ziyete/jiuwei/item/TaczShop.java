package com.ziyete.jiuwei.item;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 商店枪械/配件来源：全部反射 tacz，没装 tacz 就返回 null。
 * 0.3.6 起直接读 tacz 枪包（CommonGunIndex / CommonAttachmentIndex），不再复制主手：
 * 造出来的枪是“白板”，配件槽全空；配件按槽位类型匹配后由我们自己装。
 */
public final class TaczShop {

    /** 配件槽顺序，和 tacz AttachmentType 的枚举顺序一致：SCOPE/MUZZLE/STOCK/GRIP/LASER/EXTENDED_MAG/NONE */
    public static final String[] SLOT_NAMES = {"SCOPE", "MUZZLE", "STOCK", "GRIP", "LASER", "EXTENDED_MAG"};

    private static boolean ready;
    private static boolean ok;
    private static Method mAllGuns;
    private static Method mAllAttachments;
    private static Method mGetCommonGun;
    private static Method mGetCommonAttachment;
    private static Method mGunIndexPojo;
    private static Method mGunIndexData;
    private static Method mPojoName;
    private static Method mPojoType;
    private static Method mGunAllowAttachments;
    private static Method mGunMeleeData;
    private static Method mMeleeDistance;
    private static Method mGunAmmoId;
    private static Method mAttIndexPojo;
    private static Method mAttPojoType;
    private static Method mAttPojoHidden;
    private static Method mGunBuilderCreate;
    private static Method mGunBuilderSetId;
    private static Method mGunBuilderSetCount;
    private static Method mGunBuilderBuild;
    private static Method mAttachBuilderCreate;
    private static Method mAttachBuilderSetId;
    private static Method mAttachBuilderBuild;
    private static Method mGetGunId;
    private static Method mGetGunOrNull;
    /** GunData.getFireModeSet()：枪包里这把枪支持的 firing mode 列表 */
    private static Method mGunFireModeSet;
    /** IGun.getFireMode(ItemStack)：读 NBT 里的 GunFireMode，没有就 UNKNOWN */
    private static Method mGetFireMode;
    /** IGun.setFireMode(ItemStack, FireMode)：把开火模式写进 NBT "GunFireMode" */
    private static Method mSetFireMode;
    private static Method mGetAttachment;
    private static Method mGetAttachmentId;
    private static Method mInstallAttachment;
    private static Method mUnloadAttachment;
    private static Method mAllowAttachment;
    private static Method mAllowAttachmentType;
    private static Class<?> cAttachType;
    private static Object[] attachTypes;
    /** tacz 的空配件 ID（getAttachmentId 在空槽会返回它，不是 null） */
    private static String emptyAttId = "tacz:empty";

    private static final Map<String, String> NAME_CACHE = new HashMap<>();

    private TaczShop() {}

    private static boolean init() {
        if (ready) {
            return ok;
        }
        ready = true;
        try {
            Class<?> api = Class.forName("com.tacz.guns.api.TimelessAPI");
            Class<?> gunIndex = Class.forName("com.tacz.guns.resource.index.CommonGunIndex");
            Class<?> attIndex = Class.forName("com.tacz.guns.resource.index.CommonAttachmentIndex");
            Class<?> gunPojo = Class.forName("com.tacz.guns.resource.pojo.GunIndexPOJO");
            Class<?> attPojo = Class.forName("com.tacz.guns.resource.pojo.AttachmentIndexPOJO");
            Class<?> gunData = Class.forName("com.tacz.guns.resource.pojo.data.gun.GunData");
            Class<?> gunBuilder = Class.forName("com.tacz.guns.api.item.builder.GunItemBuilder");
            Class<?> attachBuilder = Class.forName("com.tacz.guns.api.item.builder.AttachmentItemBuilder");
            Class<?> igun = Class.forName("com.tacz.guns.api.item.IGun");
            Class<?> type = Class.forName("com.tacz.guns.api.item.attachment.AttachmentType");
            cAttachType = type;
            attachTypes = type.getEnumConstants();

            try {
                Class<?> defaults = Class.forName("com.tacz.guns.api.DefaultAssets");
                Object empty = defaults.getField("EMPTY_ATTACHMENT_ID").get(null);
                if (empty instanceof ResourceLocation rl) {
                    emptyAttId = rl.toString();
                }
            } catch (Throwable ignored) {
            }

            mAllGuns = api.getMethod("getAllCommonGunIndex");
            mAllAttachments = api.getMethod("getAllCommonAttachmentIndex");
            mGetCommonGun = api.getMethod("getCommonGunIndex", ResourceLocation.class);
            mGetCommonAttachment = api.getMethod("getCommonAttachmentIndex", ResourceLocation.class);

            mGunIndexPojo = gunIndex.getMethod("getPojo");
            mGunIndexData = gunIndex.getMethod("getGunData");
            mPojoName = gunPojo.getMethod("getName");
            mPojoType = gunPojo.getMethod("getType");
            mGunAllowAttachments = gunData.getMethod("getAllowAttachments");
            mGunFireModeSet = gunData.getMethod("getFireModeSet");
            mGunMeleeData = gunData.getMethod("getMeleeData");
            mGunAmmoId = gunData.getMethod("getAmmoId");
            Class<?> meleeDataCls = Class.forName("com.tacz.guns.resource.pojo.data.gun.GunMeleeData");
            mMeleeDistance = meleeDataCls.getMethod("getDistance");

            mAttIndexPojo = attIndex.getMethod("getPojo");
            mAttPojoType = attPojo.getMethod("getType");
            mAttPojoHidden = attPojo.getMethod("isHidden");

            mGunBuilderCreate = gunBuilder.getMethod("create");
            mGunBuilderSetId = gunBuilder.getMethod("setId", ResourceLocation.class);
            mGunBuilderSetCount = gunBuilder.getMethod("setCount", int.class);
            mGunBuilderBuild = gunBuilder.getMethod("build");
            mAttachBuilderCreate = attachBuilder.getMethod("create");
            mAttachBuilderSetId = attachBuilder.getMethod("setId", ResourceLocation.class);
            mAttachBuilderBuild = attachBuilder.getMethod("build");

            mGetGunId = igun.getMethod("getGunId", ItemStack.class);
            mGetGunOrNull = igun.getMethod("getIGunOrNull", ItemStack.class);
            mSetFireMode = igun.getMethod("setFireMode", ItemStack.class,
                    Class.forName("com.tacz.guns.api.item.gun.FireMode"));
            mGetFireMode = igun.getMethod("getFireMode", ItemStack.class);
            mGetAttachment = igun.getMethod("getAttachment", ItemStack.class, type);
            mGetAttachmentId = igun.getMethod("getAttachmentId", ItemStack.class, type);
            mInstallAttachment = igun.getMethod("installAttachment", ItemStack.class, ItemStack.class);
            mUnloadAttachment = igun.getMethod("unloadAttachment", ItemStack.class, type);
            mAllowAttachment = igun.getMethod("allowAttachment", ItemStack.class, ItemStack.class);
            mAllowAttachmentType = igun.getMethod("allowAttachmentType", ItemStack.class, type);
            ok = true;
        } catch (Throwable t) {
            ok = false;
        }
        return ok;
    }

    public static boolean available() {
        return init();
    }

    // ===== 枪包读取 =====

    /** 枪包里全部枪械 ID（按 ID 排序，保证商店列表顺序稳定） */
    public static List<ResourceLocation> gunIdList() {
        List<ResourceLocation> ids = new ArrayList<>();
        if (!init()) {
            return ids;
        }
        try {
            Object set = mAllGuns.invoke(null);
            if (set instanceof Set<?> entries) {
                for (Object entry : entries) {
                    if (entry instanceof Map.Entry<?, ?> e && e.getKey() instanceof ResourceLocation rl) {
                        ids.add(rl);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        ids.sort(Comparator.comparing(ResourceLocation::toString));
        return ids;
    }

    /** 枪包索引里的名称（多数是翻译键，交给客户端翻） */
    public static String gunNameKey(ResourceLocation id) {
        if (!init()) {
            return id.getPath();
        }
        try {
            Object opt = mGetCommonGun.invoke(null, id);
            Object index = opt instanceof java.util.Optional<?> o ? o.orElse(null) : null;
            if (index == null) {
                return id.getPath();
            }
            Object pojo = mGunIndexPojo.invoke(index);
            Object name = mPojoName.invoke(pojo);
            return name instanceof String s && !s.isBlank() ? s : id.getPath();
        } catch (Throwable ignored) {
            return id.getPath();
        }
    }

    /** 枪包里的 category（pistol / rifle / sniper / melee ...），读不到返回 null */
    public static String gunType(ResourceLocation id) {
        if (!init()) {
            return null;
        }
        try {
            Object opt = mGetCommonGun.invoke(null, id);
            Object index = opt instanceof java.util.Optional<?> o ? o.orElse(null) : null;
            if (index == null) {
                return null;
            }
            Object pojo = mGunIndexPojo.invoke(index);
            Object type = mPojoType.invoke(pojo);
            return type instanceof String s && !s.isBlank() ? s : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 是不是近战类枪（tacz 枪包里 category 标成 melee / knife / blade / sword 的刀剑） */
    public static boolean isMeleeGun(ResourceLocation id) {
        if (!init()) {
            return false;
        }
        String type = gunType(id);
        if (type == null) {
            return false;
        }
        // 注意：所有枪都有“枪托砸/刺刀”的 melee 数据（animation melee_stock / melee_push），
        // 不能拿 meleeData 判断，否则每把枪都会被当成刀
        return type.toLowerCase(java.util.Locale.ROOT).matches("melee|knife|blade|sword|katana|pickaxe|axe|hammer");
    }

    /** 枪包里全部近战类枪（没有就是空表） */
    public static List<ResourceLocation> meleeGunIdList() {
        List<ResourceLocation> out = new ArrayList<>();
        for (ResourceLocation id : gunIdList()) {
            if (isMeleeGun(id)) {
                out.add(id);
            }
        }
        return out;
    }

    /** 随机一把白板近战枪；枪包里没有近战就返回 null */
    public static ItemStack randomMeleeGun() {
        List<ResourceLocation> ids = meleeGunIdList();
        if (ids.isEmpty()) {
            return null;
        }
        return buildGun(ids.get(ThreadLocalRandom.current().nextInt(ids.size())));
    }

    /** 这把枪对应的弹药 ID（枪包数据里的 ammo 字段），读不到返回 null */
    public static ResourceLocation ammoIdOf(ResourceLocation gunId) {
        if (!init()) {
            return null;
        }
        try {
            Object opt = mGetCommonGun.invoke(null, gunId);
            Object index = opt instanceof java.util.Optional<?> o ? o.orElse(null) : null;
            if (index == null) {
                return null;
            }
            Object data = mGunIndexData.invoke(index);
            Object ammo = mGunAmmoId.invoke(data);
            return ammo instanceof ResourceLocation rl ? rl : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 造一叠这把枪的弹药；造不出来返回 null */
    public static ItemStack buildAmmo(ResourceLocation gunId, int count) {
        ResourceLocation ammoId = ammoIdOf(gunId);
        if (ammoId == null) {
            return null;
        }
        net.minecraft.world.item.Item item =
                net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(ammoId);
        if (item == null || item == net.minecraft.world.item.Items.AIR) {
            return null;
        }
        return new ItemStack(item, Math.max(1, count));
    }

    /** 这把枪支持几个配件槽（枪包数据里的 allow_attachments） */
    public static int slotCount(ResourceLocation id) {
        if (!init()) {
            return 0;
        }
        try {
            Object opt = mGetCommonGun.invoke(null, id);
            Object index = opt instanceof java.util.Optional<?> o ? o.orElse(null) : null;
            if (index == null) {
                return 0;
            }
            Object data = mGunIndexData.invoke(index);
            Object list = mGunAllowAttachments.invoke(data);
            return list instanceof List<?> l ? l.size() : 0;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    public static List<ResourceLocation> attachmentIdList() {
        List<ResourceLocation> ids = new ArrayList<>();
        if (!init()) {
            return ids;
        }
        try {
            Object set = mAllAttachments.invoke(null);
            if (set instanceof Set<?> entries) {
                for (Object entry : entries) {
                    if (entry instanceof Map.Entry<?, ?> e && e.getKey() instanceof ResourceLocation rl) {
                        ids.add(rl);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        ids.sort(Comparator.comparing(ResourceLocation::toString));
        return ids;
    }

    public static String attachmentNameKey(ResourceLocation id) {
        if (!init()) {
            return id.getPath();
        }
        try {
            Object opt = mGetCommonAttachment.invoke(null, id);
            Object index = opt instanceof java.util.Optional<?> o ? o.orElse(null) : null;
            if (index == null) {
                return id.getPath();
            }
            Object pojo = mAttIndexPojo.invoke(index);
            Object name = mPojoName.invoke(pojo);
            return name instanceof String s && !s.isBlank() ? s : id.getPath();
        } catch (Throwable ignored) {
            return id.getPath();
        }
    }

    /** 配件槽位名（SCOPE/MUZZLE/...），读不到返回 null */
    public static String attachmentSlot(ResourceLocation id) {
        if (!init()) {
            return null;
        }
        try {
            Object opt = mGetCommonAttachment.invoke(null, id);
            Object index = opt instanceof java.util.Optional<?> o ? o.orElse(null) : null;
            if (index == null) {
                return null;
            }
            Object pojo = mAttIndexPojo.invoke(index);
            Object type = mAttPojoType.invoke(pojo);
            return type instanceof Enum<?> e ? e.name() : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static boolean attachmentHidden(ResourceLocation id) {
        if (!init()) {
            return false;
        }
        try {
            Object opt = mGetCommonAttachment.invoke(null, id);
            Object index = opt instanceof java.util.Optional<?> o ? o.orElse(null) : null;
            if (index == null) {
                return false;
            }
            Object pojo = mAttIndexPojo.invoke(index);
            Object hidden = mAttPojoHidden.invoke(pojo);
            return hidden instanceof Boolean b && b;
        } catch (Throwable ignored) {
            return false;
        }
    }

    // ===== 造枪 =====

    /** 随机一把白板枪；返回 null 表示 tacz 不可用或没有枪 */
    public static ItemStack randomGun() {
        ResourceLocation id = randomGunId();
        return id == null ? null : buildGun(id);
    }

    /** 随机挑一把枪的 ID（枪包为空返回 null） */
    public static ResourceLocation randomGunId() {
        return randomGunId(true);
    }

    /**
     * 随机一把白板枪，但排除加特林（出生 / 死亡重生的保底装备用）。
     * 只排掉加特林，枪池里其他型号不受影响；枪池里只剩加特林时仍然会给一把，避免空手。
     */
    public static ItemStack randomGunNoMinigun() {
        ResourceLocation id = randomGunId(false);
        return id == null ? null : buildGun(id);
    }

    /** 随机挑一把枪的 ID；allowMinigun=false 时排除加特林（minigun / gatling / m134） */
    public static ResourceLocation randomGunId(boolean allowMinigun) {
        List<ResourceLocation> ids = gunIdList();
        if (!allowMinigun) {
            List<ResourceLocation> filtered = new ArrayList<>();
            for (ResourceLocation id : ids) {
                if (!isMinigunId(id)) {
                    filtered.add(id);
                }
            }
            if (!filtered.isEmpty()) {
                ids = filtered;
            }
        }
        if (ids.isEmpty()) {
            return null;
        }
        return ids.get(ThreadLocalRandom.current().nextInt(ids.size()));
    }

    /** 出生 / 死亡重生用的枪池（已排除加特林；只剩加特林时回落到原池） */
    public static List<ResourceLocation> gunIdListNoMinigun() {
        List<ResourceLocation> out = new ArrayList<>();
        for (ResourceLocation id : gunIdList()) {
            if (!isMinigunId(id)) {
                out.add(id);
            }
        }
        return out.isEmpty() ? gunIdList() : out;
    }

    /** 按 ID 判断是不是加特林（minigun / gatling / m134 都算） */
    public static boolean isMinigunId(ResourceLocation id) {
        if (id == null) {
            return false;
        }
        String low = id.getPath().toLowerCase(java.util.Locale.ROOT);
        return low.contains("minigun") || low.contains("gatling") || low.contains("m134");
    }

    /** 按枪包 ID 造一把白板枪：只有枪械 ID，不带任何玩家配件 */
    public static ItemStack buildGun(ResourceLocation id) {
        if (!init()) {
            return null;
        }
        try {
            Object builder = mGunBuilderCreate.invoke(null);
            mGunBuilderSetId.invoke(builder, id);
            mGunBuilderSetCount.invoke(builder, 1);
            ItemStack stack = (ItemStack) mGunBuilderBuild.invoke(builder);
            applyDefaultFireMode(stack, id);
            return stack;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * 老枪补救：手上这把 tacz 枪如果没有开火模式（UNKNOWN），按枪包数据补一个。
     * 每秒扫一次手上两把，修一次就不再改写，开销只有一次 NBT 读。
     */
    public static void ensureFireMode(ItemStack stack) {
        try {
            if (stack == null || stack.isEmpty() || !init()) {
                return;
            }
            Object gun = mGetGunOrNull.invoke(null, stack);
            if (gun == null) {
                return;
            }
            Object mode = mGetFireMode.invoke(gun, stack);
            if (mode instanceof Enum<?> e && !"UNKNOWN".equals(e.name())) {
                return;
            }
            ResourceLocation id = gunIdOf(stack);
            if (id != null) {
                applyDefaultFireMode(stack, id);
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * 给新建出来的枪补上开火模式。
     *
     * tacz 的 IGun.getFireMode 只读 NBT 里的 {@code GunFireMode} 字符串，
     * 没有这个标签就返回 {@code FireMode.UNKNOWN}；而 GunItemBuilder 造出来的
     * 白板枪是没有这个标签的 —— 于是 tacz 的 ShootKey 每次点击都弹
     * "未知开火模式，无法射击"（键 message.tacz.fire_select.fail）。
     *
     * 这里按枪包 data 里 fire_mode 列表的第一项（一般都是 auto，只有半自动的
     * 枪就是 semi）写进去，造的枪拿到手就是正常模式。
     */
    private static void applyDefaultFireMode(ItemStack stack, ResourceLocation id) {
        try {
            if (stack == null || stack.isEmpty()) {
                return;
            }
            Object opt = mGetCommonGun.invoke(null, id);
            Object index = opt instanceof java.util.Optional<?> o ? o.orElse(null) : null;
            if (index == null) {
                return;
            }
            Object data = mGunIndexData.invoke(index);
            Object modes = mGunFireModeSet.invoke(data);
            Object mode = null;
            if (modes instanceof java.util.List<?> list && !list.isEmpty()) {
                mode = list.get(0);
            }
            if (mode == null) {
                mode = Class.forName("com.tacz.guns.api.item.gun.FireMode")
                        .getField("SEMI").get(null);
            }
            Object self = mGetGunOrNull.invoke(null, stack);
            if (self == null) {
                return;
            }
            mSetFireMode.invoke(self, stack, mode);
        } catch (Throwable ignored) {
        }
    }

    /** 玩家手上那把枪的枪械 ID（不是 tacz 枪则 null） */
    public static ResourceLocation gunIdOf(ItemStack stack) {
        if (stack.isEmpty() || !init()) {
            return null;
        }
        try {
            Object gun = mGetGunOrNull.invoke(null, stack);
            if (gun == null) {
                return null;
            }
            Object id = mGetGunId.invoke(gun, stack);
            return id instanceof ResourceLocation rl ? rl : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static ItemStack randomAttachment() {
        List<ResourceLocation> ids = attachmentIdList();
        if (ids.isEmpty()) {
            return null;
        }
        ResourceLocation id = ids.get(ThreadLocalRandom.current().nextInt(ids.size()));
        return buildAttachment(id);
    }

    public static ItemStack buildAttachment(ResourceLocation id) {
        if (!init()) {
            return null;
        }
        try {
            Object builder = mAttachBuilderCreate.invoke(null);
            mAttachBuilderSetId.invoke(builder, id);
            return (ItemStack) mAttachBuilderBuild.invoke(builder);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 某个槽位现在装的是哪个配件（没有则 null） */
    public static String installedIdInSlot(ItemStack gun, String slotName) {
        String[] ids = installedIds(gun);
        for (int i = 0; i < SLOT_NAMES.length; i++) {
            if (SLOT_NAMES[i].equals(slotName)) {
                return ids[i];
            }
        }
        return null;
    }

    /** 背包里有没有这个配件物品；有就返回槽位号，没有返回 -1 */
    public static int findAttachmentSlot(net.minecraft.world.entity.player.Player player, ResourceLocation id) {
        ItemStack template = buildAttachment(id);
        if (template == null || template.isEmpty()) {
            return -1;
        }
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (!stack.isEmpty() && stack.getItem() == template.getItem()) {
                return i;
            }
        }
        return -1;
    }
    /** tacz 用 "tacz:empty" 表示空槽，这里统一折算成“没有” */
    private static boolean isEmptyAttachment(ResourceLocation id) {
        return id.toString().equals(emptyAttId) || "empty".equals(id.getPath());
    }

    /** 取这把枪的 IGun 实例（反射调用实例方法需要真实接收者） */
    private static Object selfOf(ItemStack gun) {
        try {
            return mGetGunOrNull.invoke(null, gun);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Object typeOf(String name) {        if (attachTypes == null) {
            return null;
        }
        for (Object t : attachTypes) {
            if (t instanceof Enum<?> e && e.name().equals(name)) {
                return t;
            }
        }
        return null;
    }

    // ===== 配件槽操作 =====

    /** 当前枪已装的配件 ID，按 SLOT_NAMES 顺序，空槽为 null */
    public static String[] installedIds(ItemStack gun) {
        String[] out = new String[SLOT_NAMES.length];
        if (gun == null || gun.isEmpty() || !init()) {
            return out;
        }
        Object igun = selfOf(gun);
        if (igun == null) {
            return out;
        }
        for (int i = 0; i < SLOT_NAMES.length; i++) {
            Object type = typeOf(SLOT_NAMES[i]);
            if (type == null) {
                continue;
            }
            try {
                Object id = mGetAttachmentId.invoke(igun, gun, type);
                out[i] = id instanceof ResourceLocation rl && !isEmptyAttachment(rl) ? rl.toString() : null;
            } catch (Throwable ignored) {
                out[i] = null;
            }
        }
        return out;
    }

    public static int installedCount(ItemStack gun) {
        int n = 0;
        for (String s : installedIds(gun)) {
            if (s != null) {
                n++;
            }
        }
        return n;
    }

    /** 这把枪能装的全部配件 ID（按槽位 + 名称排序，已过滤掉隐藏件） */
    public static List<ResourceLocation> compatibleAttachments(ItemStack gun) {
        List<ResourceLocation> out = new ArrayList<>();
        if (gun == null || gun.isEmpty() || !init()) {
            return out;
        }
        Object igun = selfOf(gun);
        if (igun == null) {
            return out;
        }
        for (ResourceLocation id : attachmentIdList()) {
            if (attachmentHidden(id)) {
                continue;
            }
            String slot = attachmentSlot(id);
            if (slot == null || typeOf(slot) == null) {
                continue;
            }
            try {
                Object type = typeOf(slot);
                Object allowed = mAllowAttachmentType.invoke(igun, gun, type);
                if (!(allowed instanceof Boolean b) || !b) {
                    continue;
                }
                ItemStack stack = buildAttachment(id);
                if (stack == null) {
                    continue;
                }
                Object ok2 = mAllowAttachment.invoke(igun, gun, stack);
                if (ok2 instanceof Boolean b2 && b2) {
                    out.add(id);
                }
            } catch (Throwable ignored) {
            }
        }
        out.sort(Comparator.comparing((ResourceLocation rl) -> {
            String slot = attachmentSlot(rl);
            int order = 99;
            for (int i = 0; i < SLOT_NAMES.length; i++) {
                if (SLOT_NAMES[i].equals(slot)) {
                    order = i;
                }
            }
            return order;
        }).thenComparing(ResourceLocation::toString));
        return out;
    }

    /** 把配件装到枪上；成功返回 true */
    public static boolean install(ItemStack gun, ResourceLocation attachmentId) {
        if (gun == null || gun.isEmpty() || !init()) {
            return false;
        }
        ItemStack att = buildAttachment(attachmentId);
        if (att == null) {
            return false;
        }
        String slot = attachmentSlot(attachmentId);
        Object type = slot == null ? null : typeOf(slot);
        if (type == null) {
            return false;
        }
        Object igun = selfOf(gun);
        if (igun == null) {
            return false;
        }
        try {
            Object allowed = mAllowAttachment.invoke(igun, gun, att);
            if (!(allowed instanceof Boolean b) || !b) {
                return false;
            }
            mInstallAttachment.invoke(igun, gun, att);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 卸下某个槽，返回被卸下来的配件物品（没有则 null） */
    public static ItemStack uninstall(ItemStack gun, String slotName) {
        if (gun == null || gun.isEmpty() || !init()) {
            return null;
        }
        Object type = typeOf(slotName);
        if (type == null) {
            return null;
        }
        Object igun = selfOf(gun);
        if (igun == null) {
            return null;
        }
        try {
            Object att = mGetAttachment.invoke(igun, gun, type);
            // 必须拷贝：tacz 的 getAttachment 拿到的是枪 NBT 里那份，unload 之后同一份会被清空，
            // 直接把返回值放回背包，玩家就会看到"旧配件被吞了"
            ItemStack stack = att instanceof ItemStack s && !s.isEmpty() ? s.copy() : null;
            mUnloadAttachment.invoke(igun, gun, type);
            return stack;
        } catch (Throwable ignored) {
            return null;
        }
    }
}
