package com.ziyete.jiuwei.client.music;

import net.minecraft.client.Minecraft;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** 扫描本地音乐文件夹。目录不存在时自动创建。 */
public class LocalMusicLibrary {

    private static final List<String> EXT = Arrays.asList(".mp3", ".ogg", ".flac", ".wav", ".aiff");

    public static Path folder() {
        String cfg = MusicConfig.get().localFolder;
        if (cfg == null || cfg.isEmpty()) cfg = "config/jiuwei/music";
        Path p = Path.of(cfg);
        if (!p.isAbsolute()) {
            p = FMLPaths.GAMEDIR.get().resolve(cfg);
        }
        return p.normalize();
    }

    public static Path ensureFolder() {
        Path p = folder();
        try {
            Files.createDirectories(p);
        } catch (Exception ignored) {
        }
        return p;
    }

    public static List<MusicTrack> scan() {
        List<MusicTrack> out = new ArrayList<>();
        Path dir = ensureFolder();
        File[] files = dir.toFile().listFiles();
        if (files == null) return out;
        Arrays.sort(files, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        for (File f : files) {
            if (!f.isFile()) continue;
            String name = f.getName().toLowerCase(Locale.ROOT);
            boolean ok = false;
            for (String e : EXT) {
                if (name.endsWith(e)) { ok = true; break; }
            }
            if (!ok) continue;
            String title = f.getName().substring(0, f.getName().lastIndexOf('.'));
            out.add(MusicTrack.local(title, f.getAbsolutePath(), -1));
        }
        return out;
    }

    public static Minecraft mc() {
        return Minecraft.getInstance();
    }
}
