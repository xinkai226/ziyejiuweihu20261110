package com.ziyete.jiuwei.compat;

import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.loading.FMLPaths;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Killstreaks 性能自动优化（autotune）。
 *
 * <p>只做四件事，且全部"可还原、幂等"：
 * <ol>
 *   <li>改它的配置：只动帧数相关的项（客户端 effectSpriteLimit / gunshipViewDistance，
 *       服务端 airspace.gunshipViewDistance）。玩法数值一律不碰。</li>
 *   <li>连杀栏常显：rewardRailStyle 拉回 1（图标 + 进度条），rewardRailAutoHide 关掉，
 *       免得"3 秒不呼叫就收成竖条"看起来像进度条消失了。</li>
 *   <li>从它的 jar 现场生成一份 1/4 分辨率的特效贴图资源包，装到本机 resourcepacks。
 *       我们的 jar 里不含它的任何资产，因此不构成再分发。</li>
 * </ol>
 *
 * <p><b>路径一律用 FMLPaths 的绝对路径</b>（CONFIGDIR / GAMEDIR）。
 * 之前用 "config/…"、"resourcepacks/…" 这种相对路径，在 PCL 那种
 * 「工作目录 = .minecraft 根、游戏目录 = versions/xxx」的启动方式下会全部写到别的地方，
 * 结果就是：配置没改、资源包放到根目录（游戏读实例目录，根本不加载）→ 优化等于没做。
 */
public final class KillstreakAutoTune {

    /** 开关文件：存在即开启 */
    private static final String FLAG = "jiuwei-autotune.flag";
    /** 关闭标记（存在 = 不自动优化）；默认不写，也就是默认开 */
    private static final String OFF_FLAG = "jiuwei-autotune.off";

    /**
     * 目标值：只在当前值"更耗"时才往下改。
     * effectSpriteLimit 合法 32~512（默认 256），gunshipViewDistance 合法 16~32（默认 32）。
     */
    private static final int TARGET_EFFECT_SPRITES = 64;
    private static final int TARGET_GUNSHIP_CHUNKS = 16;

    private static final int SUBSAMPLE = 4;
    private static final int MIN_WIDTH_TO_SCALE = 2048;

    private static final String PACK_NAME = "jiuwei_autotune";
    private static final String PACK_MCMETA = "{\"pack\":{\"pack_format\":15,"
            + "\"description\":\"九尾：连杀模组特效贴图精简包（本机生成）\"}}";

    private KillstreakAutoTune() {}

    // ------------------------------------------------------------------ 路径

    private static Path cfg(String name) {
        return FMLPaths.CONFIGDIR.get().resolve(name);
    }

    private static Path clientToml() {
        return cfg("killstreakcod-client.toml");
    }

    private static Path serverToml() {
        return cfg("killstreakcod-server.toml");
    }

    private static Path packRoot() {
        return FMLPaths.GAMEDIR.get().resolve("resourcepacks").resolve(PACK_NAME);
    }

    // ------------------------------------------------------------------ 开关

    public static boolean enabled() {
        // 0.4.82 起默认开：只要装了 Killstreaks，启动就把"轻量档"补齐。
        // 关闭写的是 jiuwei-autotune.off（存在 = 关），老的正向开关文件见到就删掉（迁移成"开"）
        Path off = cfg(OFF_FLAG);
        try {
            Path old = cfg(FLAG);
            if (Files.exists(old)) {
                Files.deleteIfExists(old);
            }
            // 老版本按相对路径写过正向开关（PCL 那种启动方式下会落在 .minecraft 根）
            Path legacyOld = java.nio.file.Paths.get("config", FLAG);
            if (Files.exists(legacyOld)) {
                Files.deleteIfExists(legacyOld);
            }
        } catch (Throwable ignored) {
        }
        return !Files.exists(off);
    }

    /** 开过一次之后，每次启动自动把"轻量档"补齐；重的贴图生成不在这里做 */
    private static boolean autoTried = false;

    public static void autoApplyOnce() {
        if (autoTried) {
            return;
        }
        autoTried = true;
        if (!KillstreakCompat.installed() || !enabled()) {
            return;
        }
        try {
            String a = config();
            String b = rail();
            com.mojang.logging.LogUtils.getLogger().info("[自动优化] {} / {}", a, b);
        } catch (Throwable t) {
            com.mojang.logging.LogUtils.getLogger().warn("[自动优化] 失败：{}", t.toString());
        }
    }

    public static void setEnabled(boolean on) {
        try {
            Path off = cfg(OFF_FLAG);
            if (on) {
                Files.deleteIfExists(off);
                Files.deleteIfExists(cfg(FLAG));
            } else {
                Files.createDirectories(off.getParent());
                Files.writeString(off, "1", StandardCharsets.UTF_8);
            }
        } catch (IOException ignored) {
            // 开关文件写不了就当作开，不影响游戏
        }
    }

    // ------------------------------------------------------------------ 入口

    public static List<String> applyAll() {
        List<String> out = new ArrayList<>();
        if (!KillstreakCompat.installed()) {
            out.add("未检测到 Killstreaks（killstreakcod），不需要优化");
            return out;
        }
        out.add(config());
        out.add(rail());
        out.add(textures());
        return out;
    }

    public static List<String> restoreAll() {
        List<String> out = new ArrayList<>();
        out.add(restore(clientToml()));
        out.add(restore(serverToml()));
        try {
            deleteTree(packRoot());
            out.add("已删除生成的资源包 " + PACK_NAME);
        } catch (IOException e) {
            out.add("删除资源包失败：" + e.getMessage());
        }
        unregisterPack();
        return out;
    }

    private static void unregisterPack() {
        if (!net.minecraftforge.fml.loading.FMLEnvironment.dist.isClient()) {
            return;
        }
        try {
            var mc = net.minecraft.client.Minecraft.getInstance();
            if (mc.options == null) {
                return;
            }
            String id = "file/" + PACK_NAME;
            if (mc.options.resourcePacks.remove(id)) {
                mc.options.save();
            }
        } catch (Throwable ignored) {
            // 撤不掉也不影响，玩家可以自己在资源包界面取消
        }
    }

    // ------------------------------------------------------------------ 一、配置

    /** 给 /jiuwei compat status 用：把现值读出来，方便确认到底改没改到 */
    public static String describeConfig() {
        int a = readValue(clientToml(), "", "effectSpriteLimit");
        int b = readValue(clientToml(), "", "gunshipViewDistance");
        int c = readValue(serverToml(), "airspace", "gunshipViewDistance");
        int style = readValue(clientToml(), "", "rewardRailStyle");
        return "配置：" + clientToml().getParent()
                + "\n  特效精灵上限 " + show(a) + " / 炮艇视距 " + show(b) + " / 服务端视距 " + show(c)
                + " / 连杀栏样式 " + show(style);
    }

    private static String show(int v) {
        return v < 0 ? "读不到" : String.valueOf(v);
    }

    private static int readValue(Path path, String section, String key) {
        try {
            if (!Files.exists(path)) {
                return -1;
            }
            boolean inSection = section.isEmpty();
            for (String raw : Files.readAllLines(path, StandardCharsets.UTF_8)) {
                String trim = raw.trim();
                if (trim.startsWith("[") && trim.endsWith("]")) {
                    inSection = trim.substring(1, trim.length() - 1).trim().equalsIgnoreCase(section);
                    continue;
                }
                if (!inSection || trim.isEmpty() || trim.startsWith("#")) {
                    continue;
                }
                int eq = trim.indexOf('=');
                if (eq < 0) {
                    continue;
                }
                if (!trim.substring(0, eq).trim().equalsIgnoreCase(key)) {
                    continue;
                }
                try {
                    return (int) Double.parseDouble(trim.substring(eq + 1).trim().replace("\"", ""));
                } catch (NumberFormatException ignored) {
                    return -1;
                }
            }
            return -1;
        } catch (Throwable t) {
            return -1;
        }
    }

    private static String config() {
        int a = lowerValue(clientToml(), "", "effectSpriteLimit", TARGET_EFFECT_SPRITES);
        int b = lowerValue(clientToml(), "", "gunshipViewDistance", TARGET_GUNSHIP_CHUNKS);
        int c = lowerValue(serverToml(), "airspace", "gunshipViewDistance", TARGET_GUNSHIP_CHUNKS);
        int total = a + b + c;
        if (total == 0) {
            return Files.exists(clientToml())
                    ? "配置：已经是轻量档，无需改动"
                    : "配置：没找到 " + clientToml() + "（先进一次游戏让它生成），已跳过";
        }
        return "配置：已下调 " + total + " 项（特效精灵上限 / 炮艇视距），重启后生效";
    }

    /**
     * 连杀栏常显：样式被压到"精简（仅图标）"就拉回 1，
     * 自动收起打开着（不收起），这样"还需 X 击杀"的进度条一直看得见。
     */
    private static String rail() {
        Path p = clientToml();
        if (!Files.exists(p)) {
            return "连杀栏：配置还没生成，跳过";
        }
        boolean styleOnce = setValue(p, "", "rewardRailStyle", 1, true);
        boolean hideFixed = setValue(p, "", "rewardRailAutoHide", 0, false);
        if (!styleOnce && !hideFixed) {
            return "连杀栏：已经是常显（图标 + 进度条），无需改动";
        }
        return "连杀栏：已设为常显（图标 + 进度条，不自动收成竖条），重启后生效";
    }

    private static int lowerValue(Path path, String section, String key, int target) {
        return setValue(path, section, key, target, true) ? 1 : 0;
    }

    /**
     * 把某个 TOML 里 [section] 下的 key 改成 target。
     * lower=true 表示"只在当前值更大时才改"（性能项）；
     * lower=false 表示"只要不等于 target 就改"（布尔/样式这种精确值）。
     * 只替换这一行，注释与其它内容原样保留；改之前存一份 .jiuwei.bak。
     */
    private static boolean setValue(Path path, String section, String key, int target, boolean lower) {
        try {
            if (!Files.exists(path)) {
                return false;
            }
            List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
            boolean inSection = section.isEmpty();
            int index = -1;
            int current = -1;
            for (int i = 0; i < lines.size(); i++) {
                String trim = lines.get(i).trim();
                if (trim.startsWith("[") && trim.endsWith("]")) {
                    inSection = trim.substring(1, trim.length() - 1).trim().equalsIgnoreCase(section);
                    continue;
                }
                if (!inSection || trim.isEmpty() || trim.startsWith("#")) {
                    continue;
                }
                int eq = trim.indexOf('=');
                if (eq < 0) {
                    continue;
                }
                if (!trim.substring(0, eq).trim().equalsIgnoreCase(key)) {
                    continue;
                }
                String v = trim.substring(eq + 1).trim().replace("\"", "");
                if ("true".equalsIgnoreCase(v)) {
                    current = 1;
                } else if ("false".equalsIgnoreCase(v)) {
                    current = 0;
                } else {
                    try {
                        current = (int) Double.parseDouble(v);
                    } catch (NumberFormatException ignored) {
                        return false;
                    }
                }
                index = i;
                break;
            }
            if (index < 0) {
                return false;
            }
            if (lower ? current <= target : current == target) {
                return false;
            }
            String written;
            if (key.equals("rewardRailAutoHide")) {
                written = key + " = false";
            } else {
                written = key + " = " + target;
            }
            backup(path);
            lines.set(index, written);
            Files.write(path, lines, StandardCharsets.UTF_8);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    // ------------------------------------------------------------------ 二、贴图

    private static String textures() {
        String jarPath = modJarPath();
        if (jarPath == null) {
            return "贴图：找不到模组 jar，已跳过";
        }
        Path packRoot = packRoot();
        try {
            Files.createDirectories(packRoot.resolve("assets"));
            Files.writeString(packRoot.resolve("pack.mcmeta"), PACK_MCMETA, StandardCharsets.UTF_8);

            int scaled = 0;
            long savedBytes = 0;
            try (ZipFile zip = new ZipFile(jarPath)) {
                Enumeration<? extends ZipEntry> en = zip.entries();
                while (en.hasMoreElements()) {
                    ZipEntry entry = en.nextElement();
                    String name = entry.getName();
                    if (!name.startsWith("assets/" + KillstreakCompat.MODID + "/textures/")) {
                        continue;
                    }
                    // 只动特效贴图：爆炸/烟/光柱这类软光影缩一半完全看不出来，
                    // 而枪械与载具的模型贴图缩了会糊，所以专门排除在外
                    if (!name.contains("/textures/effects/")) {
                        continue;
                    }
                    if (!name.toLowerCase().endsWith(".png")) {
                        continue;
                    }
                    byte[] data;
                    try (var in = zip.getInputStream(entry)) {
                        data = in.readAllBytes();
                    }
                    BufferedImage shrunk = shrink(data);
                    if (shrunk == null) {
                        continue;
                    }
                    Path target = packRoot.resolve(name);
                    Files.createDirectories(target.getParent());
                    ImageIO.write(shrunk, "png", target.toFile());
                    scaled++;
                    savedBytes += Math.max(0, data.length - Files.size(target));
                }
            }
            if (scaled == 0) {
                return "贴图：没有需要缩放的大图，已跳过（目录 " + packRoot + "）";
            }
            registerPackInOptions();
            return "贴图：已在 " + packRoot + " 生成 " + scaled + " 张精简贴图（省约 "
                    + (savedBytes / 1024 / 1024) + " MB 磁盘 / 更多显存），重启后生效";
        } catch (Throwable t) {
            return "贴图：生成失败（" + t.getClass().getSimpleName() + "），已跳过";
        }
    }

    /** 大图才缩：宽度 ≥ MIN_WIDTH_TO_SCALE 的按 1/4 采样读入，避免把整张图解进内存 */
    private static BufferedImage shrink(byte[] png) throws IOException {
        ImageInputStream iis = ImageIO.createImageInputStream(new ByteArrayInputStream(png));
        if (iis == null) {
            return null;
        }
        try (iis) {
            var readers = ImageIO.getImageReaders(iis);
            if (!readers.hasNext()) {
                return null;
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(iis, true, true);
                int w = reader.getWidth(0);
                if (w < MIN_WIDTH_TO_SCALE) {
                    return null;
                }
                var param = reader.getDefaultReadParam();
                param.setSourceSubsampling(SUBSAMPLE, SUBSAMPLE, 0, 0);
                BufferedImage src = reader.read(0, param);
                BufferedImage out = new BufferedImage(Math.max(1, src.getWidth()),
                        Math.max(1, src.getHeight()), BufferedImage.TYPE_INT_ARGB);
                Graphics2D g = out.createGraphics();
                try {
                    g.drawImage(src, 0, 0, null);
                } finally {
                    g.dispose();
                }
                src.flush();
                return out;
            } finally {
                reader.dispose();
            }
        }
    }

    /**
     * 把生成的资源包登记到客户端已启用的资源包列表里并立刻存盘。
     * 走内存里的 Options：直接改 options.txt 会被退出时的内存列表覆盖。
     */
    private static void registerPackInOptions() {
        if (!net.minecraftforge.fml.loading.FMLEnvironment.dist.isClient()) {
            return;
        }
        try {
            var mc = net.minecraft.client.Minecraft.getInstance();
            if (mc.options == null) {
                return;
            }
            String id = "file/" + PACK_NAME;
            if (!mc.options.resourcePacks.contains(id)) {
                mc.options.resourcePacks.add(id);
                mc.options.save();
            }
        } catch (Throwable ignored) {
            // 登记失败也不影响：玩家可以自己在资源包界面勾上
        }
    }

    // ------------------------------------------------------------------ 工具

    private static String modJarPath() {
        try {
            var info = ModList.get().getModFileById(KillstreakCompat.MODID);
            if (info == null) {
                return null;
            }
            return info.getFile().getFilePath().toString();
        } catch (Throwable t) {
            return null;
        }
    }

    private static void backup(Path file) throws IOException {
        Path bak = file.resolveSibling(file.getFileName() + ".jiuwei.bak");
        if (!Files.exists(bak)) {
            Files.copy(file, bak);
        }
    }

    private static String restore(Path src) {
        try {
            Path bak = src.resolveSibling(src.getFileName() + ".jiuwei.bak");
            if (!Files.exists(bak)) {
                return src.getFileName() + "：没有备份，跳过";
            }
            Files.copy(bak, src, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            return src.getFileName() + "：已还原";
        } catch (Throwable t) {
            return src.getFileName() + "：还原失败";
        }
    }

    private static void deleteTree(Path root) throws IOException {
        if (!Files.exists(root)) {
            return;
        }
        try (var walk = Files.walk(root)) {
            walk.sorted((a, b) -> b.getNameCount() - a.getNameCount()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                }
            });
        }
    }
}
