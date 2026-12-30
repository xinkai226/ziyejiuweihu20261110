package com.ziyete.jiuwei.worldgen;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * 辐射图"第几轮"的**全局**存档。
 *
 * <p><b>为什么需要它（0.6.8 实测发现的问题）</b>：轮次原来只存在辐射维度自己的
 * {@code jiuwei_rad_zone.dat} 里。实机存档里这个文件根本不存在（维度 data 目录只有
 * 别的模组的 dat），于是每次进游戏 {@link RadZoneData#get} 都从 0 重新开始：
 * 第 0 轮的地盘永远是同一片坐标，玩家进图看到的还是最早那张旧图（旧的室内、旧的门、
 * 旧的地面），"打完换图 / 室内箱子 / 楼梯 / 雾"这些后来加的东西当然看不到。
 *
 * <p>现在把轮次额外镜像一份到**主世界**的存档数据（主世界一定会被保存），
 * 读的时候取两份里更大的那个。镜像丢了也不影响玩，只是回退到维度那份。
 */
public final class RadRoundStore extends SavedData {

    private static final String KEY = "jiuwei_rad_round";

    public int round = -1;

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putInt("round", round);
        return tag;
    }

    public static RadRoundStore load(CompoundTag tag) {
        RadRoundStore s = new RadRoundStore();
        s.round = tag.getInt("round");
        return s;
    }

    private static RadRoundStore get(MinecraftServer server) {
        if (server == null) {
            return null;
        }
        ServerLevel overworld = server.overworld();
        if (overworld == null) {
            return null;
        }
        return overworld.getDataStorage().computeIfAbsent(RadRoundStore::load, RadRoundStore::new, KEY);
    }

    /** 读出镜像轮次；没有就返回 -1 */
    public static int read(MinecraftServer server) {
        try {
            RadRoundStore s = get(server);
            return s == null ? -1 : s.round;
        } catch (Throwable t) {
            return -1;
        }
    }

    /** 写入镜像轮次（只往大的走，避免旧存档把轮次拉回去） */
    public static void publish(MinecraftServer server, int round) {
        try {
            RadRoundStore s = get(server);
            if (s == null || s.round >= round) {
                return;
            }
            s.round = round;
            s.setDirty(true);
        } catch (Throwable ignored) {
        }
    }
}
