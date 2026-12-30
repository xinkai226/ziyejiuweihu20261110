package com.ziyete.jiuwei.compat;

import net.minecraftforge.fml.ModList;

import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 与第三方连杀模组 Killstreaks（modid = killstreakcod）的兼容层。
 *
 * <p>设计原则：
 * <ul>
 *   <li>软依赖：没装就一律返回 false / 什么都不做，本模组行为与之前完全一致；</li>
 *   <li>不碰它的私有实现：只调用它自己的 public static 方法与公开网络负载；</li>
 *   <li>全部反射包 try/catch：它哪天改结构，我们最多是"兼容不可用"，绝不崩游戏。</li>
 * </ul>
 */
public final class KillstreakCompat {

    /** 它真正的 modid（注意不是 killstreaks，别写错） */
    public static final String MODID = "killstreakcod";

    /** 已确认的连杀奖励 id 与中文名，顺序按它的击杀门槛从低到高 */
    public static final Map<String, String> REWARDS = new LinkedHashMap<>();

    static {
        REWARDS.put("uav", "无人侦察机");
        REWARDS.put("counter_uav", "电子干扰机");
        REWARDS.put("care_package", "空投补给");
        REWARDS.put("cluster_mine", "集束地雷");
        REWARDS.put("bomb_drone", "炸弹无人机");
        REWARDS.put("precision_airstrike", "精确空袭");
        REWARDS.put("mortar_strike", "迫击炮打击");
        REWARDS.put("sentry_gun", "哨戒机枪");
        REWARDS.put("cruise_missile", "巡航导弹");
        REWARDS.put("sae", "战略轰炸");
        REWARDS.put("advanced_uav", "尖端无人机");
        REWARDS.put("wheelson_hs", "遥控战车");
        REWARDS.put("vtol_jet", "垂直起降战机");
        REWARDS.put("overwatch_helo", "支援直升机");
        REWARDS.put("emergency_airdrop", "紧急空投");
        REWARDS.put("chopper_gunner", "攻击直升机");
        REWARDS.put("stealth_bomber", "隐形轰炸机");
        REWARDS.put("gunship", "空中炮艇");
        REWARDS.put("juggernaut", "无畏装甲");
        REWARDS.put("mgb", "核弹");
        REWARDS.put("lodestar", "北极星");
        REWARDS.put("loki", "“洛基”集群");
    }

    private static Boolean installed;
    private static Method mRemote;
    private static Method mTablet;
    private static Method mCalling;
    private static boolean stateLookupFailed;

    private KillstreakCompat() {}

    /** 是否装了它 */
    public static boolean installed() {
        if (installed == null) {
            try {
                installed = ModList.get().isLoaded(MODID);
            } catch (Throwable t) {
                installed = Boolean.FALSE;
            }
        }
        return installed;
    }

    /** 奖励中文名，找不到就回 id */
    public static String rewardName(String id) {
        if (id == null || id.isEmpty()) {
            return "（空）";
        }
        return REWARDS.getOrDefault(id, id);
    }

    /**
     * 它现在是不是占着输入（遥控 / 平板瞄准 / 正在呼叫或进场演出）。
     * 为 true 时，我们的技能键与轮盘键应当让位。
     */
    public static boolean busyWithInput() {
        if (!installed() || stateLookupFailed) {
            return false;
        }
        try {
            if (mRemote == null) {
                Class<?> tactical = Class.forName("net.killstreakcod.render.TacticalClient");
                mRemote = tactical.getMethod("remote");
            }
            if (mTablet == null) {
                Class<?> tablet = Class.forName("net.killstreakcod.render.tablet.TabletTargeting");
                mTablet = tablet.getMethod("active");
            }
            if (mCalling == null) {
                Class<?> pres = Class.forName("net.killstreakcod.render.StreakPresentation");
                mCalling = pres.getMethod("calling");
            }
            boolean remote = Boolean.TRUE.equals(mRemote.invoke(null));
            boolean tablet = Boolean.TRUE.equals(mTablet.invoke(null));
            boolean calling = Boolean.TRUE.equals(mCalling.invoke(null));
            return remote || tablet || calling;
        } catch (Throwable t) {
            // 结构变了 → 只记录一次，之后不再尝试，永远返回 false（退化成老行为）
            stateLookupFailed = true;
            return false;
        }
    }

    /**
     * 把三个槽位写成指定的奖励 id（空字符串表示空槽）。
     * 服务端会做可用性校验；失败不影响本模组任何逻辑。
     */
    public static boolean sendLoadout(String slot1, String slot2, String slot3) {
        if (!installed()) {
            return false;
        }
        try {
            Class<?> payload = Class.forName("net.killstreakcod.universal.SaveKillstreakLoadoutPayload");
            Object msg = payload.getConstructor(String.class, String.class, String.class)
                    .newInstance(safe(slot1), safe(slot2), safe(slot3));
            Class<?> net = Class.forName("net.killstreakcod.network.StreakPackets");
            net.getMethod("sendToServer", Class.forName("net.killstreakcod.network.CustomPacketPayload"))
                    .invoke(null, msg);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 直接放某个槽位的连杀。槽位号是它客户端按键里写死的那几个：
     * <ul>
     *   <li>0 / 1 / 2 = 三个连杀奖励槽（它自己的 3 / 4 / 5 键）；</li>
     *   <li>4 = 核弹（它自己的 N 键，MGB 是单独一条连杀，不是第四个槽！）。</li>
     * </ul>
     * 3 号没人用，别往里塞东西。
     */
    public static boolean useSlot(int slot) {
        if (!installed()) {
            return false;
        }
        try {
            Class<?> payload = Class.forName("net.killstreakcod.universal.UseKillstreakPayload");
            Object msg = payload.getConstructor(int.class).newInstance(slot);
            Class<?> net = Class.forName("net.killstreakcod.network.StreakPackets");
            net.getMethod("sendToServer", Class.forName("net.killstreakcod.network.CustomPacketPayload"))
                    .invoke(null, msg);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 从它右侧那排连杀栏里读出「奖励 id → 库存次数」，只用于给轮盘卡片显示 ×N。
     * 读不到就返回空表，卡片只是不显示次数，不影响点击放出。
     */
    public static Map<String, Integer> railCounts() {
        Map<String, Integer> out = new LinkedHashMap<>();
        if (!installed()) {
            return out;
        }
        try {
            Class<?> rail = Class.forName("net.killstreakcod.render.RewardRail");
            Method slots = rail.getDeclaredMethod("slots");
            slots.setAccessible(true);
            Object list = slots.invoke(null);
            if (!(list instanceof java.util.List<?> l)) {
                return out;
            }
            for (Object slot : l) {
                if (slot == null) {
                    continue;
                }
                Class<?> sc = slot.getClass();
                Method reward = sc.getMethod("reward");
                Method count = sc.getMethod("count");
                Object rid = reward.invoke(slot);
                Object n = count.invoke(slot);
                if (rid instanceof String s && n instanceof Integer c) {
                    out.put(s, c);
                }
            }
        } catch (Throwable ignored) {
            // 它哪天改了连杀栏结构 → 轮盘不显示库存次数而已
        }
        return out;
    }

    /**
     * 奖励 id → 它自己的图标名（assets/killstreakcod/textures/gui/mwii/hud_icon_killstreak_&lt;名&gt;.png）。
     * 两边的名字有几处对不上（care_package → carepackage、sentry_gun → sentry …），
     * 这份表是照着它 1.3.1.5103 的 jar 里实际存在的 26 张图对出来的。
     */
    private static final Map<String, String> ICONS = new LinkedHashMap<>();

    static {
        ICONS.put("uav", "uav");
        ICONS.put("counter_uav", "cuav");
        ICONS.put("care_package", "carepackage");
        ICONS.put("cluster_mine", "clusterspike");
        ICONS.put("bomb_drone", "drone_bomb");
        ICONS.put("precision_airstrike", "airstrike");
        ICONS.put("mortar_strike", "mortar_strike");
        ICONS.put("sentry_gun", "sentry");
        ICONS.put("cruise_missile", "cruise_missile");
        ICONS.put("sae", "fuel_airstrike");
        ICONS.put("advanced_uav", "auav");
        ICONS.put("wheelson_hs", "wheelson");
        ICONS.put("vtol_jet", "hover_jet");
        ICONS.put("overwatch_helo", "chopper_support");
        ICONS.put("emergency_airdrop", "emergency_airdrop");
        ICONS.put("chopper_gunner", "chopper_gunner");
        ICONS.put("stealth_bomber", "stealth_bomber");
        ICONS.put("gunship", "gunship");
        ICONS.put("juggernaut", "juggernaut");
        ICONS.put("mgb", "mgb");
        ICONS.put("lodestar", "lodestar");
        ICONS.put("loki", "clusterspike");
    }

    /** 奖励对应的图标名；不认识的 id 直接拿 id 当名字试一次 */
    public static String iconStem(String id) {
        String s = safe(id);
        return ICONS.getOrDefault(s, s);
    }

    /** 核弹（它 MGB 那条连杀，槽位号 4） */
    public static boolean useNuke() {
        return useSlot(4);
    }

    /** 它有没有给玩家备好核弹（读它自己的 BonusStatePayload.mgb） */
    public static boolean nukeReady() {
        Object bonus = bonusState();
        if (bonus == null) {
            return false;
        }
        try {
            java.lang.reflect.Method mgb = bonus.getClass().getMethod("mgb");
            return Boolean.TRUE.equals(mgb.invoke(bonus));
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 额外连杀（空投奖励）队列里还剩几件。
     *
     * <p>它的格式是 {@code id*3,id*1}（{@code BonusSelection.decode} 也用同一个分隔），
     * 所以必须把 {@code *} 后面的件数加起来，只数逗号会少算（一件 ×3 的奖励会被算成 1 件）。
     */
    public static int bonusCount() {
        Object bonus = bonusState();
        if (bonus == null) {
            return 0;
        }
        try {
            java.lang.reflect.Method queue = bonus.getClass().getMethod("queue");
            Object q = queue.invoke(bonus);
            if (!(q instanceof String s) || s.isBlank()) {
                return 0;
            }
            int total = 0;
            for (String entry : s.split(",")) {
                String e = entry.trim();
                if (e.isEmpty()) {
                    continue;
                }
                int star = e.indexOf('*');
                if (star < 0) {
                    total += 1;
                    continue;
                }
                try {
                    total += Math.max(1, Integer.parseInt(e.substring(star + 1).trim()));
                } catch (NumberFormatException nfe) {
                    total += 1;
                }
            }
            return total;
        } catch (Throwable t) {
            return 0;
        }
    }

    /** 队列里一共有几种不同的奖励（用来显示"3 种"这种提示） */
    public static int bonusVariety() {
        Object bonus = bonusState();
        if (bonus == null) {
            return 0;
        }
        try {
            java.lang.reflect.Method queue = bonus.getClass().getMethod("queue");
            Object q = queue.invoke(bonus);
            if (!(q instanceof String s) || s.isBlank()) {
                return 0;
            }
            int n = 0;
            for (String entry : s.split(",")) {
                if (!entry.trim().isEmpty()) {
                    n++;
                }
            }
            return n;
        } catch (Throwable t) {
            return 0;
        }
    }

    /** 额外连杀队列里的一项：槽位号（发回服务端要用）、奖励 id、显示名、剩余件数 */
    public static final class BonusPick {
        public final int slot;
        public final String id;
        public final String name;
        public final int count;

        BonusPick(int slot, String id, String name, int count) {
            this.slot = slot;
            this.id = id;
            this.name = name;
            this.count = count;
        }
    }

    /**
     * 直接读它缓存的队列并用它自己的 {@code BonusSelection.choices} 解析，
     * 拿到"槽位号 + id + 件数"，我们界面照着画、照着发。
     */
    public static java.util.List<BonusPick> bonusPicks() {
        java.util.List<BonusPick> out = new java.util.ArrayList<>();
        Object bonus = bonusState();
        if (bonus == null) {
            return out;
        }
        try {
            java.lang.reflect.Method queue = bonus.getClass().getMethod("queue");
            Object q = queue.invoke(bonus);
            if (!(q instanceof String s) || s.isBlank()) {
                return out;
            }
            Class<?> sel = Class.forName("net.killstreakcod.universal.BonusSelection");
            Object list = sel.getMethod("choices", String.class).invoke(null, s);
            if (!(list instanceof java.util.List<?> choices)) {
                return out;
            }
            for (Object o : choices) {
                if (o == null) {
                    continue;
                }
                int slot;
                int count;
                String id;
                try {
                    slot = (Integer) o.getClass().getMethod("slot").invoke(o);
                    count = Math.max(1, (Integer) o.getClass().getMethod("count").invoke(o));
                    Object reward = o.getClass().getMethod("reward").invoke(o);
                    id = reward == null ? "" : (String) reward.getClass().getMethod("id").invoke(reward);
                } catch (Throwable t) {
                    continue;
                }
                String name = REWARDS.getOrDefault(id, id);
                try {
                    Object reward = o.getClass().getMethod("reward").invoke(o);
                    if (reward != null) {
                        Object dn = reward.getClass().getMethod("displayName").invoke(reward);
                        if (dn instanceof net.minecraft.network.chat.Component comp && !comp.getString().isBlank()) {
                            name = comp.getString();
                        }
                    }
                } catch (Throwable ignored) {
                }
                out.add(new BonusPick(slot, id, name, count));
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    /** 用它自己的 {@code UseKillstreakPayload} 把"用这一件"发回服务端（它自己的按钮也是这么发的） */
    public static boolean useBonus(int slot) {
        if (!installed()) {
            return false;
        }
        try {
            Class<?> payload = Class.forName("net.killstreakcod.universal.UseKillstreakPayload");
            Object p = payload.getConstructor(int.class).newInstance(slot);
            Class<?> packets = Class.forName("net.killstreakcod.network.StreakPackets");
            Class<?> base = Class.forName("net.killstreakcod.network.CustomPacketPayload");
            packets.getMethod("sendToServer", base).invoke(null, p);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 打开它的「额外连杀」轮盘（按住 M 干的事）；它要求当前没别的屏幕、且键是按住状态 */
    public static boolean openBonusWheel() {
        if (!installed()) {
            return false;
        }
        try {
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
            if (mc.screen != null) {
                // 它的 open() 遇到已有屏幕会直接 return，这里如实返回 false
                return false;
            }
            Class<?> wheel = Class.forName("net.killstreakcod.render.BonusWheelScreen");
            wheel.getMethod("open").invoke(null);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 它客户端缓存的 BonusStatePayload；没有就 null */
    private static Object bonusState() {
        if (!installed()) {
            return null;
        }
        try {
            Class<?> tactical = Class.forName("net.killstreakcod.render.TacticalClient");
            java.lang.reflect.Field f = tactical.getField("bonus");
            return f.get(null);
        } catch (Throwable t) {
            return null;
        }
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }
}
