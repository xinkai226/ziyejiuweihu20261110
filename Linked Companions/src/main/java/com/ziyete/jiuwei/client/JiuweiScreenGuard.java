package com.ziyete.jiuwei.client;

import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraftforge.fml.ModList;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 界面守卫：防止别的模组（恐怖类最常见）接管死亡 / 重生命令界面时跟本模组抢屏。
 * <p>
 * 做法：
 * 1) 每帧记录当前打开的是什么界面，只要不是原版 DeathScreen，就认为"别人在管事"；
 * 2) 一旦是死亡 / 重生类界面（DeathScreen 子类，或类名带 death / dead / gameover / respawn / fail），
 *    本模组立刻让位：不画倒地 UI、不吃 Q/C/X 按键，全部交出去；
 * 3) 每个陌生的界面类只记一次日志，方便在 latest.log 里直接看出是谁抢的屏；
 * 4) 启动时把已知会接管死亡界面的模组列一遍，装了就提示。
 */
public final class JiuweiScreenGuard {

    private static final Logger LOG = LogUtils.getLogger();

    /** 已知会接管死亡 / 重生成界面的模组 id（装了就提示，具体仍以运行时检测为准） */
    private static final String[] KNOWN_SCREEN_TAKEOVER = {
            "desiderio", "man", "themanfromthefog", "scplockdown", "fromthe_depths",
            "cave_dweller", "the_knocker", "weeping_angels", "anomaly", "endofherobrine"
    };

    /** 见过的第三方死亡类界面：类名 -> 首次出现的 tick */
    private static final Map<String, Long> FOREIGN = new LinkedHashMap<>();

    private static String lastWarned = "";
    /** 这一波抢屏已经顶了几次，超过就认输让位，免得两个模组每帧互开关界面 */
    private static int takeoverCount = 0;

    private JiuweiScreenGuard() {
    }

    /** 当前界面是不是原版死亡界面 */
    public static boolean vanillaDeathScreen() {
        Screen s = Minecraft.getInstance().screen;
        return s != null && s.getClass() == DeathScreen.class;
    }

    /** 当前是否被第三方死亡 / 重生类界面接管（接管期间本模组整体让位） */
    public static boolean yields() {
        if (downedTakeover()) {
            return false;
        }
        Screen s = Minecraft.getInstance().screen;
        if (s == null || s.getClass() == DeathScreen.class) {
            return false;
        }
        return looksLikeDeathScreen(s);
    }

    /** 任何第三方界面（不限于死亡类）都说明"屏幕不在我们手里" */
    public static boolean anyForeignScreen() {
        if (downedTakeover()) {
            return false;
        }
        Screen s = Minecraft.getInstance().screen;
        return s != null && s.getClass() != DeathScreen.class;
    }

    /**
     * 倒地期间我们是"还没死"，第三方模组却会按掉血进度自行弹死亡过场，
     * 一弹出来底部条和 X 就全被挡住（玩家看到的就是"没读条、没免费次数、按 X 没反应"）。
     * 这时候由我们把屏幕抢回来，只抢倒地且还活着的情况，真死了不抢。
     */
    public static boolean downedTakeover() {
        Minecraft mc = Minecraft.getInstance();
        if (!JiuweiClientState.isDowned() || mc.player == null) {
            return false;
        }
        if (mc.player.getHealth() <= 0.0F || mc.player.isDeadOrDying()) {
            return false;
        }
        Screen s = mc.screen;
        return s != null && looksLikeDeathScreen(s);
    }

    private static boolean looksLikeDeathScreen(Screen s) {
        if (s instanceof DeathScreen) {
            return true;
        }
        String simple = s.getClass().getSimpleName().toLowerCase(Locale.ROOT);
        String full = s.getClass().getName().toLowerCase(Locale.ROOT);
        for (String key : new String[]{"death", "dead", "gameover", "respawn", "giveup", "failed", "fail"}) {
            if (simple.contains(key) || full.contains(key)) {
                return true;
            }
        }
        return false;
    }

    /** 客户端每 tick 调一次：记录并提示第三方界面 */
    public static void tick() {
        Screen s = Minecraft.getInstance().screen;
        if (s == null || s.getClass() == DeathScreen.class) {
            lastWarned = "";
            takeoverCount = 0;
            return;
        }
        if (!looksLikeDeathScreen(s)) {
            return;
        }
        if (downedTakeover()) {
            takeoverCount++;
            if (takeoverCount <= 3) {
                LOG.warn("[界面守卫] 倒地中，第三方死亡界面被顶掉（我们要画底部条和接 X）：{}", s.getClass().getName());
                Minecraft.getInstance().setScreen(null);
            } else if (takeoverCount == 4) {
                LOG.warn("[界面守卫] 对方反复抢屏，这一次让位，不跟它死磕：{}", s.getClass().getName());
            }
            return;
        }
        takeoverCount = 0;
        String cls = s.getClass().getName();
        if (FOREIGN.containsKey(cls)) {
            return;
        }
        FOREIGN.put(cls, Minecraft.getInstance().level == null ? 0L : Minecraft.getInstance().level.getGameTime());
        if (!cls.equals(lastWarned)) {
            lastWarned = cls;
            LOG.warn("[界面守卫] 检测到第三方死亡/重生界面：{} —— 本模组已让位（不画倒地 UI、不接按键）", cls);
            LOG.warn("[界面守卫] 如果你在这个界面点不动，先看这条：它是 {} 打开的，不是九尾",
                    guessOwner(cls));
        }
    }

    /** 按包名猜一下是哪个模组：常见抢屏模组的包名前缀直接对号入座，其余只报包名 */
    private static String guessOwner(String cls) {
        String lower = cls.toLowerCase(Locale.ROOT);
        if (lower.startsWith("net.mcreator.man") || lower.contains("manfromthefog")) {
            return "《雾中人》The Man From The Fog（modid: man）";
        }
        if (lower.contains("desiderio")) {
            return "《虚假的治疗》Desiderio: The False Cure（modid: desiderio）";
        }
        return "看包名判断：" + packageOf(cls);
    }
    private static String packageOf(String cls) {
        int i = cls.lastIndexOf('.');
        return i > 0 ? cls.substring(0, i) : cls;
    }

    /** 启动时把已知会抢屏的模组列一遍，没装就什么都不说 */
    public static void logLoadedSuspects() {
        ModList list = ModList.get();
        List<String> found = new ArrayList<>();
        for (String id : KNOWN_SCREEN_TAKEOVER) {
            net.minecraftforge.fml.ModContainer c = list.getModContainerById(id).orElse(null);
            if (c != null) {
                found.add(c.getModInfo().getDisplayName() + "(" + id + ")");
            }
        }
        if (found.isEmpty()) {
            LOG.info("[界面守卫] 没检测到已知会接管死亡界面的模组（Desiderio / 雾中人 / SCP lockdown 等）");
            return;
        }
        LOG.warn("[界面守卫] 已装可能接管死亡/重生界面的模组：{}", String.join("、", found));
        LOG.warn("[界面守卫] 它们出界面时本模组会自动让位；想确认是谁，游戏里倒地/死亡时看 latest.log 的 [界面守卫] 行");
    }

    /** /jiuwei screen 的输出文本（服务端也能打印，界面部分只在客户端有值） */
    public static String statusText() {
        Screen s = Minecraft.getInstance().screen;
        StringBuilder sb = new StringBuilder();
        sb.append("当前界面=").append(s == null ? "无（正常游戏）" : s.getClass().getName());
        sb.append(" · 原版死亡界面=").append(vanillaDeathScreen());
        sb.append(" · 已让位=").append(yields());
        sb.append(" · 见过的第三方死亡界面=").append(FOREIGN.isEmpty() ? "无" : FOREIGN.keySet().toString());
        return sb.toString();
    }
}
