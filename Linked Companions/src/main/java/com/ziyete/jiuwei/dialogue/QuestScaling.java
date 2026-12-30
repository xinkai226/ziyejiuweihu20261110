package com.ziyete.jiuwei.dialogue;

import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.phys.AABB;

/**
 * 任务拖堂强化（所有任务通用，含红衣学姐那单）：
 * 一单拖得越久，场上那些怪的防御（抗性提升）和伤害（攻击力）越高，但有硬上限。
 *
 * 档位：每 90 秒（1800 tick）升一级，最多 5 级。
 *   - 攻击力：3.0 → 10.5（每级 +1.5，封顶 10.5）
 *   - 移速：0.23 → 0.33（每级 +0.02，封顶 0.33）
 *   - 防御：抗性提升 0 → II（封顶抗性 II，约 40% 减伤，不再往上叠）
 * 只往上加、不往下削：怪身上本来就有的抗性效果不会被抹掉。
 */
public final class QuestScaling {

    /** 最高档位 */
    public static final int MAX_TIER = 5;
    /** 每升一档要多久（tick）：1800 = 90 秒 */
    public static final int TIER_TICKS = 1800;

    /** 阵容爬升：每 30 秒（600 tick）上限 +1 只，从 base 一点点涨到 max */
    public static final int CAP_RAMP_TICKS = 600;

    private QuestScaling() {}

    /** 渐变式上限：开单只放 base 只，随任务时长慢慢涨到 max */
    public static int rampCap(long elapsedTicks, int base, int max) {
        long grow = Math.max(0L, elapsedTicks) / CAP_RAMP_TICKS;
        return (int) Math.min(max, base + grow);
    }

    /** 渐变式每波数量：base 只起，每 60 秒 +1，封顶 max */
    public static int waveSize(long elapsedTicks, int base, int max) {
        long grow = Math.max(0L, elapsedTicks) / 1200L;
        return (int) Math.min(max, base + grow);
    }

    /** 按任务已经拖了多久算档位 */
    public static int tier(long elapsedTicks) {
        return (int) Mth.clamp(elapsedTicks / TIER_TICKS, 0, MAX_TIER);
    }

    /** 把档位套到一只怪身上（幂等，可以反复刷） */
    public static void apply(Mob mob, int tier) {
        if (tier <= 0 || mob == null || !mob.isAlive() || mob.isRemoved()) {
            return;
        }
        // 只往上加，不往下削：原本就更凶的模组怪（攻击力/速度高于档位值）保持原样
        AttributeInstance atk = mob.getAttribute(Attributes.ATTACK_DAMAGE);
        if (atk != null) {
            double target = 3.0D + 1.5D * tier;
            if (atk.getBaseValue() < target) {
                atk.setBaseValue(target);
            }
        }
        AttributeInstance speed = mob.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null) {
            double target = 0.23D + 0.02D * tier;
            if (speed.getBaseValue() < target) {
                speed.setBaseValue(target);
            }
        }
        int amp = Math.min(2, tier);
        if (amp > 0) {
            mob.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 80, amp, false, false));
        }
    }

    /** 把档位套到一块区域里所有敌对怪身上，返回影响到几只 */
    public static int buffArea(net.minecraft.server.level.ServerLevel level, AABB box, int tier) {
        if (tier <= 0) {
            return 0;
        }
        int n = 0;
        for (Monster m : level.getEntitiesOfClass(Monster.class, box)) {
            apply(m, tier);
            n++;
        }
        return n;
    }

    /** 给进度条用的简短档位标记，0 档返回空串 */
    public static String tag(int tier) {
        return tier > 0 ? "   追兵+" + tier : "";
    }
}
