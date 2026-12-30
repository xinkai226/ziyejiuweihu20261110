package com.ziyete.jiuwei.event;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.entity.SpecialTrader;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.WanderingTrader;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 特殊流浪商人：
 * - 右键"九尾行商"直接弹商店（不给原版交易界面）
 * - 玩家站在村子里就保底刷一只（每 200 tick 检查一次）
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class JiuweiTraderEvents {

    private JiuweiTraderEvents() {}

    @SubscribeEvent
    public static void onInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.getEntity().level().isClientSide()) {
            return;
        }
        if (!(event.getTarget() instanceof WanderingTrader trader)) {
            return;
        }
        if (!SpecialTrader.isSpecial(trader)) {
            return;
        }
        event.setCanceled(true);
        if (event.getEntity() instanceof ServerPlayer player) {
            com.ziyete.jiuwei.network.JiuweiNetwork.openShop(player);
            player.displayClientMessage(net.minecraft.network.chat.Component
                    .literal("九尾行商：要什么自己挑，蛋丢了我这儿有")
                    .withStyle(net.minecraft.ChatFormatting.LIGHT_PURPLE), false);
        }
    }

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) {
            return;
        }
        if (level.getGameTime() % 200L != 0L) {
            return;
        }
        SpecialTrader.tick(level);
    }
}
