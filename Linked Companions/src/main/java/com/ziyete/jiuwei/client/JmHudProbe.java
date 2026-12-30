package com.ziyete.jiuwei.client;

import net.minecraft.client.Minecraft;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 只读 JourneyMap 的客户端配置，用来做 UI 位置兼容（不写它的文件）。
 *
 * <p>读的是 {@code <gamedir>/journeymap/config/<版本>/journeymap.minimap.config}，
 * 按文件修改时间取最新的一份，每 2 秒最多读一次；读不到就返回 null，调用方退回自己的默认位置。
 * 关心的键：positionX / positionY / sizePercent（小地图，0~1 比例 + 屏宽百分比）、
 * moveEffectIcons / effectTranslateX / effectTranslateY（原版效果栏被它整体平移的量）。
 */
public final class JmHudProbe {

    private static final Pattern P_X = Pattern.compile("\"positionX\"\\s*:\\s*\"?(-?[0-9.]+)");
    private static final Pattern P_Y = Pattern.compile("\"positionY\"\\s*:\\s*\"?(-?[0-9.]+)");
    private static final Pattern P_SIZE = Pattern.compile("\"sizePercent\"\\s*:\\s*\"?([0-9.]+)");
    private static final Pattern P_MOVE_EFF = Pattern.compile("\"moveEffectIcons\"\\s*:\\s*\"?(true|false)");
    private static final Pattern P_EFF_X = Pattern.compile("\"effectTranslateX\"\\s*:\\s*\"?(-?[0-9.]+)");
    private static final Pattern P_EFF_Y = Pattern.compile("\"effectTranslateY\"\\s*:\\s*\"?(-?[0-9.]+)");

    private static long checkedAt = 0L;
    private static Config cached;
    private static long cachedMtime = -1L;

    private JmHudProbe() {}

    /** 小地图 + 效果栏平移量；没装 / 读不到返回 null */
    public static Config read(Minecraft mc) {
        long now = System.currentTimeMillis();
        if (now - checkedAt < 2000L) {
            return cached;
        }
        checkedAt = now;
        try {
            File cfgDir = new File(mc.gameDirectory, "journeymap/config");
            if (!cfgDir.isDirectory()) {
                cached = null;
                return null;
            }
            File best = null;
            long bestTime = -1L;
            File[] subs = cfgDir.listFiles();
            if (subs != null) {
                for (File sub : subs) {
                    File f = new File(sub, "journeymap.minimap.config");
                    if (f.isFile() && f.lastModified() > bestTime) {
                        best = f;
                        bestTime = f.lastModified();
                    }
                }
            }
            if (best == null) {
                cached = null;
                return null;
            }
            if (bestTime == cachedMtime && cached != null) {
                return cached;
            }
            String text = new String(Files.readAllBytes(best.toPath()), StandardCharsets.UTF_8);
            float px = parse(P_X, text, 0.05F);
            float py = parse(P_Y, text, 0.067F);
            float size = parse(P_SIZE, text, 30.0F);
            boolean moveEff = !"false".equals(text(P_MOVE_EFF, text, "false"));
            float effX = parse(P_EFF_X, text, 0.0F);
            float effY = parse(P_EFF_Y, text, 0.0F);
            cachedMtime = bestTime;
            cached = new Config(px, py, size, moveEff, effX, effY);
            return cached;
        } catch (Throwable t) {
            cached = null;
            return null;
        }
    }

    private static float parse(Pattern p, String text, float def) {
        Matcher m = p.matcher(text);
        if (!m.find()) {
            return def;
        }
        try {
            return Float.parseFloat(m.group(1));
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static String text(Pattern p, String text, String def) {
        Matcher m = p.matcher(text);
        return m.find() ? m.group(1) : def;
    }

    public static final class Config {
        /** 小地图左上角：屏宽 / 屏高的 0~1 比例 */
        public final float posX;
        public final float posY;
        /** 小地图边长：屏宽百分比 */
        public final float sizePercent;
        /** 它是否把原版效果图标整体平移了 */
        public final boolean moveEffectIcons;
        public final float effectTranslateX;
        public final float effectTranslateY;

        Config(float posX, float posY, float sizePercent,
               boolean moveEffectIcons, float effectTranslateX, float effectTranslateY) {
            this.posX = posX;
            this.posY = posY;
            this.sizePercent = sizePercent;
            this.moveEffectIcons = moveEffectIcons;
            this.effectTranslateX = effectTranslateX;
            this.effectTranslateY = effectTranslateY;
        }
    }
}
