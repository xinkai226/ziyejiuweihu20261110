package com.ziyete.jiuwei.dialogue;

import net.minecraftforge.fml.loading.FMLPaths;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * 台词 AI 接口配置。写在 config/jiuwei-ai.properties，改完不用重启，
 * 用 /jiuwei ai reload 重新读一次即可。
 *
 * 兼容 OpenAI 的 /chat/completions 协议，换成本地 ollama / one-api / 中转站都行。
 */
public final class AiConfig {

    private static final Path FILE = FMLPaths.CONFIGDIR.get().resolve("jiuwei-ai.properties");

    private static boolean enabled = false;
    private static String baseUrl = "https://api.openai.com/v1";
    private static String apiKey = "";
    private static String model = "gpt-4o-mini";
    private static int timeoutSeconds = 8;
    private static double temperature = 0.8D;
    private static String persona =
            "你是 Minecraft 里的一只九尾狐伙伴，和玩家是契约关系，不是主仆。"
            + "语气冷静、务实、克制，像老兵，不调情、不撒娇、不卖萌、不喊主人。"
            + "每次只说一句中文台词，12~30 字，不要解释，不要引号，不要括号动作描写。";

    private AiConfig() {}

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
            enabled = Boolean.parseBoolean(p.getProperty("enabled", "false"));
            baseUrl = p.getProperty("baseUrl", baseUrl);
            apiKey = p.getProperty("apiKey", apiKey);
            model = p.getProperty("model", model);
            timeoutSeconds = Integer.parseInt(p.getProperty("timeoutSeconds", "8"));
            temperature = Double.parseDouble(p.getProperty("temperature", "0.8"));
            persona = p.getProperty("persona", persona);
        } catch (Exception e) {
            org.slf4j.Logger log = com.mojang.logging.LogUtils.getLogger();
            log.warn("[AI台词] 读取配置失败：{}", e.toString());
        }
    }

    public static synchronized void save() {
        Properties p = new Properties();
        p.setProperty("enabled", String.valueOf(enabled));
        p.setProperty("baseUrl", baseUrl == null ? "" : baseUrl);
        p.setProperty("apiKey", apiKey == null ? "" : apiKey);
        p.setProperty("model", model == null ? "" : model);
        p.setProperty("timeoutSeconds", String.valueOf(timeoutSeconds));
        p.setProperty("temperature", String.valueOf(temperature));
        p.setProperty("persona", persona == null ? "" : persona);
        try {
            Files.createDirectories(FILE.getParent());
            try (OutputStream out = Files.newOutputStream(FILE)) {
                p.store(new java.io.OutputStreamWriter(out, java.nio.charset.StandardCharsets.UTF_8),
                        "jiuwei AI dialogue config");
            }
        } catch (Exception e) {
            org.slf4j.Logger log = com.mojang.logging.LogUtils.getLogger();
            log.warn("[AI台词] 保存配置失败：{}", e.toString());
        }
    }

    public static boolean isEnabled() {
        return enabled && apiKey != null && !apiKey.isBlank()
                && baseUrl != null && !baseUrl.isBlank() && model != null && !model.isBlank();
    }

    public static void setEnabled(boolean value) {
        enabled = value;
        save();
    }

    public static String getBaseUrl() {
        return baseUrl;
    }

    public static void setBaseUrl(String value) {
        baseUrl = value;
        save();
    }

    public static String getApiKey() {
        return apiKey;
    }

    public static void setApiKey(String value) {
        apiKey = value;
        save();
    }

    public static String getModel() {
        return model;
    }

    public static void setModel(String value) {
        model = value;
        save();
    }

    public static String getPersona() {
        return persona;
    }

    public static void setPersona(String value) {
        persona = value;
        save();
    }

    public static int getTimeoutSeconds() {
        return Math.max(3, Math.min(30, timeoutSeconds));
    }

    public static double getTemperature() {
        return temperature;
    }

    public static String getFilePath() {
        return FILE.toString();
    }

    /**
     * 面板一次性保存：空字符串表示"这一项不改"，只写一次文件。
     */
    public static synchronized void applyAll(boolean en, String newBase, String newKey,
                                             String newModel, String newPersona) {
        enabled = en;
        if (newBase != null && !newBase.isBlank()) {
            baseUrl = newBase.trim();
        }
        if (newKey != null && !newKey.isBlank()) {
            apiKey = newKey.trim();
        }
        if (newModel != null && !newModel.isBlank()) {
            model = newModel.trim();
        }
        if (newPersona != null && !newPersona.isBlank()) {
            persona = newPersona.trim();
        }
        save();
    }

    /** 给人看的样子：sk-***abcd，不把整串密钥甩到界面上 */
    public static String getKeyMask() {
        String k = apiKey == null ? "" : apiKey;
        if (k.isEmpty()) {
            return "";
        }
        if (k.length() <= 6) {
            return "***";
        }
        return k.substring(0, 3) + "***" + k.substring(k.length() - 4);
    }
}