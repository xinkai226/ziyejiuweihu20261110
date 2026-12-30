package com.ziyete.jiuwei.dialogue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * 走外部 AI 接口生成台词（OpenAI 兼容的 /chat/completions）。
 * 全部异步，失败就返回 null，调用方回落到本地台词池，不阻塞服务器线程。
 */
public final class AiDialogue {

    private static final ExecutorService POOL = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "jiuwei-ai-dialogue");
        t.setDaemon(true);
        return t;
    });

    private static volatile HttpClient client;

    private AiDialogue() {}

    private static HttpClient client() {
        HttpClient c = client;
        if (c == null) {
            synchronized (AiDialogue.class) {
                if (client == null) {
                    client = HttpClient.newBuilder()
                            .connectTimeout(Duration.ofSeconds(5))
                            .build();
                }
                c = client;
            }
        }
        return c;
    }

    /**
     * 请求一句台词。callback 一定会在 IO 线程被调用（拿到可用的句子），
     * 失败时不调用，调用方按本地池处理。
     */
    public static void ask(String scene, String samples, Consumer<String> callback) {
        ask(scene, samples, callback, error -> {});
    }

    /**
     * 带失败回调的版本：面板里的"测试接口"要用它把错误原因显示给玩家。
     * 成功走 onLine（IO 线程），失败走 onError（IO 线程，参数是中文原因）。
     */
    public static void ask(String scene, String samples,
                           Consumer<String> onLine, Consumer<String> onError) {
        if (!AiConfig.isEnabled()) {
            onError.accept("还没配好：需要开启、地址、密钥、模型都不为空");
            return;
        }
        final String body = buildBody(scene, samples);
        final String url = completionsUrl();
        POOL.submit(() -> {
            try {
                HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                        .timeout(Duration.ofSeconds(AiConfig.getTimeoutSeconds()))
                        .header("Content-Type", "application/json")
                        .header("Authorization", "Bearer " + AiConfig.getApiKey())
                        .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                        .build();
                HttpResponse<String> resp = client().send(req,
                        HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (resp.statusCode() / 100 != 2) {
                    com.mojang.logging.LogUtils.getLogger().warn(
                            "[AI台词] 接口返回 {}：{}", resp.statusCode(), shorten(resp.body()));
                    onError.accept("接口返回 " + resp.statusCode() + "：" + briefError(resp.body()));
                    return;
                }
                String line = parse(resp.body());
                if (line != null && !line.isBlank()) {
                    onLine.accept(line);
                } else {
                    onError.accept("接口通了，但返回里没有可用的台词");
                }
            } catch (Exception e) {
                com.mojang.logging.LogUtils.getLogger().warn("[AI台词] 请求失败：{}", e.toString());
                onError.accept("请求失败：" + e.getClass().getSimpleName()
                        + (e.getMessage() == null ? "" : " · " + shorten(e.getMessage())));
            }
        });
    }

    private static String completionsUrl() {
        String base = AiConfig.getBaseUrl().trim();
        if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        if (base.endsWith("/chat/completions")) {
            return base;
        }
        return base + "/chat/completions";
    }

    private static String buildBody(String scene, String samples) {
        JsonObject root = new JsonObject();
        root.addProperty("model", AiConfig.getModel());
        root.addProperty("temperature", AiConfig.getTemperature());
        root.addProperty("max_tokens", 80);

        JsonArray messages = new JsonArray();
        JsonObject system = new JsonObject();
        system.addProperty("role", "system");
        system.addProperty("content", AiConfig.getPersona());
        messages.add(system);

        JsonObject user = new JsonObject();
        user.addProperty("role", "user");
        StringBuilder sb = new StringBuilder();
        sb.append("当前场景：").append(scene == null ? "无事发生" : scene);
        if (samples != null && !samples.isBlank()) {
            sb.append("\n语气参考（不要照抄，只学语气）：").append(samples);
        }
        sb.append("\n现在只说一句台词。");
        user.addProperty("content", sb.toString());
        messages.add(user);

        root.add("messages", messages);
        return root.toString();
    }

    private static String parse(String body) {
        try {
            JsonObject root = JsonParser.parseString(body).getAsJsonObject();
            JsonArray choices = root.getAsJsonArray("choices");
            if (choices == null || choices.isEmpty()) {
                return null;
            }
            JsonObject msg = choices.get(0).getAsJsonObject().getAsJsonObject("message");
            if (msg == null || !msg.has("content")) {
                return null;
            }
            String text = msg.get("content").getAsString()
                    .replace("\n", " ")
                    .trim();
            // 去掉模型爱加的各种引号
            text = text.replaceAll("^[\"'“”「」『』]+|[\"'“”「」『』]+$", "").trim();
            if (text.length() > 40) {
                text = text.substring(0, 40);
            }
            return text.isBlank() ? null : text;
        } catch (Exception e) {
            return null;
        }
    }

    private static String shorten(String s) {
        if (s == null) {
            return "";
        }
        return s.length() > 160 ? s.substring(0, 160) + "…" : s;
    }

    /** 从错误响应里抠一句能看懂的话，抠不出来就原样截断 */
    private static String briefError(String body) {
        try {
            JsonObject root = JsonParser.parseString(body).getAsJsonObject();
            if (root.has("error")) {
                JsonObject err = root.getAsJsonObject("error");
                if (err.has("message")) {
                    return shorten(err.get("message").getAsString());
                }
            }
        } catch (Exception ignored) {
            // 不是 JSON 就退回原文
        }
        return shorten(body);
    }
}