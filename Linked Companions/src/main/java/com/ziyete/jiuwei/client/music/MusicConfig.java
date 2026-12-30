package com.ziyete.jiuwei.client.music;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * config/jiuwei/music.json
 *
 * 网易云的 appId / privateKey / accessToken 一律留空：谁能改这个文件，谁才用自己的凭据，
 * 永远不写进 jar，也不提交到版本库。
 */
public class MusicConfig {

    public boolean enabled = true;
    /** radio | local | netease */
    public String defaultSource = "radio";
    /** 0-100，独立于游戏音乐音量 */
    public int volume = 60;
    public String localFolder = "config/jiuwei/music";
    /** 面板默认显示在聊天区上方 */
    public boolean panelEnabled = true;
    /** 面板停靠位置：0 左下 · 1 右下 · 2 左上 · 3 右中（默认右中，避开左下角的队友/多人 HUD） */
    public int panelCorner = 3;
    /** 旧配置（左下）一次性迁移到右中的标记；用户之后手动改的角不再被覆盖 */
    public boolean cornerMigrated = true;
    /** 常驻条默认显示 The God 的业力值（Karma）；没装 God 时自动不显示 */
    public Boolean showGodKarma;

    public Netease netease = new Netease();
    public Radio radio = new Radio();

    public static class Netease {
        /** 网页登录 Cookie：唯一的网易云凭据来源，由玩家自己扫码/粘贴 */
        public String cookie = "";
        /** 是否允许走 VIP 直链（需要有效 Cookie） */
        public boolean allowVip = false;
    }

    public static class Radio {
        public String country = "CN";
        public int limit = 20;
        /** 为空时自动在镜像里挑一个能连上的 */
        public String server = "";
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static MusicConfig instance;

    public static Path path() {
        return FMLPaths.CONFIGDIR.get().resolve("jiuwei").resolve("music.json");
    }

    public static synchronized MusicConfig get() {
        if (instance == null) {
            instance = load();
        }
        return instance;
    }

    public static synchronized void reload() {
        instance = load();
    }

    private static MusicConfig load() {
        Path p = path();
        try {
            if (Files.exists(p)) {
                String s = Files.readString(p, StandardCharsets.UTF_8);
                MusicConfig c = GSON.fromJson(s, MusicConfig.class);
                if (c != null) {
                    c.fillDefaults();
                    return c;
                }
            }
        } catch (Exception ignored) {
        }
        MusicConfig c = new MusicConfig();
        c.save();
        return c;
    }

    public void fillDefaults() {
        if (defaultSource == null) defaultSource = "radio";
        if (localFolder == null) localFolder = "config/jiuwei/music";
        if (netease == null) netease = new Netease();
        if (radio == null) radio = new Radio();
        if (radio.limit <= 0) radio.limit = 20;
        if (radio.country == null) radio.country = "CN";
        if (volume < 0) volume = 0;
        if (volume > 100) volume = 100;
        // 老配置（panelCorner=0 左下）第一次加载时迁到右中；之后用户自己改的角不再覆盖
        if (!cornerMigrated) {
            cornerMigrated = true;
            panelCorner = 3;
            save();
        }
        if (panelCorner < 0 || panelCorner > 3) panelCorner = 3;
        // 老配置没有这个字段（Gson 会读成 null），默认开：业力值常驻显示
        if (showGodKarma == null) {
            showGodKarma = Boolean.TRUE;
            save();
        }
    }

    public synchronized void save() {
        try {
            Path p = path();
            Files.createDirectories(p.getParent());
            Files.writeString(p, GSON.toJson(this), StandardCharsets.UTF_8);
        } catch (IOException ignored) {
        }
    }

    public boolean neteaseReady() {
        return netease != null && netease.cookie != null && netease.cookie.trim().length() >= 20;
    }
}
