package com.ziyete.jiuwei.link;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * 0.6.16：PVP 总开关。
 * <p>
 * Java 版没有基岩版那种 {@code /gamerule pvp}，专用服务器只能改 server.properties 再重启，
 * 单人/局域网的那个勾也只在本次联机里生效。这里补一条可随时切换、存档记住的开关：
 * <ul>
 *   <li>有模组设置（{@code /jiuwei pvp on|off}）→ 一律以模组为准；</li>
 *   <li>{@code /jiuwei pvp reset} 之后 → 回落原版 {@link MinecraftServer#isPvpAllowed()}，
 *       专用服务器仍可用 server.properties 的 pvp 兜底。</li>
 * </ul>
 * 判定入口只走 {@link #enabled(MinecraftServer)}，九尾免伤、倒地扣秒都读这里，避免两处口径不一致。
 */
public final class PvpSwitch {

    private static final String DATA_NAME = "jiuwei_pvp";

    private PvpSwitch() {
    }

    /** 当前是否允许 PVP（模组开关优先，未设置回落原版） */
    public static boolean enabled(MinecraftServer server) {
        if (server == null) {
            return false;
        }
        Boolean mode = explicit(server);
        if (mode != null) {
            return mode;
        }
        return server.isPvpAllowed();
    }

    /** 模组自己设的值；null = 没有设置，跟随原版 */
    public static Boolean explicit(MinecraftServer server) {
        if (server == null) {
            return null;
        }
        return data(server).mode();
    }

    public static void set(MinecraftServer server, boolean on) {
        if (server == null) {
            return;
        }
        data(server).setMode(on);
        com.mojang.logging.LogUtils.getLogger().info("[PVP] 模组开关已设为 {}（立即生效，写进世界存档）", on ? "on" : "off");
    }

    /** 清掉模组设置，回落到原版 server.properties / 单人设置 */
    public static void reset(MinecraftServer server) {
        if (server == null) {
            return;
        }
        data(server).clearMode();
        com.mojang.logging.LogUtils.getLogger().info("[PVP] 模组开关已清除，回落原版 isPvpAllowed()");
    }

    /** 一行说明：现在开没开、这个值是谁定的 */
    public static String describe(MinecraftServer server) {
        boolean now = enabled(server);
        Boolean mine = explicit(server);
        String origin = mine == null
                ? "跟随原版（server.properties / 单人世界设置）"
                : "模组开关（/jiuwei pvp " + (mine ? "on" : "off") + "，可用 reset 清除）";
        return "PVP：" + (now ? "开启" : "关闭") + " · 来源：" + origin;
    }

    private static Data data(MinecraftServer server) {
        ServerLevel overworld = server.overworld();
        return overworld.getDataStorage().computeIfAbsent(Data::load, Data::new, DATA_NAME);
    }

    /** 世界级存档（world/data/jiuwei_pvp.dat），不挂在玩家身上 */
    public static class Data extends SavedData {

        /** null = 没设置，跟随原版 */
        private Boolean mode;

        public static Data load(CompoundTag tag) {
            Data data = new Data();
            if (tag.contains("mode")) {
                data.mode = tag.getBoolean("mode");
            }
            return data;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            if (mode != null) {
                tag.putBoolean("mode", mode);
            }
            return tag;
        }

        public Boolean mode() {
            return mode;
        }

        public void setMode(boolean on) {
            this.mode = on;
            setDirty();
        }

        public void clearMode() {
            this.mode = null;
            setDirty();
        }
    }
}
