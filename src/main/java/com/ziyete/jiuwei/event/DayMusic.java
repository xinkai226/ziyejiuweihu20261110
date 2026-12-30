package com.ziyete.jiuwei.event;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.JiuweiSounds;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

/**
 * 「每天早晨一声」：从 mistsubtitles 搬过来的 samanthassoul 曲子。
 *
 * 原版行为（1.0.8 反编译确认）：主世界 LevelTick 每 tick 遍历玩家，
 * 当前天 > 上次记录的天 就发一条 RECORDS 音效包；登录时再兜一次。
 *
 * 这里保留同样的判定和音源，补了两处：
 *   1. 记录按 UUID 存内存，跨天必播；
 *   2. 进世界那次照原版也补播，但给了开关（playOnLogin=false 就只在跨天响，
 *      免得每次重进游戏都来一遍）。
 *
 * 开关：config/jiuwei-day-music.properties 里 enabled=false 整体关掉。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class DayMusic {

    private static final Path FILE = FMLPaths.CONFIGDIR.get().resolve("jiuwei-day-music.properties");

    private static boolean enabled = true;
    private static boolean playOnLogin = true;

    /** mistsubtitles 还在 mods 里就先不播，免得两声叠在一起 */
    private static boolean avoidDuplicate = true;

    /** 每个玩家上一次听到音乐时是第几天（-1 / 缺省 = 没记录） */
    private static final Map<UUID, Long> LAST_DAY = new HashMap<>();

    private static int ticker;

    private DayMusic() {}

    // ---------------- 配置 ----------------

    public static synchronized void load() {
        try {
            if (!Files.exists(FILE)) {
                save();
                return;
            }
            Properties p = new Properties();
            try (InputStream in = Files.newInputStream(FILE)) {
                p.load(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8));
            }
            enabled = Boolean.parseBoolean(p.getProperty("enabled", "true").trim());
            playOnLogin = Boolean.parseBoolean(p.getProperty("playOnLogin", "true").trim());
            avoidDuplicate = Boolean.parseBoolean(p.getProperty("avoidDuplicate", "true").trim());
        } catch (Exception e) {
            com.mojang.logging.LogUtils.getLogger().warn("[九尾晨曲] 读取配置失败：{}", e.toString());
        }
    }

    public static synchronized void save() {
        Properties p = new Properties();
        p.setProperty("enabled", String.valueOf(enabled));
        p.setProperty("playOnLogin", String.valueOf(playOnLogin));
        p.setProperty("avoidDuplicate", String.valueOf(avoidDuplicate));
        try {
            Files.createDirectories(FILE.getParent());
            try (OutputStream out = Files.newOutputStream(FILE)) {
                p.store(new java.io.OutputStreamWriter(out, java.nio.charset.StandardCharsets.UTF_8),
                        "jiuwei day music（新的一天清晨曲子）");
            }
        } catch (Exception e) {
            com.mojang.logging.LogUtils.getLogger().warn("[九尾晨曲] 保存配置失败：{}", e.toString());
        }
    }

    // ---------------- 事件 ----------------

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!active()) {
            return;
        }
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (!(player.level() instanceof ServerLevel level) || !isOverworld(level)) {
            return;
        }
        long day = dayOf(level);
        Long previous = LAST_DAY.put(player.getUUID(), day);
        // 本次进程第一次进世界：与原版一致，也补播一次
        if (previous == null && playOnLogin) {
            JiuweiSounds.playDayMorning(player);
        }
    }

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !active()) {
            return;
        }
        if (!(event.level instanceof ServerLevel level) || !isOverworld(level)) {
            return;
        }
        // 每 20 tick 检查一次就够（原来每 tick 都在遍历玩家）
        if (++ticker % 20 != 0) {
            return;
        }
        long day = dayOf(level);
        for (ServerPlayer player : level.players()) {
            Long previous = LAST_DAY.get(player.getUUID());
            if (previous != null && day <= previous) {
                continue;
            }
            LAST_DAY.put(player.getUUID(), day);
            JiuweiSounds.playDayMorning(player);
        }
    }

    // ---------------- 工具 ----------------

    /** 总开关 + 与 mistsubtitles 的互斥（它还在就让它播，避免两声） */
    private static boolean active() {
        return enabled && !(avoidDuplicate && ModList.get().isLoaded("mistsubtitles"));
    }

    /** 与 mistsubtitles / 天数 HUD 同一口径，免得天数跳变 */
    private static long dayOf(ServerLevel level) {
        return level.getDayTime() / 24000L + 1L;
    }

    private static boolean isOverworld(ServerLevel level) {
        return level.dimension().equals(Level.OVERWORLD);
    }
}
