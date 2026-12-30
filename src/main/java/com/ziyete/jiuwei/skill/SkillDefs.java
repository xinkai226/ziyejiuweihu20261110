package com.ziyete.jiuwei.skill;

/**
 * 技能表（纯数据，客户端 HUD / 面板 / 服务端结算共用）。
 *
 * 现在改成「两个小技能槽 + 一个大技能」：
 *   槽 0（Q）/ 槽 1（E）：从技能池里挑，玩家在面板里自由替换；
 *   槽 2（旧 V）已退役，不再使用；
 *   槽 3（X）大技能固定，按形态区分（冰 = 高密度冰锥 / 紫 = 天罚）。
 *
 * variant：0 冰九尾 / 1 紫夜
 */
public final class SkillDefs {

    public static final int SLOT_CHANT = 0;   // 小技能槽 1（Q）
    public static final int SLOT_A = 1;       // 小技能槽 2（E）
    public static final int SLOT_B = 2;       // 已退役，仅保留常量避免旧 NBT 越界
    public static final int SLOT_ULT = 3;     // 大技能（X）
    public static final int SLOTS = 4;

    /** 大招能量：满 100 换 1 次储存 */
    public static final int MAX_ENERGY = 100;

    // ---- 技能池条目 ----
    public static final int SKILL_CHANT = 0;      // 吟唱（两形态通用）
    public static final int SKILL_BLIZZARD = 1;   // 暴风雪（冰，8 格小范围版）
    public static final int SKILL_ICECONE = 2;    // 冰锥（通用，威力按形态走）
    public static final int SKILL_SHOCK = 3;      // 雷击（紫）
    public static final int SKILL_BLIZZARD_AREA = 4;   // 暴风雪 · 区域版（冰，半径 110）
    public static final int SKILL_THUNDERZONE = 5;     // 雷爆区（紫，半径 110）
    // 0.6.18：霜风狼（第三个角色，variant 2）自带池
    public static final int SKILL_BLADE = 6;           // 回旋冰刃（宠物态也能放，8 秒 1 次）
    public static final int SKILL_TAILSMASH = 7;       // 霜刺尾击（跳向目标砸地）
    public static final int POOL_SIZE = 8;

    private SkillDefs() {}

    /** 该形态能装的技能池 */
    public static int[] pool(int variant) {
        return switch (variant) {
            case 1 -> new int[]{SKILL_CHANT, SKILL_ICECONE, SKILL_SHOCK, SKILL_THUNDERZONE};
            case 2 -> new int[]{SKILL_BLADE, SKILL_TAILSMASH, SKILL_ICECONE};
            default -> new int[]{SKILL_CHANT, SKILL_BLIZZARD, SKILL_ICECONE, SKILL_BLIZZARD_AREA};
        };
    }

    public static boolean hasSkill(int variant, int skill) {
        for (int s : pool(variant)) {
            if (s == skill) {
                return true;
            }
        }
        return false;
    }

    /** 默认配装：冰 = 吟唱 + 暴风雪；紫 = 吟唱 + 电击；霜风狼 = 冰刃 + 尾击 */
    public static int[] defaultEquip(int variant) {
        if (variant == 2) {
            return new int[]{SKILL_BLADE, SKILL_TAILSMASH};
        }
        return new int[]{SKILL_CHANT, variant == 1 ? SKILL_SHOCK : SKILL_BLIZZARD};
    }

    /** 技能名 */
    public static String skillName(int variant, int skill) {
        return switch (skill) {
            case SKILL_CHANT -> "吟唱";
            case SKILL_BLIZZARD -> "暴风雪";
            case SKILL_ICECONE -> "冰锥";
            case SKILL_SHOCK -> "雷击";
            case SKILL_BLIZZARD_AREA -> "暴风雪·域";
            case SKILL_THUNDERZONE -> "雷爆区";
            case SKILL_BLADE -> "回旋冰刃";
            case SKILL_TAILSMASH -> "霜刺尾击";
            default -> "未装配";
        };
    }

    /** 技能说明（面板里鼠标悬停看） */
    public static String skillDesc(int variant, int skill) {
        return switch (skill) {
            case SKILL_CHANT -> "原地吟唱，回满血、补 2 格护甲板，并给绑定的九尾补血，同时把 100 格内倒地的同队队友一并拉起来（只救队友；不设复活点，每次充能 35 秒，最多存 2 次，两次之间间隔 5 秒）";
            case SKILL_BLIZZARD -> "向四周放冰块，冻结周围 8 格敌人并造成自身伤害 60%（冷却 15 秒）";
            case SKILL_BLIZZARD_AREA -> "半径 110 格暴风雪，持续 35 秒：圈内每秒 +3 冷冻值（水里 ×2、3 格内热源倒扣），"
                    + "冷冻值 ≥10% 起每 3 秒掉血（10% 起跳，越冷涨得越快，封顶 33%，先扣护甲板）；"
                    + "第 5 秒把圈内敌对玩家护甲值直接冻碎归 0；敌对生物冻住 3 秒后直接死（不满 3 秒改吃 50% 生命）";
            case SKILL_ICECONE -> variant == 1
                    ? "连续发射冰锥，每次造成自身伤害 30% 并附加麻痹（每 1 秒一发，落点 5 格内一起麻痹）"
                    : "连续发射冰锥，每次造成自身伤害 30%（每 0.5 秒一发）";
            case SKILL_SHOCK -> "雷击：准星对准生物落雷，落点 5 格内所有敌人吃 30% 自身伤害并麻痹 10 秒（每次充能 15 秒，最多存 2 次，可连放两次）";
            case SKILL_THUNDERZONE -> "半径 110 格雷爆区，持续 30 秒：每 2 秒最多 1 发落雷，同一目标 5 秒内不重复；"
                    + "落点固定（0.5 秒后劈下，跑开就躲掉）。敌对生物 100% 真伤 + 点燃 4 秒；"
                    + "敌对玩家 20% 真伤（先扣护甲板）+ 点燃 4 秒；友军头顶不落雷，并按同队同维度 110 格内全体 Q/E 补 1 次储存、X 充满补 1 次、冷却清零（自己只充 X）";
            case SKILL_BLADE -> "甩头丢出旋转冰刃（独立实体，去程 20 格），沿途造成 78 点伤害、"
                    + "每 0.25 秒再吃 10 点；飞满 20 格自动原路飞回，回程照样结算沿途伤害，"
                    + "再按一次 Q/E 可提前召回（不会瞬移消失）。宠物态（未链接）不能放，要先按 J 合体，8 秒 1 次";
            case SKILL_TAILSMASH -> "不蓄力：直接朝最近 16 格的敌人跳过去，落地砸出霜刺，"
                    + "落点 4 格内敌人吃 60 点伤害；目标冷冻值 ≥60% 时额外 +85%（合计 111）";
            default -> "";
        };
    }

    /** 储存上限 */
    public static int skillMaxCharges(int variant, int skill) {
        return switch (skill) {
            case SKILL_CHANT -> 2;
            case SKILL_SHOCK -> 2;
            default -> 1;
        };
    }

    /** 回一个储存需要的 tick */
    public static int skillRechargeTicks(int variant, int skill) {
        return switch (skill) {
            case SKILL_CHANT -> 700;                                    // 35 秒
            case SKILL_BLIZZARD, SKILL_SHOCK -> 300;                    // 15 秒
            case SKILL_BLIZZARD_AREA -> 1200;                           // 60 秒
            case SKILL_THUNDERZONE -> 1800;                             // 90 秒
            case SKILL_ICECONE -> variant == 1 ? 20 : 10;               // 1 秒 / 0.5 秒
            case SKILL_BLADE -> 160;                                    // 8 秒（宠物态同一套计时）
            case SKILL_TAILSMASH -> 400;                                // 20 秒
            default -> 0;
        };
    }

    /** 两次释放的最短间隔 */
    public static int skillGapTicks(int variant, int skill) {
        return skill == SKILL_CHANT ? 100 : 0;
    }

    // ---- 0.6.18：技能激活闸（只对用户点名的技能收，别的一律直接装）----
    /** 激活要花的原版经验等级（够数才激活，一次扣干净） */
    public static final int LEARN_COST_LEVEL = 100;
    /** 左键按住多久算激活（tick，40 = 2 秒，服务端自己计） */
    public static final int LEARN_HOLD_TICKS = 40;

    /**
     * 这个技能要不要先长按激活才能装。
     * 口径：只有暴风雪·域 / 雷爆区两个区域技能要，吟唱 / 冰锥 / 暴风雪(8 格) / 雷击都不用。
     */
    public static boolean requiresLearn(int variant, int skill) {
        return skill == SKILL_BLIZZARD_AREA || skill == SKILL_THUNDERZONE;
    }

    // ---- 大技能（槽 3，按形态固定） ----
    public static String ultName(int variant) {
        return switch (variant) {
            case 1 -> "天罚";
            case 2 -> "冰封龙卷";
            default -> "高密度冰锥";
        };
    }

    /** HUD 上写快捷键（槽 0 = Q、槽 1 = E、槽 3 = X） */
    public static String hotkey(int slot) {
        return switch (slot) {
            case SLOT_CHANT -> "Q";
            case SLOT_A -> "E";
            case SLOT_B -> "V";
            default -> "X";
        };
    }
}
