package com.ziyete.jiuwei.event;

import com.mojang.logging.LogUtils;
import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;

/**
 * 九尾"主动攻击 + 寻路"自检（-Djiuwei.comptest=true）：
 *
 * A 段（t=80 到 t=250）：主人故意站到 25 格外，九尾旁边 6 格放一只不动的高血僵尸。
 *   旧的 goal 顺序里 FollowOwnerGoal(2) 比 MeleeAttackGoal(3) 优先级高，而原版
 *   FollowOwnerGoal.canUse() 并不看 getTarget()，所以九尾会扭头跑去跟主人、完全不打怪。
 *   现在近战排在跟主人前面，应该会先去打僵尸、距离明显缩短。
 *
 * B 段（t=270 到 t=430）：僵尸放到 4 格高的石柱顶上（地面够不着），
 *   九尾应该升空（noGravity=true）扑上去，而不是在柱子底下转圈。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class JiuweiCompanionTest {

    private static final Logger LOG = LogUtils.getLogger();
    private static final boolean ENABLED = Boolean.getBoolean("jiuwei.comptest");

    private static int t;
    private static JiuweiFoxEntity FOX;
    private static Mob GROUND;
    private static Mob PILLAR;
    private static double groundStartDist = -1.0D;
    private static double pillarStartDist = -1.0D;
    private static double pillarGroundY = 0.0D;

    private JiuweiCompanionTest() {}

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (!ENABLED || event.phase != TickEvent.Phase.END) {
            return;
        }
        if (event.getServer().getPlayerList().getPlayers().isEmpty()) {
            return;
        }
        t++;
        ServerPlayer p = event.getServer().getPlayerList().getPlayers().get(0);
        ServerLevel level = p.serverLevel();

        switch (t) {
            case 80 -> setupA(p, level);
            case 130, 180, 230 -> {
                sweep(level);
                logA("A");
            }
            case 250 -> {
                double now = FOX == null || GROUND == null ? 999.0D : FOX.distanceTo(GROUND);
                boolean ok = now <= 3.0D;
                LOG.info("[同伴] A 段结论：初始 {} 格 -> 现在 {} 格 · 锁定={} · 判定={}",
                        fmt(groundStartDist), fmt(now),
                        FOX == null || FOX.getTarget() == null ? "无" : FOX.getTarget().getType().toShortString(),
                        ok ? "通过（会主动打）" : "不通过（还是不打）");
                if (GROUND != null) {
                    GROUND.discard();
                }
            }
            case 270 -> setupB(p, level);
            case 290, 320, 370, 420 -> {
                sweep(level);
                logB("B");
            }
            case 440 -> {
                double now = FOX == null || PILLAR == null ? 999.0D : FOX.distanceTo(PILLAR);
                double climb = FOX == null ? 0.0D : FOX.getY() - pillarGroundY;
                boolean ok = now <= 3.5D && climb >= 2.0D;
                LOG.info("[同伴] B 段结论：爬升 {} 格 · 到柱顶怪 {} 格 · 判定={}",
                        fmt(climb), fmt(now),
                        ok ? "通过（会飞上去）" : "不通过（够不着就放弃了）");
            }
            case 470 -> {
                if (FOX != null) {
                    FOX.discard();
                }
                if (PILLAR != null) {
                    PILLAR.discard();
                }
                LOG.info("[同伴] 自检结束，已清理测试生物");
            }
            default -> { }
        }
    }

    private static void setupA(ServerPlayer p, ServerLevel level) {
        p.setInvulnerable(true);
        JiuweiFoxEntity fox = JiuweiMod.JIUWEI_FOX.get().create(level);
        if (fox == null) {
            LOG.info("[同伴] 九尾生成失败");
            return;
        }
        fox.moveTo(p.getX() + 2.0D, p.getY(), p.getZ(), 0.0F, 0.0F);
        fox.tame(p);
        level.addFreshEntity(fox);
        FOX = fox;

        Mob zombie = EntityType.ZOMBIE.create(level);
        if (zombie != null) {
            zombie.moveTo(fox.getX() + 6.0D, fox.getY(), fox.getZ(), 0.0F, 0.0F);
            zombie.setInvulnerable(true);    // 三击必杀会把它秒了，测试期间不许死
            zombie.setNoAi(true);            // 站着当靶子，方便量距离变化
            zombie.setPersistenceRequired();
            zombie.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH)
                    .setBaseValue(500.0D);
            zombie.setHealth(500.0F);
            level.addFreshEntity(zombie);
            GROUND = zombie;
        }
        // 主人挪到 25 格外：旧代码这里九尾会扭头去跟主人，压根不打怪
        p.teleportTo(level, p.getX() + 25.0D, p.getY(), p.getZ(), p.getYRot(), p.getXRot());
        groundStartDist = FOX.distanceTo(GROUND);
        LOG.info("[同伴] A 段布置：九尾=({},{},{}) 僵尸=({},{},{}) 主人距九尾={} 格 · 初始距离={} 格",
                fmt(fox.getX()), fmt(fox.getY()), fmt(fox.getZ()),
                fmt(GROUND.getX()), fmt(GROUND.getY()), fmt(GROUND.getZ()),
                fmt(FOX.distanceTo(p)), fmt(groundStartDist));
    }

    private static void logA(String tag) {
        if (FOX == null) {
            return;
        }
        LOG.info("[同伴] {} 段：目标={} 距怪={} 格 · 九尾位置=({},{},{}) · 导航中={} · 贴地={}",
                tag,
                FOX.getTarget() == null ? "无" : FOX.getTarget().getType().toShortString(),
                GROUND == null ? "-" : fmt(FOX.distanceTo(GROUND)),
                fmt(FOX.getX()), fmt(FOX.getY()), fmt(FOX.getZ()),
                !FOX.getNavigation().isDone(), FOX.onGround());
    }

    private static void setupB(ServerPlayer p, ServerLevel level) {
        if (FOX == null) {
            return;
        }
        FOX.setTarget(null);
        BlockPos base = BlockPos.containing(FOX.getX() + 8.0D, FOX.getY(), FOX.getZ());
        for (int i = 0; i < 4; i++) {
            level.setBlockAndUpdate(base.above(i), Blocks.STONE.defaultBlockState());
        }
        Mob zombie = EntityType.ZOMBIE.create(level);
        if (zombie != null) {
            zombie.moveTo(base.getX() + 0.5D, base.getY() + 4.0D, base.getZ() + 0.5D, 0.0F, 0.0F);
            zombie.setNoAi(true);
            zombie.setNoGravity(false);
            zombie.setInvulnerable(true);
            zombie.setPersistenceRequired();
            zombie.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH)
                    .setBaseValue(500.0D);
            zombie.setHealth(500.0F);
            level.addFreshEntity(zombie);
            PILLAR = zombie;
        }
        pillarGroundY = FOX.getY();
        pillarStartDist = FOX.distanceTo(PILLAR);
        LOG.info("[同伴] B 段布置：柱顶怪 y={} 九尾 y={} · 初始距离={} 格 · 高差={} 格",
                fmt(PILLAR.getY()), fmt(FOX.getY()), fmt(pillarStartDist),
                fmt(PILLAR.getY() - FOX.getY()));
    }

    /** B 段清场：测试世界里本来就会刷怪，不清掉的话九尾会转头去追更近的，量不准 */
    private static void sweep(ServerLevel level) {
        if (FOX == null) {
            return;
        }
        for (Mob mob : level.getEntitiesOfClass(Mob.class, FOX.getBoundingBox().inflate(40.0D),
                m -> m != FOX && m != PILLAR && m != GROUND)) {
            mob.discard();
        }
        if (PILLAR != null) {
            PILLAR.setInvulnerable(true);   // 防"三击必杀"在测完之前把它秒了
        }
    }

    private static void logB(String tag) {
        if (FOX == null || PILLAR == null) {
            return;
        }
        LOG.info("[同伴] {} 段：目标={} 距怪={} 格 · 九尾 y={}（爬升 {}） · 无重力={} · 导航中={}",
                tag,
                FOX.getTarget() == null ? "无" : FOX.getTarget().getType().toShortString(),
                fmt(FOX.distanceTo(PILLAR)), fmt(FOX.getY()), fmt(FOX.getY() - pillarGroundY),
                FOX.isNoGravity(), !FOX.getNavigation().isDone());
    }

    private static String fmt(double value) {
        return String.format(java.util.Locale.ROOT, "%.2f", value);
    }
}
