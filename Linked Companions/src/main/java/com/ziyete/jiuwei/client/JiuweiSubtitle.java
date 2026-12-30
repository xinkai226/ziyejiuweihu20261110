package com.ziyete.jiuwei.client;

/**
 * 台词字幕：不走聊天框，改成屏幕下方一行字幕（名字 + 台词）。
 */
public final class JiuweiSubtitle {

    private static final long HOLD_MS = 5200L;
    private static final long FADE_MS = 900L;

    private static String speaker = "";
    private static String text = "";
    private static int kind = 0;
    private static long shownAt = 0L;
    /** 这一条的停留时长：默认 5.2 秒；剧情台词按字数传 3~5 秒 */
    private static long holdMs = HOLD_MS;

    /** kind：0 = 紫夜（紫），1 = 冰九尾（深蓝），2 = 玩家（浅蓝） */
    public static final int KIND_FOX = 0;
    public static final int KIND_ICE = 1;
    public static final int KIND_PLAYER = 2;
    /** 原版动物（原木色） */
    public static final int KIND_ANIMAL = 3;
    /** 霜风狼：名字色跟冰九尾同一支蓝（0x8FD4FF），台词白色 */
    public static final int KIND_WOLF = 4;

    private JiuweiSubtitle() {}

    public static void show(String name, String line) {
        show(name, line, KIND_FOX);
    }

    public static void show(String name, String line, int speakerKind) {
        show(name, line, speakerKind, 0L);
    }

    /** customHoldMs > 0 时按指定时长停留（剧情台词用），否则回到默认 5.2 秒 */
    public static void show(String name, String line, int speakerKind, long customHoldMs) {
        speaker = name == null ? "" : name;
        text = line == null ? "" : line;
        kind = speakerKind;
        holdMs = customHoldMs > 0L ? customHoldMs : HOLD_MS;
        shownAt = System.currentTimeMillis();
    }

    public static boolean isVisible() {
        return !text.isEmpty() && System.currentTimeMillis() - shownAt < holdMs + FADE_MS;
    }

    /** 0~1 的透明度，最后 900ms 淡出 */
    public static float alpha() {
        long elapsed = System.currentTimeMillis() - shownAt;
        if (elapsed <= holdMs) {
            return 1.0F;
        }
        float k = 1.0F - (float) (elapsed - holdMs) / FADE_MS;
        return Math.max(0.0F, Math.min(1.0F, k));
    }

    public static String getSpeaker() {
        return speaker;
    }

    public static String getText() {
        return text;
    }

    public static int getKind() {
        return kind;
    }

    public static void clear() {
        speaker = "";
        text = "";
        shownAt = 0L;
    }
}
