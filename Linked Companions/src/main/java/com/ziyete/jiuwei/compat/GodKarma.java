package com.ziyete.jiuwei.compat;

import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;

/**
 * 读取 The God（modid {@code god}）的业力值（Karma）。
 *
 * <p>原作者把 Karma 拼成 {@code carma}，存在世界级 SavedData
 * {@code GodModVariables$MapVariables.carma}（0~100，整个世界一条，不按玩家独立）。
 * 该类在客户端有 {@code clientSide} 静态副本，靠 {@code SavedDataSyncMessage} 同步，
 * 所以客户端直接 {@code get(LevelAccessor)} 就能拿到当前值（God 自己的 {@code CarmaOverlay} 也这么做）。
 *
 * <p>全程反射调用：没装 God 时 {@link #present()} 返回 false，调用方直接跳过，不会因为缺类崩溃。
 */
public final class GodKarma {

    private static final String DATA_CLASS = "net.mcreator.god.network.GodModVariables$MapVariables";

    private static boolean resolved;
    private static boolean missing;
    private static java.lang.reflect.Method getMethod;
    private static java.lang.reflect.Field carmaField;

    private GodKarma() {
    }

    private static boolean resolve() {
        if (resolved) {
            return !missing;
        }
        resolved = true;
        try {
            Class<?> c = Class.forName(DATA_CLASS);
            getMethod = c.getMethod("get", net.minecraft.world.level.LevelAccessor.class);
            carmaField = c.getField("carma");
        } catch (Throwable ignored) {
            missing = true;
        }
        return !missing;
    }

    /** The God 是否在这个环境里（类能被加载到） */
    public static boolean present() {
        return resolve();
    }

    /** 是否走了调试值（-Djiuwei.godkarma），dev 没装 God 时用它验证排版 */
    public static boolean debugOverridden() {
        String debug = System.getProperty("jiuwei.godkarma");
        return debug != null && !debug.isBlank();
    }

    /**
     * 当前业力 0~100；模组缺失、还没进世界、或读失败返回 -1。
     *
     * <p>调试用：{@code -Djiuwei.godkarma=62} 会强行返回 62，dev 环境没装 God 时也能验证排版。
     */
    public static double value() {
        String debug = System.getProperty("jiuwei.godkarma");
        if (debug != null && !debug.isBlank()) {
            try {
                return Double.parseDouble(debug.trim());
            } catch (NumberFormatException ignored) {
                // 配错了就当没设，继续走真实读取
            }
        }
        if (!resolve()) {
            return -1.0D;
        }
        Level level = Minecraft.getInstance().level;
        if (level == null) {
            return -1.0D;
        }
        try {
            Object data = getMethod.invoke(null, level);
            if (data == null) {
                return -1.0D;
            }
            return carmaField.getDouble(data);
        } catch (Throwable ignored) {
            return -1.0D;
        }
    }
}
// 部署耗时基准标记：随便改这行注释即可触发一次增量重编
