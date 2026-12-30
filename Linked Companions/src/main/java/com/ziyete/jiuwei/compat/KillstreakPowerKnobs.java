package com.ziyete.jiuwei.compat;

import net.minecraftforge.fml.loading.FMLPaths;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 连杀伤害 / 爆炸半径的放大系数，外加"按目标类型分流"的两套系数。
 *
 * <p>它模组自己的 {@code ResearchCombat.damageScale} / {@code radiusScale} 是
 * 每一次爆炸都会乘上去的两个系数（升级系统也用同一对方法），
 * 我们的 mixin 在这两个方法的返回值上再乘一个倍数，等于全局放大它所有连杀的花费效果。
 *
 * <p>倍数放在 {@code config/jiuwei-ks-power.txt}，一行一个：
 * <pre>
 * damage=2.0        全局伤害倍数（[damage] 表的基线 × 这个数）
 * radius=1.5        爆炸半径倍数
 * playerDamage=1.0  打到"玩家"头上再乘一次（1.0 = 保持原样）
 * mobDamage=1.0     打到"非玩家"头上再乘一次（可以开很大）
 * mobKill=false     true = 怪物池无视血量直接打死（应付后期超标血的怪）
 * </pre>
 * 文件不存在就按默认值建；数值超出 0.5~10（全局项）/ 0~100000（分流项）会被夹住。
 */
public final class KillstreakPowerKnobs {

    private static final String FILE_NAME = "jiuwei-ks-power.txt";

    private static final float DEFAULT_DAMAGE = 2.0F;
    private static final float DEFAULT_RADIUS = 1.5F;
    private static final float DEFAULT_PLAYER_POOL = 1.0F;
    private static final float DEFAULT_MOB_POOL = 1.0F;
    private static final boolean DEFAULT_MOB_KILL = false;
    /** 连杀是否允许伤到玩家自己 / 己方单位；false = 一律免疫（默认）。 */
    private static final boolean DEFAULT_SELF_DAMAGE = false;

    private static float damage = DEFAULT_DAMAGE;
    private static float radius = DEFAULT_RADIUS;
    private static float playerPool = DEFAULT_PLAYER_POOL;
    private static float mobPool = DEFAULT_MOB_POOL;
    private static boolean mobKill = DEFAULT_MOB_KILL;
    private static boolean selfDamage = DEFAULT_SELF_DAMAGE;
    private static boolean loaded;
    private static long stamp = -1L;

    private KillstreakPowerKnobs() {}

    public static void ensureLoaded() {
        try {
            Path p = FMLPaths.CONFIGDIR.get().resolve(FILE_NAME);
            if (!Files.exists(p)) {
                Files.write(p, defaultText().getBytes(StandardCharsets.UTF_8));
                if (!loaded) {
                    damage = DEFAULT_DAMAGE;
                    radius = DEFAULT_RADIUS;
                    playerPool = DEFAULT_PLAYER_POOL;
                    mobPool = DEFAULT_MOB_POOL;
                    mobKill = DEFAULT_MOB_KILL;
                    loaded = true;
                }
                stamp = Files.getLastModifiedTime(p).toMillis();
                return;
            }
            long now = Files.getLastModifiedTime(p).toMillis();
            if (loaded && now == stamp) {
                return;
            }
            stamp = now;
            float d = DEFAULT_DAMAGE;
            float r = DEFAULT_RADIUS;
            float dp = DEFAULT_PLAYER_POOL;
            float dm = DEFAULT_MOB_POOL;
            boolean kill = DEFAULT_MOB_KILL;
            boolean self = DEFAULT_SELF_DAMAGE;
            List<String> lines = Files.readAllLines(p, StandardCharsets.UTF_8);
            boolean hasPlayer = false;
            boolean hasMob = false;
            boolean hasKill = false;
            boolean hasSelf = false;
            for (String line : lines) {
                String s = line.trim();
                if (s.isEmpty() || s.startsWith("#")) {
                    continue;
                }
                int eq = s.indexOf('=');
                if (eq < 0) {
                    continue;
                }
                String k = s.substring(0, eq).trim().toLowerCase();
                String v = s.substring(eq + 1).trim();
                try {
                    if (k.equals("damage")) {
                        d = clamp(fparse(v));
                    } else if (k.equals("radius")) {
                        r = clamp(fparse(v));
                    } else if (k.equals("playerdamage")) {
                        hasPlayer = true;
                        dp = clampPool(fparse(v));
                    } else if (k.equals("mobdamage")) {
                        hasMob = true;
                        dm = clampPool(fparse(v));
                    } else if (k.equals("mobkill")) {
                        hasKill = true;
                        kill = v.equalsIgnoreCase("true") || v.equals("1");
                    } else if (k.equals("selfdamage")) {
                        hasSelf = true;
                        self = v.equalsIgnoreCase("true") || v.equals("1");
                    }
                } catch (NumberFormatException ignored) {
                    if (k.equals("mobkill")) {
                        hasKill = true;
                        kill = v.equalsIgnoreCase("true") || v.equals("1");
                    } else if (k.equals("selfdamage")) {
                        hasSelf = true;
                        self = v.equalsIgnoreCase("true") || v.equals("1");
                    }
                }
            }
            damage = d;
            radius = r;
            playerPool = dp;
            mobPool = dm;
            mobKill = kill;
            selfDamage = self;
            loaded = true;
            if (!hasPlayer || !hasMob || !hasKill || !hasSelf) {
                appendMissing(p, lines, hasPlayer, hasMob, hasKill, hasSelf, dp, dm, kill, self);
            }
        } catch (Throwable ignored) {
            damage = DEFAULT_DAMAGE;
            radius = DEFAULT_RADIUS;
            playerPool = DEFAULT_PLAYER_POOL;
            mobPool = DEFAULT_MOB_POOL;
            mobKill = DEFAULT_MOB_KILL;
        }
    }

    private static float fparse(String v) {
        return Float.parseFloat(v);
    }

    private static String defaultText() {
        return "# 连杀伤害 / 爆炸半径放大倍数；改完重进世界生效。\n"
                + "# damage        全局伤害倍数（1.0 = 原样，2.0 = 翻倍）\n"
                + "# radius        爆炸半径倍数（1.0 = 原样，1.5 = 半径大一半）\n"
                + "# playerDamage  打到玩家头上再乘一次（默认 1.0 保持原样）\n"
                + "# mobDamage     打到怪物/非玩家头上再乘一次（后期可以开大）\n"
                + "# mobKill       true = 怪物池无视血量直接打死（应付超标血怪；无敌/锁血的仍打不死）\n"
                + "# selfDamage    true = 连杀会伤到玩家自己和己方单位（默认 false = 全部免疫）\n"
                + "damage=" + DEFAULT_DAMAGE + "\n"
                + "radius=" + DEFAULT_RADIUS + "\n"
                + "playerDamage=" + DEFAULT_PLAYER_POOL + "\n"
                + "mobDamage=" + DEFAULT_MOB_POOL + "\n"
                + "mobKill=" + DEFAULT_MOB_KILL + "\n"
                + "selfDamage=" + DEFAULT_SELF_DAMAGE + "\n";
    }

    private static void appendMissing(Path p, List<String> lines, boolean hasPlayer, boolean hasMob,
                                      boolean hasKill, boolean hasSelf, float dp, float dm, boolean kill,
                                      boolean self) {
        try {
            List<String> add = new ArrayList<String>();
            if (!hasPlayer) {
                add.add("playerDamage=" + dp);
            }
            if (!hasMob) {
                add.add("mobDamage=" + dm);
            }
            if (!hasKill) {
                add.add("mobKill=" + kill);
            }
            if (!hasSelf) {
                add.add("selfDamage=" + self);
            }
            if (add.isEmpty()) {
                return;
            }
            List<String> all = new ArrayList<String>(lines);
            all.add("# 以下由九尾兼容层补充：打到玩家 / 打到怪物 两套系数");
            all.addAll(add);
            Files.write(p, (String.join("\n", all) + "\n").getBytes(StandardCharsets.UTF_8));
            stamp = Files.getLastModifiedTime(p).toMillis();
        } catch (Throwable ignored) {
        }
    }

    private static float clamp(float f) {
        if (f < 0.5F) {
            return 0.5F;
        }
        if (f > 10.0F) {
            return 10.0F;
        }
        return f;
    }

    private static float clampPool(float f) {
        if (f < 0.0F) {
            return 0.0F;
        }
        if (f > 100000.0F) {
            return 100000.0F;
        }
        return f;
    }

    public static float damageFactor() {
        ensureLoaded();
        return damage;
    }

    public static float radiusFactor() {
        ensureLoaded();
        return radius;
    }

    /** 连杀打到玩家时的额外倍数，默认 1.0（不改变原样）。 */
    public static float playerPoolFactor() {
        ensureLoaded();
        return playerPool;
    }

    /** 连杀打到非玩家（怪物/动物/其它生物）时的额外倍数。 */
    public static float mobPoolFactor() {
        ensureLoaded();
        return mobPool;
    }

    /** true = 怪物池一下必死。 */
    public static boolean mobInstakill() {
        ensureLoaded();
        return mobKill;
    }

    /** true = 允许连杀伤到玩家自己/己方单位；默认 false（一律免疫）。 */
    public static boolean selfDamageAllowed() {
        ensureLoaded();
        return selfDamage;
    }
}