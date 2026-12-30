package com.ziyete.jiuwei.item;

import com.ziyete.jiuwei.link.Downed;
import com.ziyete.jiuwei.link.SquadTeams;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;
import net.minecraft.world.scores.PlayerTeam;

import java.util.ArrayList;
import java.util.List;

/**
 * 0.6.76 绿色信号枪：右键长按 2 秒消耗一支，己方全员复活。
 *
 * <ul>
 *   <li>只商人卖：$11000 / 支，九尾狐不卖，不限量</li>
 *   <li>只复活自己队里正在倒地的人；无队伍时只复活自己（自己没倒地就白烧一支）</li>
 *   <li>复活回一半血，跟着原版倒地体系走（不另开一套状态）</li>
 * </ul>
 */
public class GreenFlareItem extends Item {

    private static final int USE_TICKS = 40; // 2 秒

    public GreenFlareItem(Properties properties) {
        super(properties);
    }

    @Override
    public int getUseDuration(ItemStack stack) {
        return USE_TICKS;
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.BOW;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        player.startUsingItem(hand);
        return InteractionResultHolder.consume(player.getItemInHand(hand));
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        if (!(entity instanceof ServerPlayer player) || !(level instanceof net.minecraft.server.level.ServerLevel server)) {
            return stack;
        }
        if (player.getCooldowns().isOnCooldown(this)) {
            return stack;
        }

        List<ServerPlayer> targets = new ArrayList<>();
        PlayerTeam team = SquadTeams.teamOf(player);
        for (ServerPlayer other : server.getServer().getPlayerList().getPlayers()) {
            if (other == player) {
                if (Downed.isDowned(other)) {
                    targets.add(other);
                }
                continue;
            }
            if (team == null || SquadTeams.teamOf(other) != team) {
                continue;
            }
            if (Downed.isDowned(other)) {
                targets.add(other);
            }
        }

        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }

        // 天空里打一发绿色烟（纯表现，不依赖粒子资源）
        server.sendParticles(net.minecraft.core.particles.ParticleTypes.HAPPY_VILLAGER,
                player.getX(), player.getY() + 2.0D, player.getZ(), 40, 0.6D, 1.2D, 0.6D, 0.2D);
        server.playSound(null, player.blockPosition(), SoundEvents.FIREWORK_ROCKET_LAUNCH,
                SoundSource.PLAYERS, 1.2F, 0.8F);

        if (targets.isEmpty()) {
            player.displayClientMessage(Component.literal("己方没有正在倒地的人，这一支白烧了"), true);
            return stack;
        }
        ServerPlayer anchor = pickAnchor(player);
        for (ServerPlayer target : targets) {
            Downed.revive(target, 0.5F);
            liftToSky(target, anchor);
            target.displayClientMessage(Component.literal("绿色信号：已被己方拉了起来"), false);
        }
        player.displayClientMessage(Component.literal("己方全员复活（" + targets.size() + " 人）"), true);
        return stack;
    }

    /**
     * 复活落点：被拉起来的人从「存活队友随机一人正上方 450 格」空投下来，伞自动打开。
     *
     * <p>0.6.76 口径：落点固定在锚点水平位置的正上方 450 格；
     * 头顶那一柱要是被方块/建筑天花板堵住，就往下让，**最多让 12 格**（"12 格兜底"）。
     */
    public static void liftToSky(ServerPlayer target, ServerPlayer anchor) {
        if (anchor == null) {
            return;
        }
        net.minecraft.server.level.ServerLevel lv = anchor.serverLevel();
        int bx = net.minecraft.util.Mth.floor(anchor.getX());
        int bz = net.minecraft.util.Mth.floor(anchor.getZ());
        int top = net.minecraft.util.Mth.floor(anchor.getY()) + 450;
        top = Math.min(top, lv.getMaxBuildHeight() - 4);
        int y = top;
        for (int i = 0; i < 12; i++) {
            if (!lv.getBlockState(new net.minecraft.core.BlockPos(bx, y - i, bz)).isAir()) {
                y = y - i + 1;                      // 撞到东西：让到它上面一格
                break;
            }
        }
        target.teleportTo(lv, bx + 0.5D, y, bz + 0.5D, target.getYRot(), target.getXRot());
        com.ziyete.jiuwei.link.Parachute.forceOpen(target);
        // 黑屏 1.5 秒，盖住传送那一下的穿模
        com.ziyete.jiuwei.network.JiuweiNetwork.CHANNEL.send(
                net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> target),
                new com.ziyete.jiuwei.network.ReviveScreenPacket());
        target.displayClientMessage(Component.literal(
                "空投落点：队友正上方 · 已自动开伞"), true);
    }

    /** 锚点：队里还站着（活着且没倒地）的人随机一个；一个都没有就用自己 */
    public static ServerPlayer pickAnchor(ServerPlayer self) {
        net.minecraft.server.MinecraftServer server = self.getServer();
        if (server == null) {
            return self;
        }
        List<ServerPlayer> alive = new ArrayList<>();
        PlayerTeam team = SquadTeams.teamOf(self);
        for (ServerPlayer other : server.getPlayerList().getPlayers()) {
            if (Downed.isDowned(other) || !other.isAlive()) {
                continue;
            }
            if (other != self && (team == null || SquadTeams.teamOf(other) != team)) {
                continue;
            }
            alive.add(other);
        }
        if (alive.isEmpty()) {
            return self;
        }
        int idx = self.level().random.nextInt(alive.size());
        return alive.get(idx);
    }
}
