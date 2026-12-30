package com.ziyete.jiuwei.compat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.ParticleStatus;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.lang.reflect.Field;

/**
 * 炮艇 / 遥控 / 平板瞄准 / 进场演出期间的「视角降配」。
 *
 * <p>为什么做这个：连杀模组那几种视角会把它自己的世界再渲染一遍，
 * 恐怖整合包满地图怪 + 到处粒子，叠加起来就是掉帧。它没暴露渲染开关，
 * 所以在它占输入的那段时间里，把原版这两个最费的口子临时收窄：
 * <ul>
 *   <li>粒子：MINIMAL（只留必要的）；</li>
 *   <li>实体渲染距离缩放：0.5（远处生物直接不画）。</li>
 * </ul>
 * 它一退出立刻还原成玩家原来的设置，绝不长期改玩家的选项。
 *
 * <p>1.20.1 里这两个都是 {@code OptionInstance}，字段私有，所以走反射；失败就静默跳过。
 */
@OnlyIn(Dist.CLIENT)
public final class KillstreakViewPerf {

    private static boolean applied;
    private static Object savedParticles;
    private static Object savedEntityDistance;
    private static Object savedEntityShadows;
    private static Object savedRenderDistance;

    private static final java.util.Map<String, Field> FIELD_CACHE = new java.util.HashMap<>();
    private static boolean fieldsFailed;

    private KillstreakViewPerf() {}

    /** 每个客户端 tick 调一次，自己判断该降配还是该还原 */
    public static void tick() {
        boolean want;
        try {
            want = KillstreakCompat.installed() && KillstreakCompat.busyWithInput();
        } catch (Throwable ignored) {
            want = false;
        }
        if (want == applied) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.options == null) {
            return;
        }
        if (want) {
            savedParticles = swap("particles", ParticleStatus.MINIMAL);
            // 0.6 而不是 0.35：0.35 会把实体剔除距离压得太狠，
            // 炮艇在天上看地面时九尾狐、宠物这类单位会被直接剔除不画（看起来像"被隐藏"）
            savedEntityDistance = swap("entityDistanceScaling", Double.valueOf(0.6D));
            savedEntityShadows = swap("entityShadows", Boolean.FALSE);
            // 视距不再动：改 renderDistance 会让整个区块渲染器重排，
            // 进出炮艇各卡死一次（0.4.76 及之前几个版本的"卡死"主要是这个造成的）。
            // 现在只动上面三个不需要重建区块的项。
            savedRenderDistance = null;
            applied = true;
        } else {
            restore("particles", savedParticles);
            restore("entityDistanceScaling", savedEntityDistance);
            restore("entityShadows", savedEntityShadows);
            restore("renderDistance", savedRenderDistance);
            savedParticles = null;
            savedEntityDistance = null;
            savedEntityShadows = null;
            savedRenderDistance = null;
            applied = false;
        }
    }

    /** 把视距压到不超过 cap，返回原值供还原 */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object capRenderDistance(int cap) {
        try {
            OptionInstance<?> opt = option("renderDistance");
            if (opt == null) {
                return null;
            }
            Object old = opt.get();
            if (old instanceof Integer cur && cur > cap) {
                ((OptionInstance) opt).set(Integer.valueOf(cap));
            }
            return old;
        } catch (Throwable t) {
            return null;
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object swap(String fieldName, Object value) {
        try {
            OptionInstance<?> opt = option(fieldName);
            if (opt == null) {
                return null;
            }
            Object old = opt.get();
            ((OptionInstance) opt).set(value);
            return old;
        } catch (Throwable t) {
            return null;
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void restore(String fieldName, Object value) {
        if (value == null) {
            return;
        }
        try {
            OptionInstance<?> opt = option(fieldName);
            if (opt != null) {
                ((OptionInstance) opt).set(value);
            }
        } catch (Throwable ignored) {
        }
    }

    private static OptionInstance<?> option(String fieldName) {
        if (fieldsFailed) {
            return null;
        }
        try {
            Options o = Minecraft.getInstance().options;
            if (o == null) {
                return null;
            }
            Field f = FIELD_CACHE.get(fieldName);
            if (f == null) {
                f = Options.class.getDeclaredField(fieldName);
                f.setAccessible(true);
                FIELD_CACHE.put(fieldName, f);
            }
            Object v = f.get(o);
            return v instanceof OptionInstance<?> opt ? opt : null;
        } catch (Throwable t) {
            // 某个字段拿不到就只跳过它，不要把整组降配废掉
            FIELD_CACHE.put(fieldName, null);
            return null;
        }
    }
}
