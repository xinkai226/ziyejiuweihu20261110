package com.ziyete.jiuwei.compat;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraftforge.fml.loading.FMLEnvironment;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 连杀模组（killstreakcod）的按键单独重置。
 *
 * <p>它默认那套键和两样东西撞车：
 * <ul>
 *   <li>原版快捷栏：{@code use_slot_1/2/3 = 3/4/5}、{@code bonus = 6}，
 *       按一下既用连杀又切物品栏；</li>
 *   <li>本模组：{@code weapon = X}（撞九尾大技能 X）、{@code flares = C}（撞滑铲 C）。</li>
 * </ul>
 *
 * <p>这里只改这几处，其余（遥控里的 1~5 选武器、X 切武器、C 热诱弹这些遥控态专用键、
 * 鼠标左/右键）一律不动——它们只在遥控里生效，平时不干扰。
 *
 * <p>改的是客户端内存里的按键表 + 立刻存盘，所以马上生效、也不会被退出游戏时覆盖；
 * 改之前把原键位存到 config/jiuwei-ks-keys.txt，随时能还原。
 */
public final class KillstreakKeyLayout {

    private static final String BACKUP_NAME = "jiuwei-ks-keys.txt";
    private static final String PREFIX = "killstreakcod";

    /** 一律用 FMLPaths 的绝对路径：PCL 会「工作目录 = .minecraft 根、游戏目录 = 实例目录」，
     *  相对路径 "config/…" 会写到别的地方去 */
    private static Path path(String name) {
        return net.minecraftforge.fml.loading.FMLPaths.CONFIGDIR.get().resolve(name);
    }

    /**
     * 推荐键位：键名后缀 → 新按键。
     * 选这些键的理由：都不和原版常用键、也不和九尾的 J/Q/E/X/K/F/C 撞。
     */
    private static final Map<String, String> RECOMMENDED = new LinkedHashMap<>();

    static {
        // 连杀槽位呼叫：不再用 3 / 4 / 5（既是快捷栏又要点三下），改由九尾的「连杀轮盘」U 键统管，
        // 这三个键直接解绑，免得误触
        RECOMMENDED.put("use_slot_1", "key.keyboard.unknown");
        RECOMMENDED.put("use_slot_2", "key.keyboard.unknown");
        RECOMMENDED.put("use_slot_3", "key.keyboard.unknown");
        // 它内部的 MGB 槽（原来 N）：一样收进轮盘的第 4 张卡，键解绑
        RECOMMENDED.put("mgb", "key.keyboard.unknown");
        // 它的终端入口（K 键 / 独立界面）不再保留，装载与数值统一收到九尾 F 面板
        RECOMMENDED.put("open_terminal", "key.keyboard.unknown");
        // 奖励轮盘（额外连杀）：不再占 M，直接解绑。
        // 它原来靠"按住键 + 当前没界面"才开，进了我们 U 轮盘那条路根本用不上；
        // 额外连杀现在在 U 轮盘左侧那张卡里点开（我们自己的轮盘，见 BonusWheelScreen）。
        RECOMMENDED.put("bonus", "key.keyboard.unknown");
        // 切炮艇武器：原来 X（撞九尾大技能），换 Y
        RECOMMENDED.put("weapon", "key.keyboard.y");
        // 热诱弹：原来 C（撞滑铲），换 H
        RECOMMENDED.put("flares", "key.keyboard.h");
    }

    private KillstreakKeyLayout() {}

    /** 这套方案的版本号：改了推荐键位就换一个，客户端下次启动会自动补应用一次 */
    private static final String SCHEME = "v3-bonus-unbound";
    private static final String MARKER = "jiuwei-ks-scheme.txt";
    private static boolean autoTried = false;

    /**
     * 进游戏后自动应用一次推荐键位（每个方案版本只做一次，做完写标记文件）。
     * 之所以要自动：手动点按钮经常被忘，然后就是"按键还是冲突"。
     * 想改回去 /改别的，用 /jiuwei compat keys restore 或自己按。
     */
    public static void autoApplyOnce() {
        if (autoTried) {
            return;
        }
        autoTried = true;
        if (!FMLEnvironment.dist.isClient() || !KillstreakCompat.installed()) {
            return;
        }
        try {
            Path marker = path(MARKER);
            if (Files.exists(marker) && Files.readString(marker, StandardCharsets.UTF_8).trim().equals(SCHEME)) {
                return;
            }
            List<String> out = reset();
            com.mojang.logging.LogUtils.getLogger().info("[连杀按键] 自动应用 {}：{}", SCHEME, out);
            boolean applied = out.size() > 0 && !out.get(out.size() - 1).startsWith("没读到")
                    && !out.get(0).startsWith("未检测到") && !out.get(0).startsWith("按键重置只能在客户端");
            if (applied) {
                Files.createDirectories(marker.getParent());
                Files.writeString(marker, SCHEME, StandardCharsets.UTF_8);
            }
        } catch (Throwable t) {
            com.mojang.logging.LogUtils.getLogger().warn("[连杀按键] 自动应用失败：{}", t.toString());
        }
    }

    /** 它在我们这里登记过的按键名（只取本模组自己的，不碰原版和其它模组） */
    private static List<KeyMapping> ourKeys() {
        List<KeyMapping> list = new ArrayList<>();
        Minecraft mc = Minecraft.getInstance();
        if (mc.options == null) {
            return list;
        }
        for (KeyMapping km : mc.options.keyMappings) {
            String n = km.getName();
            if (n != null && n.contains(PREFIX)) {
                list.add(km);
            }
        }
        return list;
    }

    private static String suffix(String name) {
        int i = name.lastIndexOf('.');
        return i < 0 ? name : name.substring(i + 1);
    }

    /**
     * 老版本用相对路径写过备份（PCL 那种启动方式下会落在 .minecraft 根），
     * 这里把它搬到真正的实例 config 目录，免得"还原"拿不到原始键位。
     */
    private static void migrateLegacy() {
        Path target = path(BACKUP_NAME);
        if (Files.exists(target)) {
            return;
        }
        try {
            Path legacy = Paths.get("config", BACKUP_NAME);
            if (Files.exists(legacy)) {
                Files.createDirectories(target.getParent());
                Files.copy(legacy, target);
            }
        } catch (Throwable ignored) {
            // 搬不过来就重新备份当前的，不影响使用
        }
    }

    /** 重置成推荐键位；返回给玩家看的变化清单 */
    public static List<String> reset() {
        List<String> out = new ArrayList<>();
        if (!FMLEnvironment.dist.isClient()) {
            out.add("按键重置只能在客户端做（专服没有键位）");
            return out;
        }
        if (!KillstreakCompat.installed()) {
            out.add("未检测到 Killstreaks（killstreakcod），没有键位可改");
            return out;
        }
        try {
            var keys = ourKeys();
            if (keys.isEmpty()) {
                out.add("没读到它的按键表（可能还没注册完成），进游戏后再试一次");
                return out;
            }
            migrateLegacy();
            backup(keys);

            int changed = 0;
            for (KeyMapping km : keys) {
                String want = RECOMMENDED.get(suffix(km.getName()));
                if (want == null) {
                    continue;
                }
                InputConstants.Key target;
                try {
                    target = InputConstants.getKey(want);
                } catch (Throwable t) {
                    continue;
                }
                String before = km.getKey().getName();
                if (before.equals(target.getName())) {
                    continue;
                }
                km.setKey(target);
                changed++;
                out.add("  " + label(suffix(km.getName())) + "：" + pretty(before) + " → " + pretty(target.getName()));
            }
            KeyMapping.resetMapping();
            Minecraft.getInstance().options.save();
            if (changed == 0) {
                out.add("按键已经是推荐方案，无需改动");
            } else {
                out.add("已重置 " + changed + " 个键，立即生效；原键位备份在 " + path(BACKUP_NAME));
            }
        } catch (Throwable t) {
            out.add("按键重置失败：" + t.getClass().getSimpleName());
        }
        return out;
    }

    /** 还原成你自己原来那套键位 */
    public static List<String> restore() {
        List<String> out = new ArrayList<>();
        if (!FMLEnvironment.dist.isClient()) {
            out.add("按键还原只能在客户端做");
            return out;
        }
        Path file = path(BACKUP_NAME);
        if (!Files.exists(file)) {
            out.add("没有找到键位备份（" + file + "），没东西可还原");
            return out;
        }
        try {
            int restored = 0;
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                int eq = line.indexOf('=');
                if (eq <= 0) {
                    continue;
                }
                String name = line.substring(0, eq);
                String keyName = line.substring(eq + 1);
                for (KeyMapping km : ourKeys()) {
                    if (!km.getName().equals(name)) {
                        continue;
                    }
                    try {
                        InputConstants.Key k = InputConstants.getKey(keyName);
                        if (!km.getKey().getName().equals(k.getName())) {
                            km.setKey(k);
                            restored++;
                        }
                    } catch (Throwable ignored) {
                        // 单个键坏了就跳过，不影响其它
                    }
                    break;
                }
            }
            KeyMapping.resetMapping();
            Minecraft.getInstance().options.save();
            out.add(restored > 0 ? ("已还原 " + restored + " 个键") : "键位和备份已一致，无需还原");
        } catch (Throwable t) {
            out.add("按键还原失败：" + t.getClass().getSimpleName());
        }
        return out;
    }

    /** 只在第一次重置时写备份，避免把"推荐方案"又当成原键位存下来 */
    private static void backup(List<KeyMapping> keys) {
        Path file = path(BACKUP_NAME);
        if (Files.exists(file)) {
            return;
        }
        try {
            StringBuilder sb = new StringBuilder();
            sb.append("# 九尾：连杀模组重置前的原键位，用 /jiuwei compat keys restore 还原\n");
            for (KeyMapping km : keys) {
                sb.append(km.getName()).append('=').append(km.getKey().getName()).append('\n');
            }
            Files.createDirectories(file.getParent());
            Files.writeString(file, sb.toString(), StandardCharsets.UTF_8);
        } catch (IOException ignored) {
            // 备份失败就不动键位，下面 in reset 会照常继续但提示里没有备份
        }
    }

    private static String label(String suffix) {
        return switch (suffix) {
            case "use_slot_1" -> "连杀槽 1（改走轮盘）";
            case "use_slot_2" -> "连杀槽 2（改走轮盘）";
            case "use_slot_3" -> "连杀槽 3（改走轮盘）";
            case "mgb" -> "MGB 槽（改走轮盘）";
            case "bonus" -> "奖励轮盘（已解绑，改到 U 轮盘左侧）";
            case "weapon" -> "切炮艇武器";
            case "flares" -> "热诱弹";
            case "open_terminal" -> "打开终端（已去掉）";
            default -> suffix;
        };
    }

    /** key.keyboard.f6 → F6，key.mouse.left → 鼠标左键，看着更像游戏里显示的 */
    private static String pretty(String keyName) {
        if (keyName == null || keyName.isEmpty()) {
            return "（未绑定）";
        }
        if (keyName.equals("key.keyboard.unknown")) {
            return "（未绑定）";
        }
        return switch (keyName) {
            case "key.mouse.left" -> "鼠标左键";
            case "key.mouse.right" -> "鼠标右键";
            default -> keyName.replace("key.keyboard.", "").replace("key.mouse.", "鼠标")
                    .toUpperCase();
        };
    }
}
