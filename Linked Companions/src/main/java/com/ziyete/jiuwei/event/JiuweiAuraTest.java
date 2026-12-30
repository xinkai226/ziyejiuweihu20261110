package com.ziyete.jiuwei.event;

import com.mojang.logging.LogUtils;
import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import com.ziyete.jiuwei.link.FoxBinding;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 九尾光环自检（只在 -Djiuwei.auratest=true 时生效）：
 * t=150 在玩家旁 3 格放一只绑定九尾
 * t=200 读夜视（应在）+ 九尾发光标记（应 true）
 * t=220 把九尾挪到 20 格外
 * t=250 读夜视剩余（应 <= 3 秒）
 * t=330 读夜视（应已消失）
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class JiuweiAuraTest {

    private static final org.slf4j.Logger LOG = LogUtils.getLogger();
    private static final boolean ENABLED = Boolean.getBoolean("jiuwei.auratest");

    private static int t;
    private static JiuweiFoxEntity fox;

    private JiuweiAuraTest() {}

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (!ENABLED || event.phase != TickEvent.Phase.END) {
            return;
        }
        if (event.getServer().getPlayerList().getPlayers().isEmpty()) {
            return;
        }
        t++;
        ServerPlayer player = event.getServer().getPlayerList().getPlayers().get(0);
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }

        if (t == 150) {
            fox = FoxBinding.getBound(player);
            if (fox == null) {
                fox = JiuweiMod.JIUWEI_FOX.get().create(level);
                if (fox != null) {
                    fox.moveTo(player.getX() + 3.0D, player.getY(), player.getZ(), 0.0F, 0.0F);
                    level.addFreshEntity(fox);
                    fox.tame(player);
                    // 测试期间别让它跟着飞，否则"出范围"根本测不出来
                    fox.setOrderedToSit(true);
                    fox.setNoAi(true);
                }
            }
        }

        if (t == 200) {
            if (fox == null) {
                LOG.info("[光环测] 没有九尾，中止");
                return;
            }
            MobEffectInstance nv = player.getEffect(MobEffects.NIGHT_VISION);
            LOG.info("[光环测] 距九尾={} 格 夜视={}秒 九尾发光={}",
                    String.format("%.1f", fox.distanceTo(player)),
                    nv == null ? "无" : String.valueOf(nv.getDuration() / 20),
                    fox.hasGlowingTag());
        }

        if (t == 220 && fox != null) {
            // 九尾自己会飞着追人，把它挪走没用；反过来把玩家传送出 40 格
            player.teleportTo(player.getX() + 200.0D, player.getY(), player.getZ());
            LOG.info("[光环测] 已把玩家传送到九尾 200 格外");
        }

        if (t == 250) {
            MobEffectInstance nv = player.getEffect(MobEffects.NIGHT_VISION);
            LOG.info("[光环测] 出范围 1.5 秒后：距九尾={} 格 夜视={}",
                    fox == null ? "?" : String.format("%.1f", fox.distanceTo(player)),
                    nv == null ? "无" : (nv.getDuration() / 20 + "秒"));
        }

        if (t == 330) {
            MobEffectInstance nv = player.getEffect(MobEffects.NIGHT_VISION);
            LOG.info("[光环测] 出范围 5.5 秒后：距九尾={} 格 夜视={}（应已消失）",
                    fox == null ? "?" : String.format("%.1f", fox.distanceTo(player)),
                    nv == null ? "无" : (nv.getDuration() / 20 + "秒"));
        }
    }
}
