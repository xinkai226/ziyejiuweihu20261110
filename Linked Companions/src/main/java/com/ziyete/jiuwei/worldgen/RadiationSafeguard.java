package com.ziyete.jiuwei.worldgen;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.command.JiuweiCommands;
import com.ziyete.jiuwei.network.JiuweiNetwork;
import com.ziyete.jiuwei.network.RadStatePacket;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Pillager;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

/**
 * 辐射区维度的兜底与驱动：
 *
 * <p>1) 界外是虚空、地面以下一直挖到 Y-64 也没有基岩，掉到 Y-20 以下就送回地图中心。
 * <p>2) 辐射圈状态机（RadiationZone）也挂在这儿推进：每 20 tick 一次，
 *    同时把当前阶段/剩余秒/半径/是否在圈里推给这个维度里的每个人。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class RadiationSafeguard {

    private static final int DANGER_Y = -20;

    private RadiationSafeguard() {}

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (!(event.player instanceof ServerPlayer player)) {
            return;
        }
        if (!player.level().dimension().equals(JiuweiCommands.RAD_DIM)) {
            return;
        }
        ServerLevel level = (ServerLevel) player.level();

        RadiationZone.tick(level);
        if (level.getGameTime() % 20L == 0L) {
            // 防护消耗 / 侵蚀结算：每秒一次
            RadiationProtection.tick(player);
            JiuweiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                    new RadStatePacket(RadiationZone.phase(), RadiationZone.remainSeconds(level),
                            RadiationZone.radius(),
                            (float) RadiationZone.centerX(), (float) RadiationZone.centerZ(),
                            RadiationZone.isInZone(player.getX(), player.getZ()),
                            RadiationZone.distToEdge(player.getX(), player.getZ()),
                            RadiationProtection.shieldSeconds(player)));
            // 辐射一开，天光跟着走：黄昏 → 午夜，辐射消退再拉回白天
            applySky(level);
            // 这个维度除了僵尸还有劫掠者小队，60 秒一批
            trySpawnRaid(level, player);
        }

        // 0.6.53：原来这里的 "y < DANGER_Y(-20) → 送回中心" 整段拿掉了。
        // 原因：玩家一离开平台还没掉到世界底部（基岩层）就被截回中心，永远掉不进虚空，
        // 也就永远看不到"抬回落脚点 + 倒地"的自救。
        // 现在掉出世界（y < 世界底部-64）全部交给 link/SafeSpot：抬回最后落脚点（必须是脚下有方块的那一列）+ 倒地。
        // 只有真掉出世界才会动他，-20 ~ 世界底部这一段就让他继续掉，不再半路传送。
    }

    /**
     * 辐射期天色：扩散这 15 分钟里从黄昏 13000 平滑推到午夜 18000，全图辐射锁在午夜；
     * 消退阶段拉回白天。静默期不碰，让维度按原版时间走。
     */
    private static void applySky(ServerLevel level) {
        int phase = RadiationZone.phase();
        if (phase == RadiationZone.PHASE_IDLE) {
            return;
        }
        long day;
        if (phase == RadiationZone.PHASE_SPREAD) {
            int remain = RadiationZone.remainSeconds(level);
            float t = 1.0F - Math.max(0.0F,
                    Math.min(1.0F, (float) remain / (float) RadiationZone.SPREAD_SEC));
            day = 13000L + (long) (t * 5000.0F);
        } else if (phase == RadiationZone.PHASE_FULL) {
            day = 18000L;
        } else {
            day = 1000L;
        }
        level.setDayTime(day);
    }

    /** 下一批劫掠者（60 秒一批，2~4 只），其中前 2 只是齐射精英 */
    private static long nextRaidTick = 0L;

    private static void trySpawnRaid(ServerLevel level, ServerPlayer player) {
        long now = level.getGameTime();
        if (now < nextRaidTick) {
            return;
        }
        nextRaidTick = now + 1200L;
        RandomSource rnd = level.random;
        int count = 2 + rnd.nextInt(3);
        for (int i = 0; i < count; i++) {
            double angle = rnd.nextDouble() * Math.PI * 2.0D;
            double dist = 18.0D + rnd.nextDouble() * 18.0D;
            double x = player.getX() + Math.cos(angle) * dist;
            double z = player.getZ() + Math.sin(angle) * dist;
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (int) x, (int) z);
            Pillager pillager = EntityType.PILLAGER.create(level);
            if (pillager == null) {
                continue;
            }
            pillager.moveTo(x, (double) y, z, rnd.nextFloat() * 360.0F, 0.0F);
            if (i < 2) {
                // 每队 2 只 RPG 掷弹兵：爆炸火球，8 秒一发
                com.ziyete.jiuwei.worldgen.RadRaider.equipRpg(pillager);
                pillager.setCustomName(Component.literal("§6RPG 掷弹兵"));
            } else {
                // 其余全带枪：0.4 秒一发、30 发"换弹"25 tick，不消耗弹药
                com.ziyete.jiuwei.worldgen.RadRaider.equipShooter(pillager);
                pillager.setCustomName(Component.literal("§c辐射枪手"));
            }
            pillager.setCustomNameVisible(true);
            level.addFreshEntity(pillager);
        }
        // 同一批再补几只僵尸由 RadSpawner 统一管（按玩家附近密度刷，不在这一批里硬塞）
    }

    private static void spawnBuffedZombie(ServerLevel level, ServerPlayer player, RandomSource rnd) {
        // 已由 RadSpawner 接管（更密的刷怪 + 圈内满装强化），这里保留空实现免得旧调用点报错
    }
}
