package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.command.JiuweiCommands;
import net.minecraft.client.Minecraft;

/**
 * 进辐射维度时临时把渲染距离压下来（0.6.9 新增）。
 *
 * <p>0.6.8 实机日志的病根就在这里：这个维度的区块生成极贵（576 高 + 楼体 + 竖井矿洞），
 * 玩家一传送，客户端按 12 格渲染距离一口气要几百块新区块，整合服务端主线程被生成任务塞满，
 * 整整 64 秒只走了不到 20 tick —— 表现就是"卡在上空不下降、按空格没反应、地上一片黑"。
 *
 * <p>进图后把渲染距离压到 4（97 块），出来立刻还原。渲染距离改小只是少看远处，
 * 不会影响任何玩法数据。
 */
public final class RadViewTune {

    /** 进辐射区时的渲染距离（区块） */
    private static final int INSIDE_RD = 4;

    private static boolean inside = false;
    private static int savedRd = -1;

    private RadViewTune() {}

    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            if (inside) {
                restore(mc);
                inside = false;
            }
            return;
        }
        boolean now = mc.level.dimension().equals(JiuweiCommands.RAD_DIM);
        if (now == inside) {
            return;
        }
        inside = now;
        if (now) {
            if (savedRd < 0) {
                savedRd = mc.options.renderDistance().get();
            }
            int target = Math.min(savedRd, INSIDE_RD);
            mc.options.renderDistance().set(target);
            if (mc.levelRenderer != null) {
                mc.levelRenderer.allChanged();
            }
            com.mojang.logging.LogUtils.getLogger().info(
                    "[视角] 进辐射区，渲染距离 {} → {}（出图还原）", savedRd, target);
        } else {
            restore(mc);
        }
    }

    private static void restore(Minecraft mc) {
        if (savedRd < 0) {
            return;
        }
        mc.options.renderDistance().set(savedRd);
        if (mc.levelRenderer != null) {
            mc.levelRenderer.allChanged();
        }
        com.mojang.logging.LogUtils.getLogger().info("[视角] 离开辐射区，渲染距离还原为 {}", savedRd);
        savedRd = -1;
    }
}
