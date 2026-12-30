package com.ziyete.jiuwei.client;

import net.minecraftforge.fml.loading.FMLPaths;

import java.lang.management.ManagementFactory;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 内存优化（面板「内存」页用），思路照 Mem Reduct 那套来，但只做我们自己有权限做的部分：
 *
 * <ul>
 *   <li>Java 堆：{@code System.gc()} 之后重新读一次 used / max；</li>
 *   <li>进程工作集：Windows 下走 kernel32 的 {@code EmptyWorkingSet}，把已换出的页真正还给系统
 *       （JNA 用反射调，没带 JNA 的环境就跳过，不硬依赖）；</li>
 *   <li>它不做系统"备用内存列表"清理——那个要管理员权限改内核状态，模组里不碰。</li>
 * </ul>
 *
 * <p>自动模式：每 60 秒检查一次，堆占用超过阈值（默认 85%）才动手，避免无脑刷。
 * 开关写在 {@code config/jiuwei-memory.txt}（{@code auto=on/off}、{@code threshold=85}）。
 */
public final class MemoryOptimizer {

    private static final String FILE_NAME = "jiuwei-memory.txt";
    private static final long MIN_GAP_MS = 60_000L;

    private static boolean auto = true;
    private static int threshold = 85;
    private static boolean loaded;
    private static long stamp = -1L;

    private static long lastAt;
    private static String lastReport = "";

    private MemoryOptimizer() {}

    // ---------------------------------------------------------------- 配置

    private static Path cfg() {
        return FMLPaths.CONFIGDIR.get().resolve(FILE_NAME);
    }

    private static void ensureLoaded() {
        try {
            Path p = cfg();
            if (!Files.exists(p)) {
                Files.write(p, ("# 九尾内存优化\n"
                        + "# auto=on/off      进世界后自动清理（默认开）\n"
                        + "# threshold=85     堆占用超过这个百分比才自动清理\n"
                        + "auto=on\n"
                        + "threshold=85\n").getBytes(StandardCharsets.UTF_8));
                loaded = true;
                stamp = Files.getLastModifiedTime(p).toMillis();
                return;
            }
            long now = Files.getLastModifiedTime(p).toMillis();
            if (loaded && now == stamp) {
                return;
            }
            stamp = now;
            boolean a = true;
            int th = 85;
            for (String line : Files.readAllLines(p, StandardCharsets.UTF_8)) {
                String s = line.trim();
                if (s.isEmpty() || s.startsWith("#")) {
                    continue;
                }
                int eq = s.indexOf('=');
                if (eq < 0) {
                    continue;
                }
                String k = s.substring(0, eq).trim().toLowerCase();
                String v = s.substring(eq + 1).trim();
                if (k.equals("auto")) {
                    a = v.equalsIgnoreCase("on") || v.equalsIgnoreCase("true") || v.equals("1");
                } else if (k.equals("threshold")) {
                    try {
                        th = Math.max(40, Math.min(95, Integer.parseInt(v)));
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            auto = a;
            threshold = th;
            loaded = true;
        } catch (Throwable ignored) {
            loaded = true;
        }
    }

    public static boolean autoOn() {
        ensureLoaded();
        return auto;
    }

    public static int threshold() {
        ensureLoaded();
        return threshold;
    }

    public static void setAuto(boolean on) {
        ensureLoaded();
        auto = on;
        try {
            Path p = cfg();
            String text = "# 九尾内存优化\n"
                    + "# auto=on/off      进世界后自动清理（默认开）\n"
                    + "# threshold=85     堆占用超过这个百分比才自动清理\n"
                    + "auto=" + (on ? "on" : "off") + "\n"
                    + "threshold=" + threshold + "\n";
            Files.write(p, text.getBytes(StandardCharsets.UTF_8));
            stamp = Files.getLastModifiedTime(p).toMillis();
        } catch (Throwable ignored) {
        }
    }

    // ---------------------------------------------------------------- 读数

    private static long usedMb() {
        Runtime rt = Runtime.getRuntime();
        return (rt.totalMemory() - rt.freeMemory()) / 1048576L;
    }

    private static long maxMb() {
        return Runtime.getRuntime().maxMemory() / 1048576L;
    }

    /** 系统物理内存可用（拿不到就返回 -1） */
    public static long systemFreeMb() {
        try {
            Object os = ManagementFactory.getOperatingSystemMXBean();
            Method m = os.getClass().getMethod("getFreeMemorySize");
            Object v = m.invoke(os);
            if (v instanceof Long l) {
                return l / 1048576L;
            }
        } catch (Throwable ignored) {
        }
        return -1L;
    }

    public static int heapPercent() {
        long max = maxMb();
        if (max <= 0L) {
            return 0;
        }
        return (int) Math.min(100L, usedMb() * 100L / max);
    }

    /** 一行状态：堆 xx/yy MB（n%）· 系统可用 zz MB */
    public static String statLine() {
        long free = systemFreeMb();
        String sys = free >= 0 ? ("系统可用 " + free + " MB") : "系统可用（读不到）";
        return "堆 " + usedMb() + "/" + maxMb() + " MB（" + heapPercent() + "%）· " + sys;
    }

    public static String lastReport() {
        return lastReport;
    }

    // ---------------------------------------------------------------- 干活

    /**
     * 清理一次：先清堆，再尝试把工作集还给系统。
     *
     * @return 给人看的一句话（含前后对比）
     */
    public static String optimize() {
        long beforeUsed = usedMb();
        long beforeSys = systemFreeMb();
        try {
            System.gc();
            Thread.sleep(30L);
            System.runFinalization();
        } catch (Throwable ignored) {
        }
        boolean trimmed = trimWorkingSet();
        long afterUsed = usedMb();
        long afterSys = systemFreeMb();
        StringBuilder sb = new StringBuilder("堆 ").append(beforeUsed).append(" → ").append(afterUsed).append(" MB");
        if (beforeSys >= 0 && afterSys >= 0) {
            long gained = afterSys - beforeSys;
            sb.append("；系统可用 ").append(beforeSys).append(" → ").append(afterSys).append(" MB")
                    .append(gained > 0 ? ("（+" + gained + "）") : "");
        }
        if (!trimmed) {
            sb.append("；工作集未清（当前环境没有 JNA）");
        }
        lastAt = System.currentTimeMillis();
        lastReport = sb.toString();
        return lastReport;
    }

    /**
     * Windows: kernel32!EmptyWorkingSet(GetCurrentProcess())。
     * 纯反射调 JNA 的 {@code NativeLibrary}/{@code Function}，不用把 JNA 变成编译期依赖。
     */
    private static boolean trimWorkingSet() {
        try {
            Class<?> nlClass = Class.forName("com.sun.jna.NativeLibrary");
            Object lib = nlClass.getMethod("getInstance", String.class).invoke(null, "kernel32");
            Method getFn = lib.getClass().getMethod("getFunction", String.class);

            Object getProc = getFn.invoke(lib, "GetCurrentProcess");
            Method invokeInt = getProc.getClass().getMethod("invokeInt", Object[].class);
            Object handle = invokeInt.invoke(getProc, new Object[]{new Object[0]});

            Object empty = getFn.invoke(lib, "EmptyWorkingSet");
            Object result = invokeInt.invoke(empty, new Object[]{new Object[]{handle}});
            return result instanceof Integer i && i != 0;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 客户端 tick 调：自动模式时按阈值 + 最小间隔清理一次 */
    public static void tick() {
        ensureLoaded();
        if (!auto) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastAt < MIN_GAP_MS) {
            return;
        }
        if (heapPercent() < threshold) {
            return;
        }
        try {
            optimize();
            com.mojang.logging.LogUtils.getLogger().info("[内存优化] 自动：{}", lastReport);
        } catch (Throwable ignored) {
        }
    }
}
