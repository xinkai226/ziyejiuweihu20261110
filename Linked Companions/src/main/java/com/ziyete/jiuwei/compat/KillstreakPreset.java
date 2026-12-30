package com.ziyete.jiuwei.compat;

import net.minecraftforge.fml.loading.FMLPaths;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 连杀模组"配置预设守卫"的 Forge 入口。
 *
 * <p>解决一个很现实的问题：之前是手工去改它那两个 toml，
 * 一旦重装模组、删了 config 目录、或者它自己把配置重新生成，那些值就全回去了。
 * 现在每次启动都由我们自动维护一次：第一次记下原值当基线，之后按"基线 × 倍数"写目标值，
 * 值已经等于目标就一个字不动（幂等，不会越改越大）。真正的算法在
 * {@link KillstreakPresetCore}，这里只负责找路径。
 */
public final class KillstreakPreset {

    private static final String BASELINE = "jiuwei-ks-baseline.txt";
    private static final String CLIENT_TOML = "killstreakcod-client.toml";
    private static final String SERVER_TOML = "killstreakcod-server.toml";

    private KillstreakPreset() {}

    /** 启动时调用（构造期一次、common setup 再一次）；异常全部吞掉，绝不影响开局 */
    public static void applyOnLaunch() {
        try {
            Path cfg = FMLPaths.CONFIGDIR.get();
            if (!Files.isDirectory(cfg)) {
                return;
            }
            KillstreakPresetCore.apply(
                    cfg.resolve(CLIENT_TOML),
                    cfg.resolve(SERVER_TOML),
                    cfg.resolve(BASELINE),
                    KillstreakPowerKnobs.damageFactor());
        } catch (Throwable ignored) {
        }
    }
}
