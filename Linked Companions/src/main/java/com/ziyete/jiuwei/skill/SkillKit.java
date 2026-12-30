package com.ziyete.jiuwei.skill;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import com.ziyete.jiuwei.link.LinkState;
import com.ziyete.jiuwei.link.TrueDamage;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * 两套形态的技能结算（全在服务端）。
 *
 * 每个形态 4 个槽：吟唱 / 形态技能A / 冰锥（远程） / 大技能。
 * 数据存玩家 NBT：jiuwei:skillkit { cd:int[], ch:int[], en:int[], last:long[] }
 *
 * 冰九尾：吟唱、暴风雪（周围冻结+60%伤害）、冰锥（0.5 秒连发 30%伤害）、高密度冰锥（准星方向大冰锥爆炸）
 * 紫夜  ：吟唱、电击（准星麻痹伤害）、冰锥（1 秒一发 30%伤害+麻痹）、天罚（雷电秒杀）
 */
public final class SkillKit {

    private static final String TAG = "jiuwei:skillkit";
    private static final String K_CD = "cd";
    private static final String K_CH = "ch";
    private static final String K_EN = "en";
    private static final String K_LAST = "last";
    private static final String K_EQUIP = "equip";
    private static final String K_VARIANT = "jiuwei:variant_cache";

    private SkillKit() {}

    /** 形态：0 冰 / 1 紫 / 2 霜风狼（先看上场的是不是霜风狼，再看有没有链接霜风狼，最后看九尾） */
    public static int variantOf(ServerPlayer player) {
        if (com.ziyete.jiuwei.link.Companions.isWolf(player)) {
            return 2;
        }
        if (com.ziyete.jiuwei.link.FrostwolfLink.isLinked(player)) {
            return 2;
        }
        JiuweiFoxEntity fox = LinkState.findBoundAnywhere(player);
        if (fox != null) {
            player.getPersistentData().putInt(K_VARIANT, fox.getVariant());
            return Math.floorMod(fox.getVariant(), 2);
        }
        return Math.floorMod(player.getPersistentData().getInt(K_VARIANT), 2);
    }

    private static CompoundTag data(ServerPlayer player) {
        CompoundTag root = player.getPersistentData();
        return root.contains(TAG) ? root.getCompound(TAG) : new CompoundTag();
    }

    private static void save(ServerPlayer player, CompoundTag s) {
        player.getPersistentData().put(TAG, s);
    }

    /** 自身攻击伤害（"对敌人造成自身伤害的 30%" 就按这个算） */
    public static float attackDamage(ServerPlayer player) {
        return (float) player.getAttributeValue(Attributes.ATTACK_DAMAGE);
    }

    /** 两个小技能槽当前装的是哪两个技能（以 NBT 为准，没有就用形态默认） */
    public static int[] equipOf(CompoundTag s, int variant) {
        int[] e = s.contains(K_EQUIP) ? s.getIntArray(K_EQUIP) : new int[0];
        if (e.length < 2) {
            return SkillDefs.defaultEquip(variant);
        }
        int[] fixed = new int[2];
        for (int i = 0; i < 2; i++) {
            fixed[i] = SkillDefs.hasSkill(variant, e[i])
                    ? e[i]
                    : SkillDefs.defaultEquip(variant)[i];
        }
        // 两个槽不能装同一个技能
        if (fixed[0] == fixed[1]) {
            int[] def = SkillDefs.defaultEquip(variant);
            fixed[1] = def[0] == fixed[0] ? def[1] : def[0];
        }
        return fixed;
    }

    public static int[] equip(ServerPlayer player) {
        return equipOf(data(player), variantOf(player));
    }

    /**
     * 面板里换技能：把 skillId 装到 slot（0 = Q / 1 = E）。
     * 校验形态池、不能和另一个槽重复；成功后立刻同步给客户端。
     */
    public static boolean setSlot(ServerPlayer player, int slot, int skillId) {
        if (player == null || slot < 0 || slot > 1) {
            return false;
        }
        int variant = variantOf(player);
        if (!SkillDefs.hasSkill(variant, skillId)) {
            player.displayClientMessage(Component.literal("这个技能在" + variantName(variant) + "形态里不能用")
                    .withStyle(ChatFormatting.GRAY), true);
            return false;
        }
        CompoundTag s = data(player);
        int[] eq = equipOf(s, variant);
        // 0.6.18：区域技能（暴风雪·域 / 雷爆区）没激活不许装，激活在技能页长按 2 秒
        if (SkillDefs.requiresLearn(variant, skillId) && !SkillLearn.isActivated(player, skillId)) {
            player.displayClientMessage(Component.literal("「" + SkillDefs.skillName(variant, skillId)
                            + "」还没激活：在技能页左键按住 2 秒，花 "
                            + SkillDefs.LEARN_COST_LEVEL + " 级经验激活后才能装")
                    .withStyle(ChatFormatting.GRAY), true);
            return false;
        }
        int other = slot == 0 ? eq[1] : eq[0];
        if (other == skillId) {
            player.displayClientMessage(Component.literal(SkillDefs.skillName(variant, skillId)
                    + " 已经装到另一个槽了，两个槽不能重复").withStyle(ChatFormatting.GRAY), true);
            return false;
        }
        eq[slot] = skillId;
        s.putIntArray(K_EQUIP, eq);
        // 换装后把这个槽的冷却和储存按新技能重置
        int[] ch = arr(s, K_CH);
        int[] cd = arr(s, K_CD);
        ch[slot] = SkillDefs.skillMaxCharges(variant, skillId);
        cd[slot] = 0;
        s.putIntArray(K_CH, ch);
        s.putIntArray(K_CD, cd);
        save(player, s);
        player.displayClientMessage(Component.literal("已装配："
                + (slot == 0 ? "Q" : "E") + " = " + SkillDefs.skillName(variant, skillId))
                .withStyle(ChatFormatting.AQUA), true);
        sendState(player, variant, cd, ch, arr(s, K_EN), eq);
        return true;
    }

    private static String variantName(int variant) {
        return switch (variant) {
            case 1 -> "紫夜";
            case 2 -> "霜风狼";
            default -> "冰九尾";
        };
    }

    /** 技能每 tick 驱动：两个小技能槽回储存、大招攒能量 */
    public static void tick(ServerPlayer player) {
        CompoundTag s = data(player);
        int variant = variantOf(player);
        int[] eq = equipOf(s, variant);
        int[] cd = arr(s, K_CD);
        int[] ch = arr(s, K_CH);
        int[] en = arr(s, K_EN);
        boolean dirty = false;
        // 第一次拿到这套技能：从 0 开始（不再开局全满），靠时间 / 击杀 / 指令充能
        if (!s.contains(K_CH)) {
            ch[SkillDefs.SLOT_CHANT] = 0;
            ch[SkillDefs.SLOT_A] = 0;
            ch[SkillDefs.SLOT_ULT] = 0;
            ch[SkillDefs.SLOT_B] = 0;
            s.putIntArray(K_CH, ch);
            dirty = true;
        }
        // 两个小技能槽：参数按当前装的技能走（换装后上限变化也跟着修正）
        for (int slot = 0; slot < 2; slot++) {
            int skill = eq[slot];
            int max = SkillDefs.skillMaxCharges(variant, skill);
            if (ch[slot] > max) {
                ch[slot] = max;
                dirty = true;
            }
            if (ch[slot] < max) {
                if (cd[slot] <= 0) {
                    cd[slot] = SkillDefs.skillRechargeTicks(variant, skill);
                    dirty = true;
                }
                cd[slot]--;
                if (cd[slot] <= 0) {
                    ch[slot] = Math.min(max, ch[slot] + 1);
                    cd[slot] = 0;
                    dirty = true;
                }
            } else {
                cd[slot] = 0;
            }
        }
        // 大技能（槽 3）：能量 +1/秒，满 100 换一次储存（最多 2）
        int ultMax = 2;
        if (en[SkillDefs.SLOT_ULT] > SkillDefs.MAX_ENERGY) {
            en[SkillDefs.SLOT_ULT] = SkillDefs.MAX_ENERGY;
            dirty = true;
        }
        if (player.tickCount % 20 == 0 && ch[SkillDefs.SLOT_ULT] < ultMax) {
            en[SkillDefs.SLOT_ULT] = Math.min(SkillDefs.MAX_ENERGY, en[SkillDefs.SLOT_ULT] + 1);
            dirty = true;
        }
        if (en[SkillDefs.SLOT_ULT] >= SkillDefs.MAX_ENERGY && ch[SkillDefs.SLOT_ULT] < ultMax) {
            en[SkillDefs.SLOT_ULT] -= SkillDefs.MAX_ENERGY;
            ch[SkillDefs.SLOT_ULT] = ch[SkillDefs.SLOT_ULT] + 1;
            dirty = true;
        }
        // 退役的第三槽
        cd[SkillDefs.SLOT_B] = 0;
        if (ch[SkillDefs.SLOT_B] != 0) {
            ch[SkillDefs.SLOT_B] = 0;
            dirty = true;
        }
        if (dirty) {
            s.putIntArray(K_CD, cd);
            s.putIntArray(K_CH, ch);
            s.putIntArray(K_EN, en);
            save(player, s);
        }
        if (player.tickCount % 10 == 0) {
            sendState(player, variant, cd, ch, en, eq);
        }
    }

    private static void sendState(ServerPlayer player, int variant, int[] cd, int[] ch, int[] en, int[] eq) {
        com.ziyete.jiuwei.network.JiuweiNetwork.sendSkillState(player, variant, cd, ch, en, eq);
    }

    /** 0.6.18：按当前 NBT 原样再推一次（激活 / 收回 / 换回默认之后用） */
    public static void resend(ServerPlayer player) {
        if (player == null) {
            return;
        }
        CompoundTag s = data(player);
        int variant = variantOf(player);
        sendState(player, variant, arr(s, K_CD), arr(s, K_CH), arr(s, K_EN), equipOf(s, variant));
    }

    /** 0.6.18：把某个槽悄悄换回形态默认技能（不弹“已装配”，给旧存档兜底用） */
    public static void forceDefaultSlot(ServerPlayer player, int slot) {
        if (player == null || slot < 0 || slot > 1) {
            return;
        }
        int variant = variantOf(player);
        CompoundTag s = data(player);
        int[] eq = equipOf(s, variant);
        eq[slot] = SkillDefs.defaultEquip(variant)[slot];
        s.putIntArray(K_EQUIP, eq);
        int[] ch = arr(s, K_CH);
        int[] cd = arr(s, K_CD);
        ch[slot] = SkillDefs.skillMaxCharges(variant, eq[slot]);
        cd[slot] = 0;
        s.putIntArray(K_CH, ch);
        s.putIntArray(K_CD, cd);
        save(player, s);
        sendState(player, variant, cd, ch, arr(s, K_EN), eq);
    }

    /**
     * 指令充能：slot = -1 全部补满；0 / 1 只补那个小技能槽；3 只补大招（能量满 + 储存 2）。
     * 返回给玩家看的提示文本，失败返回 null。
     */
    public static String recharge(ServerPlayer player, int slot) {
        if (player == null) {
            return null;
        }
        CompoundTag s = data(player);
        int variant = variantOf(player);
        int[] eq = equipOf(s, variant);
        int[] ch = arr(s, K_CH);
        int[] cd = arr(s, K_CD);
        int[] en = arr(s, K_EN);
        StringBuilder what = new StringBuilder();
        if (slot < 0 || slot == 0 || slot == 1) {
            for (int i = 0; i < 2; i++) {
                if (slot >= 0 && slot != i) {
                    continue;
                }
                int max = SkillDefs.skillMaxCharges(variant, eq[i]);
                ch[i] = max;
                cd[i] = 0;
                what.append(i == 0 ? "Q" : "E").append("=")
                        .append(SkillDefs.skillName(variant, eq[i])).append(" ");
            }
        }
        if (slot < 0 || slot == SkillDefs.SLOT_ULT) {
            en[SkillDefs.SLOT_ULT] = SkillDefs.MAX_ENERGY;
            ch[SkillDefs.SLOT_ULT] = 2;
            what.append("X=").append(SkillDefs.ultName(variant)).append(" 能量满");
        }
        s.putIntArray(K_CH, ch);
        s.putIntArray(K_CD, cd);
        s.putIntArray(K_EN, en);
        save(player, s);
        sendState(player, variant, cd, ch, en, eq);
        return what.toString().trim();
    }

    private static int[] arr(CompoundTag s, String key) {
        int[] a = s.getIntArray(key);
        if (a.length < SkillDefs.SLOTS) {
            int[] b = new int[SkillDefs.SLOTS];
            System.arraycopy(a, 0, b, 0, a.length);
            return b;
        }
        return a;
    }

    /** 击杀敌对生物：大招能量 +1（封顶 100） */
    public static void addKill(ServerPlayer player) {
        if (player == null) {
            return;
        }
        CompoundTag s = data(player);
        int[] en = arr(s, K_EN);
        if (en[SkillDefs.SLOT_ULT] < SkillDefs.MAX_ENERGY) {
            en[SkillDefs.SLOT_ULT] = Math.min(SkillDefs.MAX_ENERGY, en[SkillDefs.SLOT_ULT] + 1);
            s.putIntArray(K_EN, en);
            save(player, s);
        }
    }

    public static int charges(ServerPlayer player, int slot) {
        return arr(data(player), K_CH)[slot];
    }

    /**
     * 把这个技能（不管装在 Q 还是 E）的充能倒计时往前推 ticks（0.6.41 主动召回冰刃 -2 秒用）。
     * 只动正在倒数的那个槽；本来就充满的不动。返回是否真的减到了。
     */
    public static boolean shortenRechargeBySkill(ServerPlayer player, int skillId, int ticks) {
        if (player == null || ticks <= 0) {
            return false;
        }
        CompoundTag s = data(player);
        int variant = variantOf(player);
        int[] eq = equipOf(s, variant);
        int[] cd = arr(s, K_CD);
        boolean dirty = false;
        for (int slot = 0; slot < 2; slot++) {
            if (eq[slot] == skillId && cd[slot] > 0) {
                cd[slot] = Math.max(1, cd[slot] - ticks);
                dirty = true;
            }
        }
        if (dirty) {
            s.putIntArray(K_CD, cd);
            save(player, s);
        }
        return dirty;
    }

    /** 客户端按键 -> 服务端结算（slot 0/1 = 两个小技能槽，槽里装什么就放什么） */
    public static boolean cast(ServerPlayer player, int slot) {
        if (player == null || !player.isAlive() || slot < 0 || slot >= SkillDefs.SLOTS) {
            return false;
        }
        // 形态决定技能表；链接态决定能不能放。
        // 规则（0.6.26 按玩家口径确认）：Q / E 两个小技能必须合体；X 大技能随时能放。
        // 霜风狼的 Q 冰刃 / E 尾击同理 —— 宠物态一律不许放，先按 J 合体。
        int variant = variantOf(player);
        boolean foxLinked = LinkState.isLinked(player);
        boolean wolfLinked = com.ziyete.jiuwei.link.FrostwolfLink.isLinked(player);
        // 只认"当前上场这个伙伴"的链接态：
        // 以前写的是 九尾链接 || 霜风狼链接，结果九尾还挂在链接里（只是收起）时，
        // 霜风狼宠物态按 Q/E 也被放行 —— 玩家报的就是"取消链接后还能用 QE"（0.6.28 修）
        boolean linked = variant == 2 ? wolfLinked : foxLinked;
        if (Boolean.getBoolean("jiuwei.dbgskill")) {
            com.mojang.logging.LogUtils.getLogger().info("[jiuwei-dbg] cast slot=" + slot + " variant=" + variant
                    + " foxLinked=" + foxLinked + " wolfLinked=" + wolfLinked);
        }
        if (!linked && slot != SkillDefs.SLOT_ULT) {
            // 0.6.80：未合体时 Q/E 已经归战术装备槽管，这句话只在"槽也是空的"时候才会出现，
            // 所以别再写"先链接九尾才能释放 Q/E"——那会让人以为战术槽没生效。
            player.displayClientMessage(Component.literal(variant == 2
                    ? "还没合体：Q 冰刃 / E 尾击要先按 J 与霜风狼合体（X 冰封龙卷可以直接放）"
                    : "Q / E 槽里没装东西：装物品或能力可直接用，伙伴技能要先链接九尾（X 大技能可以直接放）")
                    .withStyle(ChatFormatting.GRAY), true);
            return false;
        }
        // 第三槽已退役（V 冰锥不再单独占一个键，冰锥可以作为小技能装进 Q / E）
        if (slot == SkillDefs.SLOT_B) {
            player.displayClientMessage(Component.literal("这个槽已退役，冰锥可以在面板里装到 Q / E")
                    .withStyle(ChatFormatting.GRAY), true);
            return false;
        }
        CompoundTag s = data(player);
        int[] eq = equipOf(s, variant);
        int skill = slot < 2 ? eq[slot] : -1;   // -1 = 大技能
        int[] cd = arr(s, K_CD);
        int[] ch = arr(s, K_CH);
        int[] en = arr(s, K_EN);
        long[] last = lastArr(s);
        long now = player.level().getGameTime();

        String label = skill >= 0 ? SkillDefs.skillName(variant, skill) : SkillDefs.ultName(variant);
        int gap = skill >= 0 ? SkillDefs.skillGapTicks(variant, skill) : 100;
        if (gap > 0 && now - last[slot] < gap) {
            player.displayClientMessage(Component.literal(label + " 冷却中 "
                    + ((gap - (now - last[slot])) / 20.0D) + " 秒").withStyle(ChatFormatting.GRAY), true);
            return false;
        }
        if (ch[slot] <= 0) {
            String hint = skill < 0
                    ? "能量不足（" + en[SkillDefs.SLOT_ULT] + "/100，击杀 +1 点 / 每秒 +1）"
                    : "技能充能中（" + (SkillDefs.skillRechargeTicks(variant, skill) / 20) + " 秒 1 次）";
            player.displayClientMessage(Component.literal(hint).withStyle(ChatFormatting.GRAY), true);
            return false;
        }
        // 扣一次储存
        ch[slot] = ch[slot] - 1;
        last[slot] = now;
        s.putIntArray(K_CH, ch);
        s.putLongArray(K_LAST, last);
        save(player, s);

        boolean ok = skill < 0 ? castUlt(player, variant) : castSkill(player, variant, skill);
        if (!ok) {
            // 释放失败（比如准星没目标）把储存退回去
            CompoundTag s2 = data(player);
            int[] ch2 = arr(s2, K_CH);
            ch2[slot] = ch2[slot] + 1;
            s2.putIntArray(K_CH, ch2);
            save(player, s2);
        }
        return ok;
    }

    /** 大技能：冰 = 高密度冰锥 / 紫 = 天罚 / 霜风狼 = 冰封龙卷（未链接时先把伙伴召到准星落点） */
    private static boolean castUlt(ServerPlayer player, int variant) {
        return switch (variant) {
            case 1 -> smiteKill(player);
            case 2 -> com.ziyete.jiuwei.link.FrostwolfLink.isLinked(player)
                    ? com.ziyete.jiuwei.skill.FrostwolfSkills.tornado(player)
                    : com.ziyete.jiuwei.skill.FrostwolfSkills.summonTornado(player);
            default -> bigIceCone(player);
        };
    }

    /** 小技能池分发：吟唱 / 暴风雪 / 冰锥（威力按形态） / 电击 / 两条区域技能 / 霜风狼两项 */
    private static boolean castSkill(ServerPlayer player, int variant, int skill) {
        return switch (skill) {
            case SkillDefs.SKILL_CHANT -> {
                JiuweiSkills.startChant(player);
                yield true;
            }
            case SkillDefs.SKILL_BLIZZARD -> blizzard(player);
            case SkillDefs.SKILL_SHOCK -> shock(player);
            case SkillDefs.SKILL_BLIZZARD_AREA -> AreaZones.castBlizzard(player);
            case SkillDefs.SKILL_THUNDERZONE -> AreaZones.castThunderZone(player);
            case SkillDefs.SKILL_ICECONE -> iceCone(player, variant == 1 ? 3 : 4, 0.30F, 1.0F);
            case SkillDefs.SKILL_BLADE -> com.ziyete.jiuwei.skill.FrostwolfSkills.blade(player);
            case SkillDefs.SKILL_TAILSMASH -> {
                // 尾击只在合体态（链接）能放
                if (!com.ziyete.jiuwei.link.FrostwolfLink.isLinked(player)) {
                    player.displayClientMessage(Component.literal("霜刺尾击要合体态才能放（先按 /jiuwei wolf link）")
                            .withStyle(ChatFormatting.GRAY), true);
                    yield false;
                }
                yield com.ziyete.jiuwei.skill.FrostwolfSkills.tailSmash(player);
            }
            default -> false;
        };
    }

    /**
     * 区域技能的友军充能：Q/E 补满储存 + 清冷却，X 能量充满并 +1 储存（上限 2）。
     * selfOnlyUlt = true 时只充自己的 X（自己的 Q/E 不动）。
     */
    public static void areaCharge(ServerPlayer player, boolean selfOnlyUlt) {
        if (player == null || !player.isAlive()) {
            return;
        }
        CompoundTag s = data(player);
        int variant = variantOf(player);
        int[] eq = equipOf(s, variant);
        int[] ch = arr(s, K_CH);
        int[] cd = arr(s, K_CD);
        int[] en = arr(s, K_EN);
        if (!selfOnlyUlt) {
            for (int i = 0; i < 2; i++) {
                ch[i] = SkillDefs.skillMaxCharges(variant, eq[i]);
                cd[i] = 0;
            }
        }
        en[SkillDefs.SLOT_ULT] = SkillDefs.MAX_ENERGY;
        if (ch[SkillDefs.SLOT_ULT] < 2) {
            ch[SkillDefs.SLOT_ULT] = ch[SkillDefs.SLOT_ULT] + 1;
        }
        s.putIntArray(K_CH, ch);
        s.putIntArray(K_CD, cd);
        s.putIntArray(K_EN, en);
        save(player, s);
        sendState(player, variant, cd, ch, en, eq);
    }

    private static long[] lastArr(CompoundTag s) {
        long[] a = s.getLongArray(K_LAST);
        if (a.length < SkillDefs.SLOTS) {
            long[] b = new long[SkillDefs.SLOTS];
            System.arraycopy(a, 0, b, 0, a.length);
            return b;
        }
        return a;
    }

    // ---------------------------------------------------------------- 冰九尾技能

    /** 暴风雪：四周冰块环绕，冻结并造成自身伤害 60% */
    private static boolean blizzard(ServerPlayer player) {
        if (!(player.level() instanceof ServerLevel level)) {
            return false;
        }
        double r = 8.0D;
        float dmg = attackDamage(player) * 0.6F;
        AABB area = player.getBoundingBox().inflate(r);
        List<LivingEntity> targets = level.getEntitiesOfClass(LivingEntity.class, area,
                e -> e != player && e.isAlive() && !isFriendly(player, e));
        for (LivingEntity target : targets) {
            target.setTicksFrozen(Math.max(target.getTicksFrozen(), 160));
            target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 240, 2), player);
            TrueDamage.hit(target, dmg, level.damageSources().indirectMagic(player, player));
        }
        // 环形冰粒子 + 外扩
        for (int ring = 0; ring < 3; ring++) {
            double rr = 2.0D + ring * 3.0D;
            int count = 24 + ring * 8;
            for (int i = 0; i < count; i++) {
                double a = (Math.PI * 2.0D / count) * i;
                level.sendParticles(ParticleTypes.SNOWFLAKE,
                        player.getX() + Math.cos(a) * rr,
                        player.getY() + 0.6D + level.random.nextDouble() * 1.2D,
                        player.getZ() + Math.sin(a) * rr,
                        2, 0.1D, 0.2D, 0.1D, 0.04D);
            }
        }
        level.sendParticles(ParticleTypes.ITEM_SNOWBALL, player.getX(), player.getY() + 1.0D,
                player.getZ(), 90, r * 0.5D, 1.2D, r * 0.5D, 0.2D);
        level.playSound(null, player.blockPosition(), SoundEvents.GLASS_BREAK,
                SoundSource.PLAYERS, 1.4F, 0.7F);
        level.playSound(null, player.blockPosition(), SoundEvents.POWDER_SNOW_STEP,
                SoundSource.PLAYERS, 1.6F, 0.9F);
        player.displayClientMessage(Component.literal("暴风雪 · 冻结 " + targets.size() + " 个目标")
                .withStyle(ChatFormatting.AQUA), true);
        return true;
    }

    /** 远程冰锥：element 4 寒冰 / 3 电极，伤害按自身伤害的百分比 */
    private static boolean iceCone(ServerPlayer player, int element, float ratio, float scale) {
        if (!(player.level() instanceof ServerLevel level)) {
            return false;
        }
        var shard = new com.ziyete.jiuwei.entity.IceShardEntity(level, player, element);
        shard.setSkillDamage(attackDamage(player) * ratio);
        shard.setScale(scale);
        shard.setPos(player.getX(), player.getEyeY() - 0.15D, player.getZ());
        Vec3 look = player.getLookAngle();
        shard.shoot(look.x * 2.0D, look.y * 2.0D + 0.05D, look.z * 2.0D, 1.6F, 1.0F);
        level.addFreshEntity(shard);
        level.playSound(null, player.blockPosition(), SoundEvents.SNOWBALL_THROW,
                SoundSource.PLAYERS, 1.0F, element == 3 ? 1.5F : 1.2F);
        return true;
    }

    /** 高密度大冰锥：三发扇形，每颗命中落点后都开一次 26 格范围新星 */
    private static boolean bigIceCone(ServerPlayer player) {
        if (!(player.level() instanceof ServerLevel level)) {
            return false;
        }
        Vec3 look = player.getLookAngle();
        for (int i = -1; i <= 1; i++) {
            double yaw = Math.toRadians(i * 14.0D);
            double cos = Math.cos(yaw);
            double sin = Math.sin(yaw);
            double dx = look.x * cos - look.z * sin;
            double dz = look.x * sin + look.z * cos;
            var shard = new com.ziyete.jiuwei.entity.IceShardEntity(level, player, 1);
            shard.setUltimate(true);
            shard.setSkillDamage(0.0F);
            shard.setScale(3.0F);
            shard.setPos(player.getX(), player.getEyeY() - 0.2D, player.getZ());
            shard.shoot(dx * 2.2D, look.y * 2.2D + 0.06D, dz * 2.2D, 1.4F,
                    i == 0 ? 0.2F : 0.5F);
            level.addFreshEntity(shard);
        }
        level.playSound(null, player.blockPosition(), SoundEvents.SNOWBALL_THROW,
                SoundSource.PLAYERS, 1.2F, 0.8F);
        level.playSound(null, player.blockPosition(), SoundEvents.ENDER_DRAGON_SHOOT,
                SoundSource.PLAYERS, 0.8F, 1.6F);
        player.displayClientMessage(Component.literal("高密度冰锥 · 三连扇形")
                .withStyle(ChatFormatting.AQUA), true);
        return true;
    }

    // ---------------------------------------------------------------- 大招范围结算

    /** 冰新星：26 格，中心 8 格秒杀，8~26 从 60% 线性跌到 20% */
    public static void iceNova(ServerPlayer player, ServerLevel level, Vec3 center) {
        final double R = 26.0D;
        final double CORE = 8.0D;
        AABB box = new AABB(center.x - R, center.y - R, center.z - R,
                center.x + R, center.y + R, center.z + R);
        int hit = 0;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, box,
                e -> e.isAlive() && !isFriendly(player, e))) {
            double d = Math.sqrt(e.distanceToSqr(center));
            if (d > R) {
                continue;
            }
            hit++;
            boolean core = d <= CORE;
            if (e instanceof ServerPlayer other) {
                hitPlayerUlt(player, other, core ? 3 : (d <= (CORE + R) / 2.0D ? 2 : 1), 25.0F,
                        core ? 100 : 60);
            } else if (core) {
                executeOrCap(level, player, e, 0.45F);
            } else {
                double t = (d - CORE) / (R - CORE);
                percentDamage(level, player, e, (float) (0.60D - t * 0.40D));
            }
            e.setTicksFrozen(Math.max(e.getTicksFrozen(), core ? 160 : 80));
            e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, core ? 120 : 60,
                    core ? 2 : 1), player);
        }
        ring(level, center, ParticleTypes.SNOWFLAKE, 26.0D, 3);
        level.sendParticles(ParticleTypes.ITEM_SNOWBALL, center.x, center.y, center.z,
                110, 6.0D, 1.2D, 6.0D, 0.2D);
        level.playSound(null, net.minecraft.core.BlockPos.containing(center),
                SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 1.6F, 0.7F);
        level.playSound(null, net.minecraft.core.BlockPos.containing(center),
                SoundEvents.POWDER_SNOW_BREAK, SoundSource.PLAYERS, 1.6F, 0.9F);
        player.displayClientMessage(Component.literal("冰爆新星 · 覆盖 " + hit + " 个目标")
                .withStyle(ChatFormatting.AQUA), true);
    }

    /** 紫夜天罚：20 格，中心 6 格处决，6~20 从 50% 线性跌到 15% */
    public static void smiteNova(ServerPlayer player, ServerLevel level, Vec3 center) {
        final double R = 20.0D;
        final double CORE = 6.0D;
        AABB box = new AABB(center.x - R, center.y - R, center.z - R,
                center.x + R, center.y + R, center.z + R);
        int hit = 0;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, box,
                e -> e.isAlive() && !isFriendly(player, e))) {
            double d = Math.sqrt(e.distanceToSqr(center));
            if (d > R) {
                continue;
            }
            hit++;
            boolean core = d <= CORE;
            if (e instanceof ServerPlayer other) {
                hitPlayerUlt(player, other, core ? 3 : (d <= (CORE + R) / 2.0D ? 2 : 1), 25.0F, 100);
            } else if (core) {
                executeOrCap(level, player, e, 0.45F);
            } else {
                double t = (d - CORE) / (R - CORE);
                percentDamage(level, player, e, (float) (0.50D - t * 0.35D));
            }
            // 天罚命中：非玩家目标一并上麻痹（玩家那条在 hitPlayerUlt 里已经给了）
            if (!(e instanceof ServerPlayer)) {
                e.addEffect(new MobEffectInstance(JiuweiMod.PARALYSIS.get(), 100, 0), player);
            }
        }
        LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(level);
        if (bolt != null) {
            bolt.moveTo(center);
            bolt.setVisualOnly(true);
            level.addFreshEntity(bolt);
        }
        ring(level, center, ParticleTypes.ELECTRIC_SPARK, 20.0D, 3);
        level.playSound(null, net.minecraft.core.BlockPos.containing(center),
                SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.PLAYERS, 1.6F, 1.0F);
        player.displayClientMessage(Component.literal("天罚 · 覆盖 " + hit + " 个目标")
                .withStyle(ChatFormatting.LIGHT_PURPLE), true);
    }

    /** 打玩家：只削护甲板，穿板后才吃少量血量（单次最多 maxHp） */
    private static void hitPlayerUlt(ServerPlayer attacker, ServerPlayer target, int plates, float maxHp,
                                     int paralysisTicks) {
        float left = com.ziyete.jiuwei.link.ArmorPlates.absorb(target, (float) (plates * 150));
        float hp = Math.min(Math.max(left, 0.0F), maxHp);
        if (hp > 0.5F) {
            target.hurt(target.damageSources().indirectMagic(attacker, attacker), hp);
        }
        if (paralysisTicks > 0) {
            target.addEffect(new MobEffectInstance(JiuweiMod.PARALYSIS.get(), paralysisTicks, 0), attacker);
        }
    }

    /** 中心层：普通怪直接抹除；Boss/高价值目标只吃百分比上限 */
    private static void executeOrCap(ServerLevel level, ServerPlayer player, LivingEntity target, float cap) {
        if (isBossLike(target)) {
            percentDamage(level, player, target, cap);
        } else {
            TrueDamage.hardKill(target, level.damageSources().indirectMagic(player, player));
        }
    }

    /** 圆环层：按最大生命百分比结算（走真伤通道，穿机制怪） */
    private static void percentDamage(ServerLevel level, ServerPlayer player, LivingEntity target, float pct) {
        float amount = Math.max(1.0F, target.getMaxHealth() * Math.max(0.05F, pct));
        amount = Math.min(amount, Math.max(1.0F, target.getHealth()));
        TrueDamage.hit(target, amount, level.damageSources().indirectMagic(player, player));
    }

    private static boolean isBossLike(LivingEntity e) {
        if (e.getPersistentData().getBoolean("jiuwei:hvt")) {
            return true;
        }
        if (e.getMaxHealth() >= 60.0F) {
            return true;
        }
        return e instanceof net.minecraft.world.entity.boss.enderdragon.EnderDragon
                || e instanceof net.minecraft.world.entity.boss.wither.WitherBoss
                || e instanceof net.minecraft.world.entity.monster.warden.Warden;
    }

    private static void ring(ServerLevel level, Vec3 center, net.minecraft.core.particles.SimpleParticleType type,
                             double radius, int rings) {
        for (int i = 0; i < rings; i++) {
            double rr = radius * (i + 1) / rings;
            int count = 40 + i * 16;
            for (int k = 0; k < count; k++) {
                double a = (Math.PI * 2.0D / count) * k;
                level.sendParticles(type, center.x + Math.cos(a) * rr, center.y + 0.8D,
                        center.z + Math.sin(a) * rr, 1, 0.1D, 0.15D, 0.1D, 0.02D);
            }
        }
    }

    // ---------------------------------------------------------------- 紫夜技能

    /** 雷击：准星对准的生物落雷，落点 5 格内所有敌人一起吃麻痹 + 自身伤害 30% */
    private static boolean shock(ServerPlayer player) {
        if (!(player.level() instanceof ServerLevel level)) {
            return false;
        }
        Optional<LivingEntity> found = aimTarget(player, 32.0D, 2.5D);
        if (found.isEmpty()) {
            player.displayClientMessage(Component.literal("雷击：准星没有对准生物")
                    .withStyle(ChatFormatting.GRAY), true);
            return false;
        }
        LivingEntity aim = found.get();
        Vec3 center = new Vec3(aim.getX(), aim.getY() + 0.6D, aim.getZ());
        LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(level);
        if (bolt != null) {
            bolt.moveTo(aim.position());
            bolt.setVisualOnly(true);
            level.addFreshEntity(bolt);
        }
        // 范围伤害：落点 5 格内全部结算（原来只有单体）
        final double R = 5.0D;
        int hit = 0;
        for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class,
                player.getBoundingBox().inflate(64.0D),
                e -> e != player && e.isAlive() && !isFriendly(player, e))) {
            if (target.distanceToSqr(center) > R * R) {
                continue;
            }
            hit++;
            target.addEffect(new MobEffectInstance(JiuweiMod.PARALYSIS.get(), 200, 0), player);
            TrueDamage.hit(target, attackDamage(player) * 0.3F,
                    level.damageSources().indirectMagic(player, player));
        }
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, center.x, center.y, center.z,
                90, 2.2D, 1.2D, 2.2D, 0.25D);
        level.playSound(null, aim.blockPosition(), SoundEvents.LIGHTNING_BOLT_IMPACT,
                SoundSource.PLAYERS, 1.2F, 1.4F);
        player.displayClientMessage(Component.literal("雷击命中 " + hit + " 个目标（5 格）")
                .withStyle(ChatFormatting.LIGHT_PURPLE), true);
        return true;
    }

    /** 天罚：落点 20 格范围新星，中心 6 格处决；准星没瞄到怪就在前方 14 格落点炸 */
    private static boolean smiteKill(ServerPlayer player) {
        if (!(player.level() instanceof ServerLevel level)) {
            return false;
        }
        Optional<LivingEntity> found = aimTarget(player, 64.0D, 4.5D);
        Vec3 center;
        if (found.isPresent()) {
            LivingEntity target = found.get();
            center = new Vec3(target.getX(), target.getY() + 0.6D, target.getZ());
        } else {
            Vec3 eye = player.getEyePosition();
            Vec3 look = player.getLookAngle().normalize();
            Vec3 end = eye.add(look.scale(14.0D));
            var clip = level.clip(new net.minecraft.world.level.ClipContext(eye, end,
                    net.minecraft.world.level.ClipContext.Block.COLLIDER,
                    net.minecraft.world.level.ClipContext.Fluid.NONE, player));
            center = clip.getType() == net.minecraft.world.phys.HitResult.Type.MISS
                    ? end : clip.getLocation();
            player.displayClientMessage(Component.literal("天罚 · 落点引爆")
                    .withStyle(ChatFormatting.GRAY), true);
        }
        smiteNova(player, level, center);
        return true;
    }

    private static boolean isProtected(LivingEntity e) {
        if (e instanceof net.minecraft.world.entity.player.Player) {
            return true;
        }
        return e instanceof OwnableEntity ownable && ownable.getOwnerUUID() != null;
    }

    private static boolean isFriendly(ServerPlayer player, LivingEntity e) {
        if (e == player) {
            return true;
        }
        if (e instanceof net.minecraft.world.entity.player.Player other
                && !player.canHarmPlayer(other)) {
            return true;
        }
        return e instanceof JiuweiFoxEntity fox && player.getUUID().equals(fox.getOwnerUUID());
    }

    /** 准星锥形判定取最近的活体 */
    private static Optional<LivingEntity> aimTarget(ServerPlayer player, double range, double inflate) {
        ServerLevel level = player.serverLevel();
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle().normalize();
        Vec3 end = eye.add(look.scale(range));
        List<LivingEntity> list = level.getEntitiesOfClass(LivingEntity.class,
                player.getBoundingBox().inflate(range),
                e -> e != player && e.isAlive());
        return list.stream()
                .filter(e -> e.getBoundingBox().inflate(inflate).clip(eye, end).isPresent())
                .min(Comparator.comparingDouble(e -> e.distanceToSqr(player)));
    }

    /** 形态被动用：当前形态 */
    public static int variantOfPlayer(ServerPlayer player) {
        return variantOf(player);
    }
}
