package com.ziyete.jiuwei.event;

import com.mojang.logging.LogUtils;
import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.projectile.Snowball;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.common.MinecraftForge;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 投掷物自检（只在 -Djiuwei.throwtest=true 时生效），0.4.142 用：
 * t=100 清背包、发 8 个火焰弹 + 8 个雪球，正前方 8 格放两只 600 血的僵尸（无 AI），记下脚下那格方块
 * t=110 真的触发一次右键火焰弹（走 PlayerInteractEvent，跟玩家点右键同一条路）
 * t=150 火球应该已经命中爆炸：打印僵尸血量、脚下方块是否还在、周围有没有火
 * t=160 从眼睛位置朝第二只僵尸射一颗玩家雪球
 * t=190 打印第二只僵尸被扣了多少血
 * t=200 把结论写进 jiuwei_throwtest.txt
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class JiuweiThrowableTest {

    private static final org.slf4j.Logger LOG = LogUtils.getLogger();
    private static final boolean ENABLED = Boolean.getBoolean("jiuwei.throwtest");

    private static int t;
    private static Zombie fireTarget;
    private static Zombie snowTarget;
    private static BlockPos groundPos;
    private static BlockState groundBefore;
    private static final List<String> REPORT = new ArrayList<>();

    private JiuweiThrowableTest() {}

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (!ENABLED || event.phase != TickEvent.Phase.END) {
            return;
        }
        if (event.getServer().getPlayerList().getPlayers().isEmpty()) {
            return;
        }
        ServerPlayer player = event.getServer().getPlayerList().getPlayers().get(0);
        ServerLevel level = (ServerLevel) player.level();
        t++;

        switch (t) {
            case 100 -> {
                player.getInventory().clearContent();
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.FIRE_CHARGE, 8));
                Vec3 look = player.getLookAngle();
                Vec3 right = new Vec3(-look.z, 0.0D, look.x);
                fireTarget = spawnTarget(level, player.position().add(look.scale(8.0D)));
                snowTarget = spawnTarget(level, player.position().add(look.scale(8.0D)).add(right.scale(3.0D)));
                if (fireTarget != null) {
                    aimAt(player, fireTarget);
                    groundPos = fireTarget.blockPosition().below();
                    groundBefore = level.getBlockState(groundPos);
                }
                REPORT.add("准备：火焰弹目标=" + describe(fireTarget) + " 雪球目标=" + describe(snowTarget)
                        + " 脚下方块=" + (groundBefore == null ? "null" : groundBefore.getBlock().getName().getString()));
                LOG.info("[投掷测] 布置完成 火焰弹目标={} 雪球目标={} 脚下={}",
                        describe(fireTarget), describe(snowTarget),
                        groundBefore == null ? "null" : groundBefore.getBlock().getName().getString());
            }
            case 110 -> {
                ItemStack held = player.getMainHandItem();
                if (!held.is(Items.FIRE_CHARGE)) {
                    REPORT.add("火焰弹触发失败：主手不是火焰弹");
                    LOG.warn("[投掷测] 火焰弹触发失败：主手不是火焰弹");
                    break;
                }
                PlayerInteractEvent.RightClickItem ev = new PlayerInteractEvent.RightClickItem(player, InteractionHand.MAIN_HAND);
                MinecraftForge.EVENT_BUS.post(ev);
                int before = held.getCount();
                REPORT.add("右键火焰弹：取消=" + ev.isCanceled() + " 手上剩余=" + player.getMainHandItem().getCount()
                        + "（触发前 " + before + "）");
                LOG.info("[投掷测] 右键火焰弹：取消={} 剩余={}", ev.isCanceled(), player.getMainHandItem().getCount());
            }
            case 150 -> {
                boolean hurt = fireTarget != null && fireTarget.getHealth() < fireTarget.getMaxHealth();
                String fireBlock = scanFire(level, fireTarget);
                String ground = fireTarget == null ? "null" : String.valueOf(level.getBlockState(groundPos));
                REPORT.add("火球爆炸后：目标血量=" + health(fireTarget) + " 受伤=" + hurt
                        + " 脚下方块=" + ground + "（爆炸前 " + (groundBefore == null ? "" : groundBefore) + "）"
                        + " 周围火方块=" + fireBlock);
                LOG.info("[投掷测] 火球爆炸后 血量={} 受伤={} 脚下={} 火={}", health(fireTarget), hurt, ground, fireBlock);
            }
            case 160 -> {
                if (player.level().isClientSide) {
                    break;
                }
                // 现场重新放一只：避免拿 t=100 那只被炸过/被别的模组换过属性的旧目标
                Vec3 look2 = player.getLookAngle();
                Vec3 right2 = new Vec3(-look2.z, 0.0D, look2.x);
                snowTarget = spawnTarget(level, player.position().add(look2.scale(8.0D)).add(right2.scale(3.0D)));
                if (snowTarget == null) {
                    REPORT.add("雪球目标生成失败");
                    break;
                }
                Snowball snowball = new Snowball(level, player);
                Vec3 from = new Vec3(player.getX(), player.getEyeY() - 0.1D, player.getZ());
                snowball.setPos(from.x, from.y, from.z);
                Vec3 to = snowTarget.position().add(0.0D, 1.0D, 0.0D);
                Vec3 dir = to.subtract(from);
                double len = dir.length();
                snowball.shoot(dir.x / len, dir.y / len, dir.z / len, 1.6F, 0.0F);
                level.addFreshEntity(snowball);
                REPORT.add("雪球已射出：目标初始血量=" + health(snowTarget));
                LOG.info("[投掷测] 雪球已射出 目标血量={}", health(snowTarget));
            }
            case 190 -> {
                float hp = snowTarget == null ? 0.0F : snowTarget.getHealth();
                REPORT.add("雪球命中后：目标血量=" + hp + "（600 → 应扣 200，剩 400）");
                LOG.info("[投掷测] 雪球命中后 目标血量={}", hp);
            }
            case 200 -> {
                REPORT.add("结束：玩家雪球伤害口径 200，雪傀儡雪球不参与本条");
                writeReport();
                LOG.info("[投掷测] 结论已写入 jiuwei_throwtest.txt");
            }
            default -> {
            }
        }
    }

    private static Zombie spawnTarget(ServerLevel level, Vec3 at) {
        Zombie zombie = EntityType.ZOMBIE.create(level);
        if (zombie == null) {
            return null;
        }
        zombie.moveTo(at.x, at.y, at.z, 0.0F, 0.0F);
        zombie.getAttribute(Attributes.MAX_HEALTH).setBaseValue(600.0D);
        zombie.setHealth(600.0F);
        zombie.setNoAi(true);
        zombie.setPersistenceRequired();
        zombie.setInvulnerable(false);
        level.addFreshEntity(zombie);
        return zombie;
    }

    private static void aimAt(ServerPlayer player, Mob target) {
        Vec3 from = new Vec3(player.getX(), player.getEyeY(), player.getZ());
        Vec3 to = target.position().add(0.0D, 1.2D, 0.0D);
        Vec3 d = to.subtract(from);
        double horizontal = Math.sqrt(d.x * d.x + d.z * d.z);
        float yaw = (float) (Math.toDegrees(Math.atan2(d.z, d.x)) - 90.0D);
        float pitch = (float) (-Math.toDegrees(Math.atan2(d.y, horizontal)));
        player.setYRot(yaw);
        player.setXRot(pitch);
        player.setYHeadRot(yaw);
    }

    private static String scanFire(ServerLevel level, Zombie target) {
        if (target == null) {
            return "无目标";
        }
        int found = 0;
        BlockPos center = target.blockPosition();
        for (BlockPos p : BlockPos.betweenClosed(center.offset(-3, -1, -3), center.offset(3, 2, 3))) {
            if (level.getBlockState(p).is(Blocks.FIRE)) {
                found++;
            }
        }
        return found + " 处";
    }

    private static String health(Zombie z) {
        return z == null ? "null" : (z.getHealth() + "/" + z.getMaxHealth() + (z.isAlive() ? "" : "（已死）"));
    }

    private static String describe(Zombie z) {
        return z == null ? "null" : ("zombie@" + (int) z.getX() + "," + (int) z.getY() + "," + (int) z.getZ());
    }

    private static void writeReport() {
        try {
            Path out = Path.of("jiuwei_throwtest.txt");
            Files.writeString(out, String.join(System.lineSeparator(), REPORT));
            LOG.info("[投掷测] 写入 {}", out.toAbsolutePath());
        } catch (Exception e) {
            LOG.warn("[投掷测] 写文件失败", e);
        }
    }
}
