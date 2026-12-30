package com.ziyete.jiuwei.event;

import com.mojang.logging.LogUtils;
import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import com.ziyete.jiuwei.link.FoxBinding;
import com.ziyete.jiuwei.link.FoxRescue;
import com.ziyete.jiuwei.link.LinkState;
import com.ziyete.jiuwei.skill.JiuweiSkills;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 链接修复 / 九尾救援 / 天罚改天气 自检（只在 -Djiuwei.linkfixtest=true 时生效）：
 * t=200 合体后把玩家传送到 80 格外，看本体是否被拴回来
 * t=240 读本体距离与隐身状态（应已回到脚边且隐身）
 * t=250 取消链接：本体应恢复可见、回到脚边
 * t=300 清掉九尾给的不死效果，塞一枚不死图腾，打到 1 血再吃致命伤 → 应被九尾救下
 * t=340 读救援冷却（应 > 0）
 * t=400 记天气档位后放天罚 → 天气应自动转下一档
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class JiuweiLinkFixTest {

    private static final org.slf4j.Logger LOG = LogUtils.getLogger();
    private static final boolean ENABLED = Boolean.getBoolean("jiuwei.linkfixtest");

    private static int t;
    private static JiuweiFoxEntity fox;
    private static int modeBefore;

    private JiuweiLinkFixTest() {}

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
                LOG.info("[链接测] 没有九尾，中止");
                return;
            }
            LinkState.setLinked(player, true);
            player.teleportTo(player.getX() + 80.0D, player.getY(), player.getZ());
            LOG.info("[链接测] 已合体并传送到 80 格外，本体隐身={} noai={}", fox.isInvisible(), fox.isNoAi());
            return;
        }
        if (t == 240) {
            double dist = fox == null ? -1.0D
                    : Math.sqrt(fox.distanceToSqr(player.getX(), player.getY(), player.getZ()));
            LOG.info("[链接测] 合体中：本体距离={}格（应 < 3，说明被拴回脚边）隐身={}",
                    String.format("%.2f", dist), fox != null && fox.isInvisible());
            return;
        }
        if (t == 250) {
            LinkState.setLinked(player, false);
            double dist = fox == null ? -1.0D
                    : Math.sqrt(fox.distanceToSqr(player.getX(), player.getY(), player.getZ()));
            LOG.info("[链接测] 取消链接：本体存活={} 隐形={}（应 false） noai={}（应 false） 距离={}格",
                    fox != null && fox.isAlive(), fox != null && fox.isInvisible(),
                    fox != null && fox.isNoAi(), String.format("%.2f", dist));
            return;
        }
        if (t == 300) {
            // 九尾给的不死效果会先挡下来，先清掉并把补发时间推到 8 分钟后
            player.removeEffect(JiuweiMod.UNDYING.get());
            player.getPersistentData().putLong(JiuweiFoxEntity.TAG_GRACE_NEXT,
                    level.getGameTime() + JiuweiFoxEntity.GRACE_INTERVAL_TICKS);
            player.getInventory().add(new ItemStack(Items.TOTEM_OF_UNDYING));
            player.setHealth(1.0F);
            boolean hurt = player.hurt(level.damageSources().magic(), 999.0F);
            LOG.info("[链接测] 致命伤：hurt返回={} 活着={} 血量={} 图腾数={} 救援冷却={}秒",
                    hurt, player.isAlive(), player.getHealth(),
                    player.getInventory().countItem(Items.TOTEM_OF_UNDYING),
                    FoxRescue.cooldownLeft(player) / 20);
            return;
        }
        if (t == 340) {
            LOG.info("[链接测] 30 秒内再查冷却：还剩 {} 秒（应 > 0）", FoxRescue.cooldownLeft(player) / 20);
            return;
        }
        if (t == 400) {
            modeBefore = JiuweiSkills.weatherMode;
            net.minecraft.world.entity.animal.Cow target =
                    net.minecraft.world.entity.EntityType.COW.create(level);
            if (target != null) {
                net.minecraft.world.phys.Vec3 look = player.getLookAngle();
                target.moveTo(player.getX() + look.x * 6.0D, player.getY(), player.getZ() + look.z * 6.0D,
                        0.0F, 0.0F);
                target.setNoAi(true);
                level.addFreshEntity(target);
            }
            JiuweiSkills.castSmite(player);
            LOG.info("[链接测] 天罚：天气档位 {} -> {}（应 +1） 下雨={} 雷={}",
                    modeBefore, JiuweiSkills.weatherMode, level.isRaining(), level.isThundering());
            return;
        }
        if (t == 420) {
            LOG.info("[链接测] 天罚 1 秒后：档位={} levelData下雨={} 雷={}",
                    JiuweiSkills.weatherMode, level.getLevelData().isRaining(),
                    level.getLevelData().isThundering());
        }
    }
}
