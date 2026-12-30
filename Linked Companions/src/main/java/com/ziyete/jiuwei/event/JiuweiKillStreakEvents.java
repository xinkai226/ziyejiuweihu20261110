package com.ziyete.jiuwei.event;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.dialogue.FoxDialogue;
import com.ziyete.jiuwei.dialogue.KillStreak;
import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * "你真是阴魂不散啊。"：
 * 同一类生物在 90 秒内被九尾连杀 3 次，九尾说这一句。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class JiuweiKillStreakEvents {

    private JiuweiKillStreakEvents() {}

    @SubscribeEvent
    public static void onLivingDeath(LivingDeathEvent event) {
        if (event.getEntity().level().isClientSide) {
            return;
        }
        if (!(event.getSource().getEntity() instanceof JiuweiFoxEntity fox)) {
            return;
        }
        if (!(fox.getOwner() instanceof ServerPlayer owner)) {
            return;
        }
        LivingEntity dead = event.getEntity();
        if (dead instanceof net.minecraft.world.entity.player.Player) {
            return;
        }
        long now = owner.level().getGameTime();
        if (KillStreak.record(owner, dead, now)) {
            FoxDialogue.sayLine(fox, owner, KillStreak.LINE);
        }
    }

    @SubscribeEvent
    public static void onLeave(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer sp) {
            KillStreak.forget(sp.getUUID());
        }
    }
}
