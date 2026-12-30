package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.JiuweiMod;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 任务光柱最终由服务端放置「原版信标（3×3 铁块 + 绿玻璃染色）」来渲染。
 *
 * 这里保留成一个空挂件：旧的自绘实现（beaconBeam 贴图 / textSeeThrough / 自带 view 矩阵）
 * 在实机上一律画不出来，留着只是每帧白算矩阵 + 每 2 秒写日志，直接停掉，别占帧时间。
 * 类名保留是为了不改动既有引用（ClientBeaconState 等）。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, value = Dist.CLIENT)
public final class QuestBeamWorldRenderer {

    private QuestBeamWorldRenderer() {}

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        // 光柱已交给原版信标，这里不做任何绘制
    }
}
