package com.ziyete.jiuwei.client;

/**
 * 客户端缓存的对话 AI 设置（服务端同步下来的），面板打开时直接拿来铺控件。
 * 密钥只存掩码，明文永远不回到客户端。
 */
public final class JiuweiAiState {

    public static boolean keySet = false;
    public static boolean enabled = false;
    public static String baseUrl = "https://api.openai.com/v1";
    public static String model = "gpt-4o-mini";
    public static String persona = "";
    public static String keyMask = "";
    public static int timeout = 8;
    /** 每次服务端同步都 +1，面板靠它判断要不要重铺输入框 */
    public static int version = 0;

    private JiuweiAiState() {}

    public static void apply(boolean keySetIn, boolean enabledIn, String baseUrlIn,
                             String modelIn, String personaIn, String keyMaskIn, int timeoutIn) {
        keySet = keySetIn;
        enabled = enabledIn;
        baseUrl = baseUrlIn == null ? "" : baseUrlIn;
        model = modelIn == null ? "" : modelIn;
        persona = personaIn == null ? "" : personaIn;
        keyMask = keyMaskIn == null ? "" : keyMaskIn;
        timeout = timeoutIn;
        version++;
    }

    /** 密钥一栏的提示：已设置就显示掩码，没有就提示去填 */
    public static String keyHint() {
        if (!keySet) {
            return "未设置 · 必须填";
        }
        return "已设置 " + keyMask + " · 留空不改";
    }
}
