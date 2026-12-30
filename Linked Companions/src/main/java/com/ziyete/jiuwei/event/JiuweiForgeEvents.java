package com.ziyete.jiuwei.event;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.dialogue.FoxDialogue;
import com.ziyete.jiuwei.dialogue.JiuweiLines;
import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.List;

/**
 * 全局事件：
 * - 玩家首次进入世界自动赠送一枚九尾刷怪蛋（放下去即绑定）
 * - 不死图腾效果挡致命伤（消耗效果、回一点血、放图腾粒子）
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class JiuweiForgeEvents {

    private static final String EGG_GIVEN_TAG = "jiuwei:egg_given";

    /** 连杀模组（killstreakcod）的系统解锁标签：它的 StreakAccess.require 只认这个 tag
     *  或背包里的"连杀奖励终端"物品，创造模式以外的玩家两样都没有就会弹"无法访问"。 */
    private static final String KILLSTREAK_UNLOCK_TAG = "killstreakcod.system_unlocked";

    private JiuweiForgeEvents() {}

    /**
     * 开服清场：
     * - 以前自测留下的"靶子牛"（tag jiuwei_dummy）全部删掉，不然一进世界就一堆牛跟着跑
     * - 没被驯服的九尾也删掉（本模组禁止自然生成，剩下的只能是测试残留）
     * 已经绑定给玩家的九尾不受影响。
     */
    @SubscribeEvent
    public static void onServerStarted(net.minecraftforge.event.server.ServerStartedEvent event) {
        net.minecraft.world.phys.AABB all = new net.minecraft.world.phys.AABB(
                -3.0E7D, -256.0D, -3.0E7D, 3.0E7D, 512.0D, 3.0E7D);
        int removedCows = 0;
        int removedFoxes = 0;
        for (ServerLevel level : event.getServer().getAllLevels()) {
            for (net.minecraft.world.entity.animal.Cow cow
                    : level.getEntitiesOfClass(net.minecraft.world.entity.animal.Cow.class, all,
                    c -> c.getTags().contains("jiuwei_dummy"))) {
                cow.discard();
                removedCows++;
            }
            for (JiuweiFoxEntity fox : level.getEntitiesOfClass(JiuweiFoxEntity.class, all,
                    f -> !f.isTame() && !f.isPersistenceRequired())) {
                fox.discard();
                removedFoxes++;
            }
        }
        if (removedCows > 0 || removedFoxes > 0) {
            com.mojang.logging.LogUtils.getLogger().info(
                    "[清理] 已移除自测靶子牛 {} 只、未驯服九尾 {} 只", removedCows, removedFoxes);
        }
        // 辐射图：把不属于"当前轮"的旧地形文件删掉（换地盘策略留下的历史区块，
        // 这时没人进过这个维度、RegionFile 没有句柄，删得干净）
        int radFiles = com.ziyete.jiuwei.worldgen.RadMapReset.cleanupOnStartup(event.getServer());
        if (radFiles > 0) {
            com.mojang.logging.LogUtils.getLogger().info(
                    "[辐射图] 启动清理：已删除旧轮次地形文件 {} 个", radFiles);
        }
    }

    /**
     * 辐射维度里点床 = 炸（和下界一个规矩）。
     *
     * <p>维度类型里 {@code bed_works} 已经是 false，原版本来就会炸；
     * 这里再拦一道，是为了防止哪天维度 json 被换回默认值、或者别的模组插了床的交互。
     */
    @SubscribeEvent
    public static void onBedUse(net.minecraftforge.event.entity.player.PlayerInteractEvent.RightClickBlock event) {
        if (event.getLevel().isClientSide()) {
            return;
        }
        if (!event.getLevel().dimension()
                .equals(com.ziyete.jiuwei.command.JiuweiCommands.RAD_DIM)) {
            return;
        }
        net.minecraft.world.level.block.state.BlockState state = event.getLevel().getBlockState(event.getPos());
        if (!(state.getBlock() instanceof net.minecraft.world.level.block.BedBlock)) {
            return;
        }
        event.setCanceled(true);
        net.minecraft.core.BlockPos pos = event.getPos();
        if (state.getValue(net.minecraft.world.level.block.BedBlock.PART)
                == net.minecraft.world.level.block.state.properties.BedPart.HEAD) {
            pos = pos.relative(state
                    .getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING)
                    .getOpposite());
        }
        event.getLevel().explode(null, pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D,
                5.0F, net.minecraft.world.level.Level.ExplosionInteraction.BLOCK);
        if (event.getEntity() instanceof ServerPlayer player) {
            player.displayClientMessage(Component.literal("§c这个维度不能睡觉，床炸了"), true);
        }
    }

    /**
     * 辐射维度里的怪物不晒太阳着火。
     *
     * <p>那个维度没有云、天光直射（维度类型里 has_skylight=true、ambient_light=0），
     * 僵尸/小白白天会一路燃着走 —— 用户截图里那几个橙色的就是烧着的怪。
     * 这里在实体 tick 时把火清掉：只处理辐射维度、地图内、y>=60（地面以上）、
     * 且身上正着火 / 晒着太阳的怪物，其它维度与地形一律不碰。
     */
    @SubscribeEvent
    public static void onLivingTick(net.minecraftforge.event.entity.living.LivingEvent.LivingTickEvent event) {
        LivingEntity living = event.getEntity();
        if (!(living instanceof net.minecraft.world.entity.monster.Monster mob)) {
            return;
        }
        if (!(mob.level() instanceof ServerLevel level)) {
            return;
        }
        if (!level.dimension().equals(com.ziyete.jiuwei.command.JiuweiCommands.RAD_DIM)) {
            return;
        }
        int ox = com.ziyete.jiuwei.worldgen.RadiationChunkGenerator.originX();
        double lx = mob.getX() - ox;
        double lz = mob.getZ() - com.ziyete.jiuwei.worldgen.RadiationChunkGenerator.originZ();
        if (lx < -384.0D || lx > 384.0D || lz < -384.0D || lz > 384.0D) {
            return;
        }
        if (mob.getRemainingFireTicks() > 0) {
            mob.setRemainingFireTicks(0);
        }
        // 每 200 tick 补一次抗火，免得哪天被岩浆点着又烧起来
        if (!mob.hasEffect(net.minecraft.world.effect.MobEffects.FIRE_RESISTANCE)
                && level.getGameTime() % 200L == 0L) {
            mob.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                    net.minecraft.world.effect.MobEffects.FIRE_RESISTANCE, 400, 0, false, false));
        }
    }

    /** 首次进服/进存档赠送九尾蛋，每个玩家只给一次（NBT 持久化） */    @SubscribeEvent
    public static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (Boolean.getBoolean("jiuwei.autotest")) {
            prepareAutoTest(player);
        }
        // 上次选的 YSM 服装重新套上
        com.ziyete.jiuwei.link.Dress.applyStored(player);
        // 绑定记录还在、狐狸却不见了：补个复活倒计时
        com.ziyete.jiuwei.link.FoxRevive.checkOnLogin(player);
        // 面板要显示的 AI 设置
        com.ziyete.jiuwei.network.JiuweiNetwork.sendAiSync(player);
        // 形态同步：把这名玩家（以及所有在线玩家）的九尾形态推一遍，别人才能看见谁变了身
        if (player.getServer() != null) {
            for (ServerPlayer online : player.getServer().getPlayerList().getPlayers()) {
                com.ziyete.jiuwei.network.JiuweiNetwork.sendForm(online);
            }
        }
        // 开局出生方式：第一次进世界问一次（自检进程不弹，免得挡着自动化）
        if (!Boolean.getBoolean("jiuwei.autotest")) {
            com.ziyete.jiuwei.link.SpawnChoice.ask(player);
        }
        // 连杀奖励的系统解锁：装了连杀模组就补上它的解锁标签（幂等，已有就不动）。
        // 不加这一步，生存模式使用任何连杀奖励都会被它的 StreakAccess 判成"无法访问"，
        // 只有创造模式例外（它直接按 isCreative 放行）。
        if (net.minecraftforge.fml.ModList.get().isLoaded("killstreakcod")
                && !player.getTags().contains(KILLSTREAK_UNLOCK_TAG)) {
            player.addTag(KILLSTREAK_UNLOCK_TAG);
        }
        // 九尾蛋改成"登录后延迟发"（和开局补给同批）：
        // CustomStartingGear 这类模组在登录事件里会 clearContent() 清空整个背包，
        // 登录瞬间发的蛋会被它抹掉。自检进程需要立刻拿到，这里直发。
        if (Boolean.getBoolean("jiuwei.autotest")) {
            giveEggIfFirst(player);
        }
    }

    /** 送上第一枚九尾蛋（幂等，标记写在玩家持久化 NBT） */
    public static void giveEggIfFirst(ServerPlayer player) {
        CompoundTag data = player.getPersistentData();
        if (data.getBoolean(EGG_GIVEN_TAG)) {
            return;
        }
        data.putBoolean(EGG_GIVEN_TAG, true);
        ItemStack egg = new ItemStack(JiuweiMod.JIUWEI_FOX_SPAWN_EGG.get());
        if (!player.getInventory().add(egg)) {
            player.drop(egg, false);
        }
        player.displayClientMessage(Component.literal("九尾送了你一枚蛋，放下它就属于你")
                .withStyle(ChatFormatting.AQUA), false);
        com.mojang.logging.LogUtils.getLogger().info(
                "[九尾蛋] 首登赠送：{}", player.getName().getString());
    }

    /** 蛋是不是已经发过了 */
    public static boolean eggGiven(ServerPlayer player) {
        return player.getPersistentData().getBoolean(EGG_GIVEN_TAG);
    }

    /** 有人开始跟踪某玩家（进视野/进服），把被跟踪者的形态补发给这个观察者 */
    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getTarget() instanceof ServerPlayer target
                && event.getEntity() instanceof ServerPlayer viewer) {
            com.ziyete.jiuwei.network.JiuweiNetwork.sendFormTo(target, viewer);
        }
    }

    /** 自测准备：塞一只已驯服的九尾在玩家身边，再放一只僵尸当靶子 */
    private static void prepareAutoTest(ServerPlayer player) {
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }
        // 让每次自测都从"未链接"的干净状态开始（链接状态存在玩家 NBT 里，会跨存档保留）
        if (com.ziyete.jiuwei.link.LinkState.isLinked(player)) {
            com.ziyete.jiuwei.link.LinkState.setLinked(player, false);
        }
        // 为了让每次自测都是"干净的一只"：旧的自测九尾和旧绑定先清掉
        for (JiuweiFoxEntity old : level.getEntitiesOfClass(JiuweiFoxEntity.class,
                player.getBoundingBox().inflate(256.0D), f -> f.isTame() && f.isOwnedBy(player))) {
            old.discard();
        }
        com.ziyete.jiuwei.link.FoxBinding.clear(player);
        JiuweiFoxEntity fox = JiuweiMod.JIUWEI_FOX.get().create(level);
        if (fox != null) {
            fox.moveTo(player.getX() + 2.0D, player.getY(), player.getZ(), player.getYRot(), 0.0F);
            level.addFreshEntity(fox);
            fox.tame(player);
            fox.setOrderedToSit(false);
            if (Boolean.getBoolean("jiuwei.revivetest")) {
                // 存档里可能还留着别的已驯服九尾，先清掉，保证绑定对象只有这一只
                for (JiuweiFoxEntity old : level.getEntitiesOfClass(JiuweiFoxEntity.class,
                        player.getBoundingBox().inflate(128.0D),
                        f -> f.isTame() && f.isOwnedBy(player) && f != fox)) {
                    old.discard();
                }
                com.ziyete.jiuwei.link.FoxBinding.bind(player, fox);
                com.mojang.logging.LogUtils.getLogger().info("[复活自检] 先绑定再打死这只九尾 {}", fox.getUUID());
                // 未合体时九尾无敌，普通伤害打不动：走 /kill 那条强制抹除通道
                fox.kill();
            }
        }
        net.minecraft.world.entity.animal.Cow zombie = net.minecraft.world.entity.EntityType.COW.create(level);
        if (zombie != null) {
            double dx = player.getLookAngle().x * 8.0D;
            double dz = player.getLookAngle().z * 8.0D;
            zombie.moveTo(player.getX() + dx, player.getY(), player.getZ() + dz, 0.0F, 0.0F);
            zombie.setNoAi(true);
            level.addFreshEntity(zombie);
        }
        player.displayClientMessage(Component.literal("[自测] 已就绪：附近有你的九尾 + 8 格外的靶子")
                .withStyle(ChatFormatting.YELLOW), false);
    }

    /** 绑定的伙伴死亡：挂复活倒计时（九尾天罚 / 霜风狼 0.6.41 补齐），不掉绑定 */
    @SubscribeEvent
    public static void onLivingDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof JiuweiFoxEntity fox) {
            com.ziyete.jiuwei.link.FoxRevive.onBoundFoxDied(fox);
        } else if (event.getEntity() instanceof com.ziyete.jiuwei.entity.FrostwolfEntity wolf) {
            com.ziyete.jiuwei.link.WolfRevive.onBoundWolfDied(wolf);
        }
    }
    /** 九尾形态是"角色"：身处链接形态时，别的玩家打不动你 */
    @SubscribeEvent
    public static void onLivingAttack(net.minecraftforge.event.entity.living.LivingAttackEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer target)) {
            return;
        }
        if (!com.ziyete.jiuwei.link.LinkState.isLinked(target)) {
            return;
        }
        if (event.getSource().getEntity() instanceof Player attacker && attacker != target) {
            event.setCanceled(true);
            return;
        }
        if (event.getSource().getDirectEntity() instanceof Player attacker && attacker != target) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onLivingDamage(LivingDamageEvent event) {
        LivingEntity entity = event.getEntity();
        if (entity.level().isClientSide) {
            return;
        }
        if (event.getAmount() < entity.getHealth()) {
            return;
        }
        if (!entity.hasEffect(JiuweiMod.UNDYING.get())) {
            // 没有九尾给的不死效果时，只要身上带着自救物品，九尾还能把人拉回来（30 秒一次）
            if (entity instanceof ServerPlayer player
                    && com.ziyete.jiuwei.link.FoxRescue.tryRescue(player)) {
                event.setAmount(0.0F);
                return;
            }
            return;
        }

        // 挡下这一次致命伤
        event.setAmount(0.0F);
        entity.removeEffect(JiuweiMod.UNDYING.get());
        entity.setHealth(Math.min(entity.getMaxHealth(), 4.0F));
        entity.invulnerableTime = 40;
        // 用掉之后 5 分钟内不再由九尾补上
        entity.getPersistentData().putLong(JiuweiFoxEntity.TAG_GRACE_NEXT,
                entity.level().getGameTime() + JiuweiFoxEntity.GRACE_CONSUMED_COOLDOWN_TICKS);

        if (entity.level() instanceof ServerLevel serverLevel) {
            serverLevel.sendParticles(ParticleTypes.TOTEM_OF_UNDYING,
                    entity.getX(), entity.getY() + 1.0D, entity.getZ(),
                    40, 0.4D, 0.6D, 0.4D, 0.25D);
        }
        entity.level().playSound(null, entity.blockPosition(), SoundEvents.TOTEM_USE,
                SoundSource.PLAYERS, 1.0F, 1.0F);

        if (entity instanceof Player player) {
            player.displayClientMessage(
                    Component.literal("不死图腾替你挡下了这一击").withStyle(ChatFormatting.GOLD), true);
            JiuweiFoxEntity nearby = findOwnedFox(player);
            if (nearby != null) {
                FoxDialogue.forceSay(nearby, player, JiuweiLines.SAVED);
            }
        }
    }

    /**
     * 换维度的那一刻就把九尾搬过去。
     *
     * <p>以前只靠玩家 tick 里"比对上一次维度"来判断，遇到"撤离回主世界 → 40 tick 后九尾巡检才跑"
     * 这种时序，玩家就先看到九尾没了（其实是慢了一步）。维度切换事件是 Forge 明确给的钩子，
     * 触发点在实体已经落到新维度之后，最可靠。
     */
    @SubscribeEvent
    public static void onChangedDimension(net.minecraftforge.event.entity.player.PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            try {
                com.ziyete.jiuwei.link.FoxFollow.pull(player, true);
            } catch (Throwable ignored) {
            }
        }
    }

    /** 辐射区预载队列：只发起非阻塞生成请求，绝不占满一帧；顺带跑空投兜底 */
    @SubscribeEvent
    public static void onServerTickPreload(net.minecraftforge.event.TickEvent.ServerTickEvent event) {
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.END) {
            return;
        }
        com.ziyete.jiuwei.worldgen.RadPreload.tick(event.getServer());
        com.ziyete.jiuwei.worldgen.RadFrames.tick(event.getServer());
        com.ziyete.jiuwei.worldgen.RadDrop.tick(event.getServer());
        com.ziyete.jiuwei.worldgen.RadDrop.watchdog(event.getServer());
        com.ziyete.jiuwei.worldgen.RadSelfTest.tick(event.getServer());
    }

    /** 自测专用：把靶子僵尸一直摆在玩家视线正前方 8 格，保证天罚有目标 */
    @SubscribeEvent
    public static void onServerTick(net.minecraftforge.event.TickEvent.ServerTickEvent event) {
        if (!Boolean.getBoolean("jiuwei.autotest") || event.phase != net.minecraftforge.event.TickEvent.Phase.END) {
            return;
        }
        if (event.getServer().getTickCount() % 20 != 0) {
            return;
        }
        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
            if (!(player.level() instanceof ServerLevel level)) {
                continue;
            }
            net.minecraft.world.phys.Vec3 want = player.getEyePosition()
                    .add(player.getLookAngle().scale(8.0D));
            List<net.minecraft.world.entity.animal.Cow> found =
                    level.getEntitiesOfClass(net.minecraft.world.entity.animal.Cow.class,
                            player.getBoundingBox().inflate(32.0D),
                            z -> z.getTags().contains("jiuwei_dummy"));
            net.minecraft.world.entity.animal.Cow dummy;
            if (found.isEmpty()) {
                dummy = net.minecraft.world.entity.EntityType.COW.create(level);
                if (dummy == null) {
                    continue;
                }
                dummy.addTag("jiuwei_dummy");
                dummy.setNoAi(true);
                level.addFreshEntity(dummy);
            } else {
                dummy = found.get(0);
            }
            dummy.moveTo(want.x, want.y - 1.0D, want.z, 0.0F, 0.0F);
            dummy.setHealth(dummy.getMaxHealth());

            // 自测时固定每 30 秒让九尾说一句，方便验证字幕样式（正式节奏 20~60 秒）
            if (event.getServer().getTickCount() % 600 == 0) {
                JiuweiFoxEntity said = findOwnedFox(player);
                if (said != null) {
                    FoxDialogue.forceSay(said, player, JiuweiLines.IDLE);
                }
            }
            if (event.getServer().getTickCount() % 100 == 0) {
                org.slf4j.Logger log = com.mojang.logging.LogUtils.getLogger();
                log.info("[自测] 靶子 -> ({}, {}, {}) 玩家眼位 -> ({}, {}, {})",
                        String.format("%.1f", want.x), String.format("%.1f", want.y), String.format("%.1f", want.z),
                        String.format("%.1f", player.getEyePosition().x), String.format("%.1f", player.getEyePosition().y),
                        String.format("%.1f", player.getEyePosition().z));
            }
        }
    }

    private static JiuweiFoxEntity findOwnedFox(Player player) {
        if (!(player.level() instanceof ServerLevel serverLevel)) {
            return null;
        }
        List<JiuweiFoxEntity> foxes = serverLevel.getEntitiesOfClass(JiuweiFoxEntity.class,
                player.getBoundingBox().inflate(48.0D),
                fox -> fox.isTame() && fox.isOwnedBy(player));
        return foxes.isEmpty() ? null : foxes.get(0);
    }
}
