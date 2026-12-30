package com.ziyete.jiuwei.event;

import com.mojang.logging.LogUtils;
import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.link.Downed;
import com.ziyete.jiuwei.link.RescueHold;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 多人长按 F 救援的真机自检（-Djiuwei.lantest=true）：一台开房（/publish），另一台进局域网。
 *
 * 流程（全部由主机服务端驱动，第二台只是“站着的人”）：
 *  1. 主机的第 1 个玩家上线后自动 /publish，把端口写进日志；
 *  2. 第二个玩家进来后，把他挪到 A 旁边 2 格、让他看向 A，每 tick 补一次 RescueHold 心跳；
 *  3. A 倒地 -> 看 progress 是否 5 秒（100 tick）救起；
 *  4. 再把 A 打倒，B 站 8 格外按住 F -> progress 必须一直是 0（3 格限制生效）；
 *  5. B 贴身但背对 A -> 同样不能救（准星判定生效）；
 *  6. 给 B 快速救援附魔书，再救一次 -> 约 40 tick（2 秒）。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class JiuweiLanTest {

    private static final org.slf4j.Logger LOG = LogUtils.getLogger();
    private static final boolean ENABLED = Boolean.getBoolean("jiuwei.lantest");

    private static int t;
    private static boolean published;
    /** 0=等第二个人 1=正常救援 2=超距 3=背对 4=快速救援 5=结束 */
    private static int stage;
    private static int stageTick;
    private static long downAt;

    private JiuweiLanTest() {}

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (!ENABLED || event.phase != TickEvent.Phase.END) {
            return;
        }
        var server = event.getServer();
        var players = server.getPlayerList().getPlayers();
        if (players.isEmpty()) {
            return;
        }
        t++;
        ServerPlayer a = players.get(0);

        if (!published) {
            published = true;
            a.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            try {
                var dispatcher = server.getCommands().getDispatcher();
                boolean hasPublish = false;
                for (var node : dispatcher.getRoot().getChildren()) {
                    if (node.getName().equals("publish")) {
                        hasPublish = true;
                    }
                }
                LOG.info("[联机测] dispatcher 里 publish 存在={} 根节点数={}", hasPublish,
                        dispatcher.getRoot().getChildren().size());
                var src = a.createCommandSourceStack().withPermission(4)
                        .withCallback((source, success, result) ->
                                LOG.info("[联机测] publish 回调：success={} result={}", success, result));
                int r1 = server.getCommands().performPrefixedCommand(src, "publish 25565");
                LOG.info("[联机测] publish 25565 返回={}", r1);
                int r2 = server.getCommands().performPrefixedCommand(src, "publish");
                LOG.info("[联机测] publish（不带端口）返回={}", r2);
            } catch (Throwable ex) {
                LOG.info("[联机测] publish 异常：{}", ex.toString());
            }
            LOG.info("[联机测] 已执行 publish 25565（固定端口），等第二个人进来…");
            return;
        }

        if (players.size() < 2) {
            if (t % 100 == 0) {
                LOG.info("[联机测] 还在等第二个人（当前 {} 人）", players.size());
            }
            return;
        }

        ServerPlayer b = players.get(1);
        if (stage == 0) {
            stage = 1;
            stageTick = 0;
            a.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            b.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            // B 站到 A 前面 2 格（面朝 A）
            b.teleportTo(a.serverLevel(), a.getX(), a.getY(), a.getZ() + 2.0D, 180.0F, 0.0F);
            LOG.info("[联机测] 两人就位：A={} B={} 距离={}", a.getName().getString(),
                    b.getName().getString(), a.distanceTo(b));
            return;
        }

        stageTick++;

        switch (stage) {
            case 1 -> {
                if (!Downed.isDowned(a) && stageTick == 10) {
                    keep(b, a);
                    Downed.enter(a);
                    downAt = t;
                    LOG.info("[联机测] A 已倒地，B 开始贴脸救（应 5 秒 = 100 tick）");
                }
                if (Downed.isDowned(a)) {
                    keep(b, a);
                    RescueHold.hold(b, a.getId());
                    if (stageTick % 20 == 0) {
                        LOG.info("[联机测] 救援进度 {}%（{} tick）", (int) (Downed.rescueProgress(a) * 100),
                                t - downAt);
                    }
                } else if (downAt > 0) {
                    LOG.info("[联机测] 正常救援成功：用时 {} tick（应 ≈100）· A 生命={}",
                            t - downAt, a.getHealth());
                    stage = 2;
                    stageTick = 0;
                    downAt = 0;
                }
            }
            case 2 -> {
                if (!Downed.isDowned(a) && stageTick == 10) {
                    // B 退到 8 格外，仍然每 tick 发 hold
                    b.teleportTo(a.serverLevel(), a.getX(), a.getY(), a.getZ() + 8.0D, 180.0F, 0.0F);
                    Downed.enter(a);
                    downAt = t;
                    LOG.info("[联机测] A 二次倒地，B 在 {} 格外按住 F（应救不了）", a.distanceTo(b));
                }
                if (stageTick > 10) {
                    RescueHold.hold(b, a.getId());
                }
                if (stageTick == 50) {
                    LOG.info("[联机测] 超距按住 F 的进度 {}%（应 0）", (int) (Downed.rescueProgress(a) * 100));
                    stage = 3;
                    stageTick = 0;
                }
            }
            case 3 -> {
                if (stageTick == 10) {
                    // B 回到贴脸，但背着 A（看向 +Z 反方向）
                    b.teleportTo(a.serverLevel(), a.getX(), a.getY(), a.getZ() + 2.0D, 0.0F, 0.0F);
                    LOG.info("[联机测] B 贴身但背对 A，按住 F（应救不了）");
                }
                if (stageTick > 10) {
                    RescueHold.hold(b, a.getId());
                }
                if (stageTick == 50) {
                    LOG.info("[联机测] 背对按住 F 的进度 {}%（应 0）", (int) (Downed.rescueProgress(a) * 100));
                    stage = 4;
                    stageTick = 0;
                }
            }
            case 4 -> {
                if (stageTick == 10) {
                    // 快速救援改成铭刻书：直接铭刻给 B（不再靠手上的附魔书）
                    com.ziyete.jiuwei.link.ArmorPlates.applyBook(b,
                            com.ziyete.jiuwei.item.UpgradeBookItem.Kind.QUICKRESCUE);
                    keep(b, a);
                    if (!Downed.isDowned(a)) {
                        Downed.enter(a);
                    }
                    a.getPersistentData().putInt(Downed.TAG_PROGRESS, 0);
                    downAt = t;
                    LOG.info("[联机测] 已给 B 快速救援附魔书（主手）并重置进度，开始 2 秒救援");
                }
                if (stageTick > 10) {
                    keep(b, a);
                    RescueHold.hold(b, a.getId());
                }
                if (stageTick == 60) {
                    boolean still = Downed.isDowned(a);
                    LOG.info("[联机测] 快速救援 50 tick 后：还倒地={} 进度={}%（应已救起，约 40 tick 内）",
                            still, (int) (Downed.rescueProgress(a) * 100));
                    if (still) {
                        Downed.revive(a, 0.3F);
                    }
                    stage = 5;
                }
            }
            default -> {
            }
        }
    }

    /** 让 B 贴着 A 站好，并看向 A（模拟准星对准） */
    private static void keep(ServerPlayer b, ServerPlayer a) {
        if (b.distanceTo(a) > 2.5D) {
            b.teleportTo(a.serverLevel(), a.getX(), a.getY(), a.getZ() + 2.0D, 180.0F, 0.0F);
        }
        Vec3 eye = a.getEyePosition();
        b.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, eye);
    }
}
