package com.ziyete.jiuwei.dialogue;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import com.ziyete.jiuwei.network.JiuweiNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * 紫色怪物蛋的剧情：蛋放下的那一刻，紫夜出现在旁边，一段一段把话说完，然后散成紫雾消失。
 *
 * 节奏：每条字幕按字数长短停留 3~5 秒（60~100 tick），说完再隔 10 tick 接下一句。
 * 全部说完才消失，玩家中途死掉 / 走远 / 换维度会直接收场（演员也一起收掉）。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class PurpleEggTalk {

    /** 字幕配色：0 = 紫夜（紫），2 = 玩家（浅蓝），与服务端 DialoguePacket 的 kind 一致 */
    private static final int KIND_FOX = 0;
    private static final int KIND_PLAYER = 2;

    /** speaker 为 null 时替换成玩家自己的名字 */
    private record Line(int kind, String speaker, String text) {}

    private static final Line[] SCRIPT = new Line[] {
            new Line(KIND_FOX, "紫夜", "你知道 3-2-5 吗？或者杜鹃鸟事件吗？"),
            new Line(KIND_PLAYER, null, "不知道"),
            new Line(KIND_FOX, "紫夜", "其实和巢寄生没有什么区别。"),
            new Line(KIND_FOX, "紫夜", "要是把这样的孩子丢回它父母那边，我可不觉得它们能对自己父母多好。"),
            new Line(KIND_FOX, "紫夜", "而且这件事还很极端。"),
            new Line(KIND_FOX, "紫夜", "从前有对母子，母亲实在拿不出什么了，然后……"),
            new Line(KIND_FOX, "紫夜", "这个我估计你能猜出来什么！"),
            new Line(KIND_FOX, "紫夜", "但我说的 3-2-5 事件，其实是实验体档案外泄。"),
            new Line(KIND_FOX, "紫夜", "当时有人提醒过，不要去待着它或者什么的。"),
            new Line(KIND_FOX, "紫夜", "虽然看着很可怜，但谁家鸟（孩子）会是那样的。"),
    };

    private static final List<Session> SESSIONS = new ArrayList<>();

    private PurpleEggTalk() {}

    /** 蛋被放下的那一刻调用（服务端） */
    public static void start(ServerLevel level, BlockPos eggPos, LivingEntity placer) {
        if (!(placer instanceof ServerPlayer player)) {
            return;
        }
        // 同一个人身上同时只留一场：连着摆两个蛋，第二个不再开口
        for (Session running : SESSIONS) {
            if (running.player == player) {
                return;
            }
        }

        JiuweiFoxEntity actor = JiuweiMod.JIUWEI_FOX.get().create(level);
        if (actor == null) {
            return;
        }
        BlockPos stand = findStand(level, eggPos);
        actor.moveTo(stand.getX() + 0.5D, stand.getY(), stand.getZ() + 0.5D,
                yawTo(stand, player), 0.0F);
        actor.setVariant(1);                 // 1 = 紫夜
        actor.setNoAi(true);                 // 站着说话，不乱跑
        actor.setInvulnerable(true);
        actor.setPersistenceRequired();
        level.addFreshEntity(actor);

        // 出现：一圈紫雾 + 一声传送音
        level.sendParticles(ParticleTypes.PORTAL,
                stand.getX() + 0.5D, stand.getY() + 1.0D, stand.getZ() + 0.5D,
                36, 0.55D, 0.9D, 0.55D, 0.45D);
        level.sendParticles(ParticleTypes.WITCH,
                stand.getX() + 0.5D, stand.getY() + 1.0D, stand.getZ() + 0.5D,
                18, 0.4D, 0.7D, 0.4D, 0.02D);
        level.playSound(null, eggPos, SoundEvents.ENDERMAN_TELEPORT, SoundSource.NEUTRAL, 0.7F, 0.6F);

        SESSIONS.add(new Session(level, player, eggPos, actor, stand));
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || SESSIONS.isEmpty()) {
            return;
        }
        Iterator<Session> it = SESSIONS.iterator();
        while (it.hasNext()) {
            Session session = it.next();
            if (!session.tick()) {
                it.remove();
            }
        }
    }

    /** 一条台词按字数算停留时间：3 秒起步，最长的句子 5 秒 */
    public static int holdTicks(String text) {
        int len = text == null ? 0 : text.length();
        int extra = (int) Math.round(Math.max(0, (len - 8) * 2.0D));
        return Mth.clamp(60 + Math.min(40, extra), 60, 100);
    }

    private static final class Session {
        private final ServerLevel level;
        private final ServerPlayer player;
        private final BlockPos eggPos;
        private final JiuweiFoxEntity actor;
        private final BlockPos stand;
        private int index = 0;
        /** 出场先静 2.25 秒，让粒子散开再说话 */
        private int wait = 45;
        private boolean finished = false;

        private Session(ServerLevel level, ServerPlayer player, BlockPos eggPos,
                        JiuweiFoxEntity actor, BlockPos stand) {
            this.level = level;
            this.player = player;
            this.eggPos = eggPos;
            this.actor = actor;
            this.stand = stand;
        }

        /** 返回 false 表示这场结束（已收掉演员） */
        private boolean tick() {
            if (finished) {
                return false;
            }
            if (!actor.isAlive() || !player.isAlive() || player.level() != level) {
                return finish(false);
            }
            if (player.distanceToSqr(eggPos.getX() + 0.5D, eggPos.getY() + 0.5D, eggPos.getZ() + 0.5D) > 48.0D * 48.0D) {
                return finish(false);
            }
            pin();

            if (wait > 0) {
                wait--;
                return true;
            }
            if (index >= SCRIPT.length) {
                return finish(true);
            }

            Line line = SCRIPT[index++];
            String who = line.speaker != null ? line.speaker : player.getDisplayName().getString();
            int hold = holdTicks(line.text);
            JiuweiNetwork.sendDialogueTimed(player, who, line.text, line.kind, hold * 50L);
            wait = hold + 10;
            return true;
        }

        /** 每 tick 钉在站位上，并转头看着玩家 */
        private void pin() {
            actor.setDeltaMovement(0.0D, 0.0D, 0.0D);
            actor.moveTo(stand.getX() + 0.5D, stand.getY(), stand.getZ() + 0.5D, yawTo(stand, player), 0.0F);
        }

        private boolean finish(boolean withEffect) {
            finished = true;
            if (withEffect) {
                double x = actor.getX();
                double y = actor.getY() + 1.0D;
                double z = actor.getZ();
                level.sendParticles(ParticleTypes.PORTAL, x, y, z, 48, 0.5D, 0.85D, 0.5D, 0.35D);
                level.sendParticles(ParticleTypes.WITCH, x, y, z, 30, 0.45D, 0.75D, 0.45D, 0.02D);
                level.playSound(null, actor.blockPosition(), SoundEvents.ENDERMAN_TELEPORT,
                        SoundSource.NEUTRAL, 0.8F, 0.5F);
            }
            actor.discard();
            return false;
        }
    }

    /** 站在蛋的哪一边：优先四个水平方向，最后退到蛋上方 */
    private static BlockPos findStand(ServerLevel level, BlockPos eggPos) {
        for (Direction d : new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST}) {
            BlockPos pos = eggPos.relative(d);
            if (canStand(level, pos)) {
                return pos;
            }
        }
        return eggPos.above();
    }

    private static boolean canStand(ServerLevel level, BlockPos pos) {
        return level.isEmptyBlock(pos) && level.isEmptyBlock(pos.above()) && !level.isEmptyBlock(pos.below());
    }

    private static float yawTo(BlockPos from, ServerPlayer player) {
        double dx = player.getX() - (from.getX() + 0.5D);
        double dz = player.getZ() - (from.getZ() + 0.5D);
        return (float) (Mth.atan2(dz, dx) * (180.0D / Math.PI)) - 90.0F;
    }
}
