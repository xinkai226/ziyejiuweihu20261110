package com.ziyete.jiuwei.client;

import journeymap.api.v2.client.display.Overlay;
import journeymap.api.v2.client.model.TextProperties;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * 旅行地图上"话机 / 撤离点"那行小字的开关。
 *
 * <p>为什么不能用旅行地图设置里的「显示路径点标签」「路径点标签缩放」：那两项管的是**玩家路点**，
 * 我们画的是「图形/标记」（IClientAPI.show + MarkerOverlay），字号和显隐只认 Overlay 自己的
 * TextProperties，所以只能由本模组控制。
 *
 * <p>配置落在 {@code config/jiuwei-map.properties}，也可以用 {@code /jiuwei map ...} 现改现生效。
 */
public final class JiuweiMapLabels {

    public static final int OFF = 0;
    public static final int SHORT = 1;
    public static final int FULL = 2;

    private static final float DEFAULT_SCALE = 0.85f;

    private static int mode = OFF;
    private static float scale = DEFAULT_SCALE;
    /** 所有标记共用一份文字属性，改缩放时直接改它再重画 */
    private static final TextProperties TEXT = new TextProperties();

    static {
        load();
    }

    private JiuweiMapLabels() {}

    public static int mode() {
        return mode;
    }

    public static float scale() {
        return scale;
    }

    public static String modeName() {
        return switch (mode) {
            case OFF -> "不显示";
            case FULL -> "全名（带坐标）";
            default -> "短词";
        };
    }

    public static void setMode(int m) {
        mode = (m == OFF || m == FULL) ? m : SHORT;
        save();
        JourneyMapPhonePlugin.refresh();
    }

    public static void setScale(float s) {
        scale = clamp(s);
        TEXT.setScale(scale);
        save();
        JourneyMapPhonePlugin.refresh();
    }

    public static void reload() {
        load();
        JourneyMapPhonePlugin.refresh();
    }

    /**
     * 给一个地图标记上文字：内容按模式取，字号按配置取。
     *
     * @param shortName 短词（"话机" / "撤离"）
     * @param fullName  全名（带坐标，悬停时也有 title）
     */
    public static void apply(Overlay overlay, String shortName, String fullName) {
        switch (mode) {
            case OFF -> {
                overlay.setLabel("");
                overlay.setTextProperties(TEXT.setOpacity(0.0f));
                return;
            }
            case FULL -> overlay.setLabel(fullName);
            default -> overlay.setLabel(shortName);
        }
        overlay.setTextProperties(TEXT.setOpacity(1.0f));
    }

    private static float clamp(float s) {
        if (Float.isNaN(s)) {
            return DEFAULT_SCALE;
        }
        return Math.max(0.3f, Math.min(3.0f, s));
    }

    private static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve("jiuwei-map.properties");
    }

    private static void load() {
        Path p = file();
        Properties props = new Properties();
        if (Files.exists(p)) {
            try (InputStream in = Files.newInputStream(p)) {
                props.load(in);
            } catch (IOException ignored) {
                // 读不了就用默认，别因为一个配置文件把地图搞崩
            }
        }
        String m = props.getProperty("label.mode", "off").trim().toLowerCase();
        mode = switch (m) {
            case "off", "hide", "none" -> OFF;
            case "full", "long" -> FULL;
            default -> SHORT;
        };
        try {
            scale = clamp(Float.parseFloat(props.getProperty("label.scale", "0.85").trim()));
        } catch (RuntimeException e) {
            scale = DEFAULT_SCALE;
        }
        TEXT.setScale(scale).setFontShadow(true).setBackgroundOpacity(0.0f);
    }

    private static void save() {
        Properties props = new Properties();
        props.setProperty("label.mode", switch (mode) {
            case OFF -> "off";
            case FULL -> "full";
            default -> "short";
        });
        props.setProperty("label.scale", Float.toString(scale));
        try (OutputStream out = Files.newOutputStream(file())) {
            props.store(out, "jiuwei map label: label.mode=off|short|full, label.scale=0.3~3.0");
        } catch (IOException ignored) {
            // 存不下不影响本次会话，下次重启会回到旧值
        }
    }
}
