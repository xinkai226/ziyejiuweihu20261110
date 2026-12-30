package com.ziyete.jiuwei.compat;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * SSC（幻形者诅咒）主动技能的按键代发。
 *
 * <p>0.6.81 的实际结论（读 SSC 1.10.4.0 的 FormKeyInputEvents 字节码得到）：
 * SSC 走的是 {@code KeyMapping.isDown()} 的**边沿**——它每 tick 拿键位当前状态和上一 tick 的
 * 状态比，状态由假变真才发 {@code ActivePowerKeyPacket}。所以早期"把 clickCount +1 让
 * consumeClick 成立"的做法对 SSC 完全无效（那次实机一按就是一屏"按不出来"）。
 * 现在改成：直接把命中的键位 {@code setDown(true)}，保持 3 tick 再放回 false，
 * 让 SSC 在这一 tick 自己判定"刚按下"并发包。
 *
 * <p>键位查找也不再依赖 {@code KeyMapping.ALL} 私有表的反射（名字对不上就整条失效），
 * 改为遍历 {@code Minecraft.options.keyMappings} 里**全部已注册键位**（模组键位也在里面）。
 * SSC 的 active_skill_N 键位名可能是 {@code key.shape-shifter-curse.active_skill_N}、
 * {@code shape-shifter-curse.active_skill_N} 或裸 {@code active_skill_N}（各移植版不一致），
 * 所以精确匹配失败后按后缀 / 短名兜底。
 */
public final class SscDispatch {

    private static Boolean installed;

    /** 虚拟按下的键位 -> 还剩几 tick 放回 false */
    private static final Map<KeyMapping, Integer> HOLD = new java.util.LinkedHashMap<>();

    private SscDispatch() {}

    public static boolean installed() {
        if (installed != null) {
            return installed;
        }
        boolean found = !findAll("active_skill_1").isEmpty();
        installed = found;
        return found;
    }

    /** 旧签名兼容（which 0 = Q / active_skill_1，1 = E / active_skill_2） */
    public static boolean press(int which) {
        return pressSkill(which, "");
    }

    /**
     * 按槽内容代发：先按槽里记的键名精确触发，失败再回落 Q→1 / E→2。
     *
     * @param which   0 = Q，1 = E
     * @param bindKey SSC 键名，如 {@code key.shape-shifter-curse.active_skill_3}；空串 = 未知
     */
    public static boolean pressSkill(int which, String bindKey) {
        KeyMapping kb = null;
        String used = "";
        if (bindKey != null && !bindKey.isEmpty()) {
            kb = findByFullName(bindKey);
            if (kb != null) {
                used = bindKey;
            }
        }
        if (kb == null) {
            String suffix = which == 0 ? "active_skill_1" : "active_skill_2";
            kb = findBySuffix(suffix);
            if (kb != null) {
                used = "suffix:" + suffix;
            }
        }
        if (kb == null) {
            debug("找不到按键 bindKey=" + bindKey + " which=" + which);
            return false;
        }
        boolean ok = pressDown(kb);
        debug("代发 " + used + " -> " + ok + " (keyMapping=" + kb.getName() + " bound="
                + kb.getKey().getName() + ")");
        return ok;
    }

    /** 把键位置成"按下"，3 tick 后放回 false（SSC 靠边沿检测发包） */
    private static boolean pressDown(KeyMapping kb) {
        try {
            kb.setDown(true);
        } catch (Throwable t) {
            try {
                Field down = KeyMapping.class.getDeclaredField("isDown");
                down.setAccessible(true);
                down.setBoolean(kb, true);
            } catch (Throwable ignored) {
                return false;
            }
        }
        synchronized (HOLD) {
            HOLD.put(kb, 3);
        }
        return true;
    }

    /** 客户端每 tick 调一次：把虚拟按下的键位放回 false */
    public static void clientTick() {
        synchronized (HOLD) {
            if (HOLD.isEmpty()) {
                return;
            }
            java.util.Iterator<Map.Entry<KeyMapping, Integer>> it = HOLD.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<KeyMapping, Integer> e = it.next();
                int left = e.getValue() - 1;
                if (left <= 0) {
                    try {
                        e.getKey().setDown(false);
                    } catch (Throwable ignored) {
                    }
                    it.remove();
                } else {
                    e.setValue(left);
                }
            }
        }
    }

    private static void debug(String msg) {
        if (Boolean.getBoolean("jiuwei.dbgssc")) {
            com.mojang.logging.LogUtils.getLogger().info("[jiuwei-ssc] " + msg);
        }
    }

    /** 精确匹配：整名 > 后缀 > 短名（拿不到返回 null） */
    private static KeyMapping findByFullName(String bindKey) {
        String want = bindKey.toLowerCase();
        String wantShort = want.startsWith("key.") ? want.substring(4) : want;
        List<KeyMapping> all = allMappings();
        for (KeyMapping kb : all) {
            String name = kb.getName().toLowerCase();
            if (name.equals(want) || name.equals("key." + wantShort) || name.equals(wantShort)
                    || name.endsWith("." + wantShort) || name.contains(wantShort)) {
                return kb;
            }
        }
        // 再松一点：只要短名的最后一段（active_skill_N）对得上就用
        String tail = wantShort.substring(wantShort.lastIndexOf('.') + 1);
        for (KeyMapping kb : all) {
            if (kb.getName().toLowerCase().endsWith(tail)) {
                return kb;
            }
        }
        return null;
    }

    /** 按后缀找（active_skill_1），跳过 scroll / prev / next / wheel 那几个 */
    private static KeyMapping findBySuffix(String suffix) {
        for (KeyMapping kb : findAll(suffix)) {
            return kb;
        }
        return null;
    }

    private static List<KeyMapping> findAll(String suffix) {
        List<KeyMapping> out = new ArrayList<>();
        String want = suffix.toLowerCase();
        for (KeyMapping kb : allMappings()) {
            String name = kb.getName().toLowerCase();
            if (!name.contains(want)) {
                continue;
            }
            if (name.contains("scroll") || name.contains("prev") || name.contains("next")
                    || name.contains("wheel") || name.contains("open_test")) {
                continue;
            }
            out.add(kb);
        }
        return out;
    }

    /** 全部已注册键位：优先 MC 自己的键位表，拿不到再回落反射 KeyMapping.ALL */
    private static List<KeyMapping> allMappings() {
        Minecraft mc = Minecraft.getInstance();
        List<KeyMapping> out = new ArrayList<>();
        try {
            if (mc != null && mc.options != null && mc.options.keyMappings != null) {
                for (KeyMapping kb : mc.options.keyMappings) {
                    if (kb != null) {
                        out.add(kb);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        if (!out.isEmpty()) {
            return out;
        }
        try {
            Field all = KeyMapping.class.getDeclaredField("ALL");
            all.setAccessible(true);
            Object value = all.get(null);
            if (value instanceof Map<?, ?> map) {
                for (Object v : map.values()) {
                    if (v instanceof KeyMapping kb) {
                        out.add(kb);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }
}
