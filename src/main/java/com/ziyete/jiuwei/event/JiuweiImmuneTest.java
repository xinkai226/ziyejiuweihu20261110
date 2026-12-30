package com.ziyete.jiuwei.event;

import com.mojang.logging.LogUtils;
import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import com.ziyete.jiuwei.link.FoxBinding;
import com.ziyete.jiuwei.link.LinkState;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 无敌 / 血量 / 一只上限自检（只在 -Djiuwei.immutetest=true 时生效）：
 * t=200：未合体时玩家砍一刀 + 魔法伤害各 9999，都应当打不动
 * t=220：合体（链接）后打印玩家生命上限（应为 60），再让"怪"打狐狸 9999，应当能打死
 * t=240：打印狐狸是否已死
 * t=440：打印复活的狐狸是否回到玩家附近
 * t=460：另放一只想驯服 → 应被拒绝（未驯服）；随后 /kill 通道能杀掉它
 * t=480：打印第二只是否已被 /kill 杀掉（无敌不吃普通伤害，但吃 kill）
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class JiuweiImmuneTest {

    private static final org.slf4j.Logger LOG = LogUtils.getLogger();
    private static final boolean ENABLED = Boolean.getBoolean("jiuwei.immutetest");

    private static int t;
    private static JiuweiFoxEntity fox;
    private static JiuweiFoxEntity second;
    private static double foxX;
    private static double foxZ;

    private JiuweiImmuneTest() {}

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

        if (t == 200) {
            if (LinkState.isLinked(player)) {
                LinkState.setLinked(player, false);
            }
            fox = FoxBinding.getBound(player);
            if (fox == null) {
                fox = JiuweiMod.JIUWEI_FOX.get().create(level);
                if (fox != null) {
                    fox.moveTo(player.getX() + 2.0D, player.getY(), player.getZ(), 0.0F, 0.0F);
                    level.addFreshEntity(fox);
                    fox.tame(player);
                }
            }
            if (fox == null) {
                LOG.info("[无敌测] 没有可用的九尾，测试中止");
                return;
            }
            foxX = fox.getX();
            foxZ = fox.getZ();
            boolean playerHit = fox.hurt(level.damageSources().playerAttack(player), 9999.0F);
            float hp1 = fox.getHealth();
            boolean magicHit = fox.hurt(level.damageSources().magic(), 9999.0F);
            float hp2 = fox.getHealth();
            LOG.info("[无敌测] 未合体：玩家砍={}（应 false）血量={}；魔法伤={}（应 false）血量={}；活着={}",
                    playerHit, hp1, magicHit, hp2, fox.isAlive());
            return;
        }
        if (t == 220) {
            if (fox == null || !fox.isAlive()) {
                LOG.info("[无敌测] 狐狸已不在，跳过合体测试");
                return;
            }
            LinkState.setLinked(player, true);
            LOG.info("[无敌测] 合体后：玩家生命上限={}（应 60）", player.getMaxHealth());
            boolean monsterHit = fox.hurt(level.damageSources().magic(), 9999.0F);
            LOG.info("[无敌测] 合体后：怪物伤害={}（应 true）狐狸活着={}", monsterHit, fox.isAlive());
            return;
        }
        if (t == 240) {
            LOG.info("[无敌测] 合体后：狐狸活着={}（应为 false，已被打死等复活）", fox != null && fox.isAlive());
            return;
        }
        if (t == 440) {
            JiuweiFoxEntity revived = FoxBinding.getBound(player);
            double dist = revived == null ? -1.0D
                    : Math.sqrt(revived.distanceToSqr(player.getX(), player.getY(), player.getZ()));
            LOG.info("[无敌测] 10 秒后复活：有绑定狐狸={} 与玩家距离={}格（应 < 8）",
                    revived != null, String.format("%.2f", dist));
            LinkState.setLinked(player, false);
            return;
        }
        if (t == 460) {
            second = JiuweiMod.JIUWEI_FOX.get().create(level);
            if (second == null) {
                return;
            }
            second.moveTo(player.getX() + 3.0D, player.getY(), player.getZ(), 0.0F, 0.0F);
            level.addFreshEntity(second);
            second.tame(player);
            LOG.info("[无敌测] 第二只尝试驯服：isTame={}（应为 false，一人只能一只）", second.isTame());
            return;
        }
        if (t == 470) {
            if (second == null) {
                return;
            }
            second.kill();
            return;
        }
        if (t == 480) {
            LOG.info("[无敌测] 第二只走 /kill：活着={}（应为 false，说明无敌不免疫 kill）",
                    second != null && second.isAlive());
        }
    }
}
