package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.client.ui.JiuweiEnchantScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 客户端交互入口：
 * - 潜行 + 手持狐铃右键附魔台 -> 打开「九尾铭刻」升级界面（原版附魔不受影响）
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class JiuweiClientEvents {

    private JiuweiClientEvents() {}

    @SubscribeEvent
    public static void onClientTick(net.minecraftforge.event.TickEvent.ClientTickEvent event) {
        if (event.phase == net.minecraftforge.event.TickEvent.Phase.END) {
            // 拉弓 / 弩装填：本地玩家的剩余 tick 也要跟着扣，否则动画和蓄力条不动
            QuickReloadClient.tick();
            // 强化枪的弹匣容量：客户端这份 GunData 也要跟着改，不然 107 发时按 R 不给换弹
            GunCapacityClient.tick();
            // 进场地名卡：检测刚进世界 + 计时淡出
            JiuweiIntroCardHud.tick();
            // 辐射区：进图压渲染距离，出来还原（否则新区块生成把整合服务端拖死）
            RadViewTune.tick();
            // 冰九尾细雪浮游：玩家移动由客户端拍板，这条必须在客户端跑
            PowderSnowSwim.tick();
            // 区域技能（暴风雪·域 / 雷爆区）：雪幕、压天、冷冻条数据
            AreaZoneClient.tick();
        }
    }

    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!event.getLevel().isClientSide()) {
            return;
        }
        if (!event.getEntity().isShiftKeyDown()) {
            return;
        }
        if (!event.getItemStack().is(JiuweiMod.FOX_BELL.get())) {
            return;
        }
        if (!event.getLevel().getBlockState(event.getPos()).is(Blocks.ENCHANTING_TABLE)) {
            return;
        }
        Minecraft.getInstance().setScreen(new JiuweiEnchantScreen());
        event.setUseBlock(Event.Result.DENY);
        event.setUseItem(Event.Result.DENY);
        event.setCanceled(true);
    }
}