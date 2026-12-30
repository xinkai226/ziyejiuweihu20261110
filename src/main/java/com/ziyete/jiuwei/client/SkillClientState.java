package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.skill.SkillDefs;

/** 技能栏的客户端状态（服务端每 0.5 秒推一次，客户端自己按 tick 递减冷却，读秒才顺） */
public final class SkillClientState {

    private static volatile int variant = 0;
    private static volatile int[] cd = new int[SkillDefs.SLOTS];
    private static volatile int[] ch = new int[SkillDefs.SLOTS];
    private static volatile int[] en = new int[SkillDefs.SLOTS];
    private static volatile int[] eq = SkillDefs.defaultEquip(0);
    private static volatile int[] act = new int[0];
    private static volatile boolean hasData = false;

    // 0.6.18：长按激活的结果，面板每帧取一次（-1 = 没有新结果）
    private static volatile int learnSkill = -1;
    private static volatile int learnCode = 0;

    private SkillClientState() {}

    public static void apply(int v, int[] c, int[] h, int[] e, int[] equipped) {
        apply(v, c, h, e, equipped, null);
    }

    public static void apply(int v, int[] c, int[] h, int[] e, int[] equipped, int[] activated) {
        // 0.6.20：variant 现在有三种（0 冰九尾 / 1 紫夜 / 2 霜风狼），别再对 2 取模折回 0
        variant = v < 0 ? 0 : Math.min(v, 2);
        cd = c.clone();
        ch = h.clone();
        en = e.clone();
        eq = equipped != null && equipped.length >= 2 ? equipped.clone() : SkillDefs.defaultEquip(variant);
        act = activated != null ? activated.clone() : new int[0];
        hasData = true;
    }

    /** 每客户端 tick 递减冷却（服务端同步只是校准） */
    public static void tick() {
        int[] c = cd;
        for (int i = 0; i < c.length; i++) {
            if (c[i] > 0) {
                c[i]--;
            }
        }
    }

    public static int variant() {
        return variant;
    }

    public static boolean hasData() {
        return hasData;
    }

    /** slot 0 / 1 上装的是哪个技能池条目 */
    public static int equipped(int slot) {
        if (slot < 0 || slot > 1) {
            return -1;
        }
        int[] e = eq;
        if (e == null || e.length < 2) {
            return SkillDefs.defaultEquip(variant)[Math.max(0, slot)];
        }
        return e[slot];
    }

    /** 0.6.18：这个技能激活了没（不需要激活的技能一律 true） */
    public static boolean isActivated(int skill) {
        if (!SkillDefs.requiresLearn(variant, skill)) {
            return true;
        }
        int[] a = act;
        for (int i = 0; i < a.length; i++) {
            if (a[i] == skill) {
                return true;
            }
        }
        return false;
    }

    public static void applyLearnResult(int skill, int code) {
        learnSkill = skill;
        learnCode = code;
    }

    /** 面板里取一次结果，取到就清掉；返回 -1 表示没有新结果 */
    public static int consumeLearnResult() {
        int s = learnSkill;
        learnSkill = -1;
        return s;
    }

    public static int learnResultCode() {
        return learnCode;
    }

    public static int cd(int slot) {
        return slot >= 0 && slot < cd.length ? cd[slot] : 0;
    }

    public static int charges(int slot) {
        return slot >= 0 && slot < ch.length ? ch[slot] : 0;
    }

    public static int energy(int slot) {
        return slot >= 0 && slot < en.length ? en[slot] : 0;
    }

    public static void clear() {
        hasData = false;
        cd = new int[SkillDefs.SLOTS];
        ch = new int[SkillDefs.SLOTS];
        en = new int[SkillDefs.SLOTS];
        eq = SkillDefs.defaultEquip(0);
        act = new int[0];
    }
}
