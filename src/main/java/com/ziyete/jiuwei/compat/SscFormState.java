package com.ziyete.jiuwei.compat;

import net.minecraft.world.entity.player.Player;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * 0.6.76 SSC（幻形者诅咒 · Shape Shifter Curse Forge）当前形态判定。
 *
 * <p>依据（直接读 {@code shape_shifter_curse-1.10.4.0.jar} 的字节码得出，不是猜的）：
 * <ul>
 *   <li>modId = {@code shape_shifter_curse}，必须依赖 GeckoLib</li>
 *   <li>形态存在 Forge capability：{@code ModCapabilities.PLAYER_FORM}
 *       （泛型 {@code Capability<IPlayerFormData>}）</li>
 *   <li>{@code IPlayerFormData#getFormId()} 返回形态字符串</li>
 *   <li>两个"人形"常量：{@code ORIGINAL_BEFORE_ENABLE_FORM = "shape-shifter-curse:original_before_enable"}
 *       （还没启用诅咒）、{@code ORIGINAL_SHIFTER_FORM = "shape-shifter-curse:original_shifter"}
 *       （已链接诅咒但仍在人形）</li>
 *   <li>变身后的 id 形如 {@code shape-shifter-curse:form_ocelot_0 / form_axolotl_0 / form_spider_0}
 *       ……（assets/.../geo/form/ 下的贴图名一一对应）</li>
 * </ul>
 *
 * <p>全部走反射：没装 SSC、或者以后换了包名/换了移植版，都只是返回 false / null，
 * 不会 NoClassDefFoundError，也不会把没变身的人误判成变身。
 */
public final class SscFormState {

    public static final String MODID = "shape_shifter_curse";

    private static final String CAP_HOLDER = "net.onixary.shapeShifterCurseForge.capability.ModCapabilities";
    private static final String FORM_IFACE = "net.onixary.shapeShifterCurseForge.capability.IPlayerFormData";
    private static final String CAP_FIELD = "PLAYER_FORM";

    private static final String ORIGINAL_BEFORE_ENABLE = "shape-shifter-curse:original_before_enable";
    private static final String ORIGINAL_SHIFTER = "shape-shifter-curse:original_shifter";

    private static Boolean installed;
    private static boolean resolved;
    private static Object capability;
    private static Method mFormId;
    private static Method mContentEnabled;

    private SscFormState() {}

    public static boolean installed() {
        if (installed == null) {
            try {
                installed = net.minecraftforge.fml.ModList.get().isLoaded(MODID);
            } catch (Throwable ignored) {
                installed = false;
            }
        }
        return installed;
    }

    private static void resolve() {
        if (resolved) {
            return;
        }
        resolved = true;
        if (!installed()) {
            return;
        }
        try {
            Class<?> holder = Class.forName(CAP_HOLDER);
            Field field = holder.getField(CAP_FIELD);
            capability = field.get(null);
            Class<?> iface = Class.forName(FORM_IFACE);
            mFormId = iface.getMethod("getFormId");
            mContentEnabled = iface.getMethod("isContentEnabled");
        } catch (Throwable ignored) {
            capability = null;
            mFormId = null;
            mContentEnabled = null;
        }
    }

    /** 当前形态 id；取不到（没装 / 没 attach）返回 null */
    public static String formId(Player player) {
        resolve();
        if (capability == null || mFormId == null || player == null) {
            return null;
        }
        try {
            Object data = capabilityOf(player);
            if (data == null) {
                return null;
            }
            Object id = mFormId.invoke(data);
            return id instanceof String s ? s : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 诅咒内容是否已经启用（没启用时恒为 original_before_enable，不算变身） */
    public static boolean contentEnabled(Player player) {
        resolve();
        if (capability == null || mContentEnabled == null || player == null) {
            return false;
        }
        try {
            Object data = capabilityOf(player);
            if (data == null) {
                return false;
            }
            Object v = mContentEnabled.invoke(data);
            return v instanceof Boolean b && b;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * 是否处于"非人形态"。SSC 变身态才让 YSM 走开；人形（含已启用诅咒但仍是原形）不让。
     * 判定取不到一律当 false —— 宁可不藏皮，也不要让没变身的人莫名变透明。
     */
    public static boolean isTransformed(Player player) {
        String id = formId(player);
        if (id == null || id.isEmpty()) {
            return false;
        }
        return !ORIGINAL_BEFORE_ENABLE.equals(id) && !ORIGINAL_SHIFTER.equals(id);
    }

    @SuppressWarnings("unchecked")
    private static Object capabilityOf(Player player) throws Exception {
        Class<?> capType = Class.forName("net.minecraftforge.common.capabilities.Capability");
        Method get = player.getClass().getMethod("getCapability", capType);
        Object optional = get.invoke(player, capability);
        if (optional == null) {
            return null;
        }
        Class<?> lazy = Class.forName("net.minecraftforge.common.util.LazyOptional");
        if (lazy.isInstance(optional)) {
            return lazy.getMethod("orElse", Object.class).invoke(optional, (Object) null);
        }
        if (optional instanceof java.util.Optional<?> o) {
            return o.orElse(null);
        }
        return null;
    }
}
