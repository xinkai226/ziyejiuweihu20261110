package com.ziyete.jiuwei.worldgen;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * 辐射圈状态落盘：服务器重启后接着上一轮的阶段继续，而不是从新的静默期重来。
 * 存在辐射维度自己的 data 里（jiuwei_rad_zone.dat）。
 */
public class RadZoneData extends SavedData {

    private static final String KEY = "jiuwei_rad_zone";

    public int phase = 0;
    public long phaseStart = 0L;
    public long phaseEnd = 0L;
    public float radius = RadiationZone.SOURCE_R;
    public double centerX = 0.0D;
    public double centerZ = 0.0D;
    /** 这一轮"打完了"：图里最后一个人走了，下次进场按新一轮重建 */
    public boolean mapDead = false;
    /** 这张图有没有被人进过：没人进过就不算"打完"，免得刚创建就被标死 */
    public boolean visited = false;
    /** 第几轮：每重建一次 +1，地形哈希混它，新生成的街区布局就换一套 */
    public int round = 0;

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putInt("phase", phase);
        tag.putLong("phaseStart", phaseStart);
        tag.putLong("phaseEnd", phaseEnd);
        tag.putFloat("radius", radius);
        tag.putDouble("centerX", centerX);
        tag.putDouble("centerZ", centerZ);
        tag.putBoolean("mapDead", mapDead);
        tag.putBoolean("visited", visited);
        tag.putInt("round", round);
        return tag;
    }

    public static RadZoneData load(CompoundTag tag) {
        RadZoneData data = new RadZoneData();
        data.phase = tag.getInt("phase");
        data.phaseStart = tag.getLong("phaseStart");
        data.phaseEnd = tag.getLong("phaseEnd");
        data.radius = tag.getFloat("radius");
        data.centerX = tag.getDouble("centerX");
        data.centerZ = tag.getDouble("centerZ");
        data.mapDead = tag.getBoolean("mapDead");
        data.visited = tag.getBoolean("visited");
        data.round = tag.getInt("round");
        return data;
    }

    public static RadZoneData get(ServerLevel level) {
        RadZoneData data = level.getDataStorage().computeIfAbsent(RadZoneData::load, RadZoneData::new, KEY);
        // 0.6.8：维度自己的 dat 可能没落盘（实测就是这么丢的），轮次再从主世界的镜像里取一次大的，
        // 保证"这张图打过了"这件事跨重启不会忘 —— 否则永远回到第 0 轮那片旧地图。
        int mirror = RadRoundStore.read(level.getServer());
        if (mirror > data.round) {
            data.round = mirror;
            data.setDirty(true);
        }
        return data;
    }
}
