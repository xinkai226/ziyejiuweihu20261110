package com.ziyete.jiuwei.client;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 别人的九尾形态（服务端广播过来的）。
 * 自己的形态仍然走 {@link JiuweiClientState}，这里只存"其他玩家"。
 */
public final class JiuweiFormState {

    private record Form(boolean linked, int variant, int kind) {}

    private static final Map<UUID, Form> FORMS = new HashMap<>();

    private JiuweiFormState() {}

    public static void set(UUID id, boolean linked, int variant) {
        set(id, linked, variant, 0);
    }

    /** kind：0 = 九尾形态，1 = 霜风狼形态 */
    public static void set(UUID id, boolean linked, int variant, int kind) {
        if (linked) {
            FORMS.put(id, new Form(true, variant, Math.max(0, Math.min(1, kind))));
        } else {
            FORMS.remove(id);
        }
    }

    public static boolean isLinked(UUID id) {
        Form f = FORMS.get(id);
        return f != null && f.linked();
    }

    public static int variant(UUID id) {
        Form f = FORMS.get(id);
        return f == null ? 0 : f.variant();
    }

    public static int kind(UUID id) {
        Form f = FORMS.get(id);
        return f == null ? 0 : f.kind();
    }

    /** 退出服务器时清空，避免串到下一个存档 */
    public static void clear() {
        FORMS.clear();
    }
}
