package com.ziyete.jiuwei.dialogue;

import net.minecraftforge.fml.loading.FMLPaths;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * 九尾"话痨程度"配置：config/jiuwei-chat.properties。
 *
 * 四档：
 *   chatty  话痨   10~30 秒一句（默认）
 *   normal  正常   20~60 秒一句（老版本节奏）
 *   quiet   安静   60~120 秒一句
 *   off     闭嘴   不说闲话（驯服/击杀这类事件台词照常）
 *
 * 游戏里也能当场改：/jiuwei chat chatty|normal|quiet|off
 */
public final class TalkRate {

    private static final Path FILE = FMLPaths.CONFIGDIR.get().resolve("jiuwei-chat.properties");

    public static final String CHATTY = "chatty";
    public static final String NORMAL = "normal";
    public static final String QUIET = "quiet";
    public static final String OFF = "off";

    /** 默认话痨：用户觉得以前太闷了 */
    private static String mode = CHATTY;

    private TalkRate() {}

    public static synchronized void load() {
        try {
            if (!Files.exists(FILE)) {
                save();
                return;
            }
            Properties p = new Properties();
            try (InputStream in = Files.newInputStream(FILE)) {
                p.load(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8));
            }
            mode = normalize(p.getProperty("mode", CHATTY));
        } catch (Exception e) {
            com.mojang.logging.LogUtils.getLogger().warn("[九尾台词] 读取话痨配置失败：{}", e.toString());
        }
    }

    public static synchronized void save() {
        Properties p = new Properties();
        p.setProperty("mode", mode);
        p.setProperty("comment", "chatty / normal / quiet / off");
        try {
            Files.createDirectories(FILE.getParent());
            try (OutputStream out = Files.newOutputStream(FILE)) {
                p.store(new java.io.OutputStreamWriter(out, java.nio.charset.StandardCharsets.UTF_8),
                        "jiuwei chat rate config");
            }
        } catch (Exception e) {
            com.mojang.logging.LogUtils.getLogger().warn("[九尾台词] 保存话痨配置失败：{}", e.toString());
        }
    }

    public static String normalize(String value) {
        if (value == null) {
            return CHATTY;
        }
        String v = value.trim().toLowerCase();
        return switch (v) {
            case "normal", "正常", "1" -> NORMAL;
            case "quiet", "安静", "少", "2" -> QUIET;
            case "off", "关闭", "闭嘴", "0" -> OFF;
            case "chatty", "话痨", "多", "3" -> CHATTY;
            default -> CHATTY;
        };
    }

    public static synchronized void setMode(String value) {
        mode = normalize(value);
        save();
    }

    public static synchronized String getMode() {
        return mode;
    }

    public static boolean speakIdle() {
        return !OFF.equals(mode);
    }

    /** 下一次自动闲聊的冷却 tick（不含事件台词） */
    public static int nextCooldown(net.minecraft.util.RandomSource random) {
        return switch (mode) {
            case NORMAL -> 400 + random.nextInt(800);      // 20~60s
            case QUIET -> 1200 + random.nextInt(1200);     // 60~120s
            case OFF -> 2400 + random.nextInt(1200);       // 基本不说
            default -> 200 + random.nextInt(400);          // 10~30s（话痨）
        };
    }

    public static String describe() {
        return switch (mode) {
            case NORMAL -> "正常（20~60 秒一句）";
            case QUIET -> "安静（60~120 秒一句）";
            case OFF -> "关闭（只留事件台词）";
            default -> "话痨（10~30 秒一句）";
        };
    }
}
