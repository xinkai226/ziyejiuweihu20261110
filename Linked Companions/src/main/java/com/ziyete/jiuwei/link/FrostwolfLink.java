package com.ziyete.jiuwei.link;

import com.ziyete.jiuwei.entity.FrostwolfEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Wolf;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 玩家 × 霜风狼的绑定与链接（合体态）。
 *
 * 与九尾那套并行的第二套关系：
 * - 绑定：玩家的 NBT 里记下这只霜风狼的 UUID（跨维度按 UUID 找回来）
 * - 链接（合体态）：霜风狼收进玩家身上（隐形 + 关 AI + 关碰撞），
 *   玩家的技能栏整条换成霜风狼池（SkillKit.variantOf = 2）
 * - 宠物态（未链接）：霜风狼照常跟在身边，玩家只能放 X 冰封龙卷（狼自己冲出去）；
 *   Q 冰刃 / E 尾击必须先按 J 合体，宠物态按了只会提示"还没合体"
 *
 * 口径：链接态与宠物态两套加成（疾跑 +30% / +25%、跳跃 +0.25 / +0.18），
 * 夜视两种状态都给；链接态禁止飞行；冰霜行者、细雪不陷、冰伤免疫、狼群走 tick。
 */
public final class FrostwolfLink {

    public static final String TAG_UUID = "jiuwei:wolf_uuid";
    public static final String TAG_DIM = "jiuwei:wolf_dim";
    public static final String TAG_LINKED = "jiuwei:wolf_linked";
    /** 狼群里每只狼身上记的主人 UUID */
    public static final String TAG_PACK_OWNER = "jiuwei:pack_owner";
    /** 狼群解绑计时（连续超距的 tick 数） */
    public static final String TAG_OUT_TICKS = "jiuwei:pack_out";
    /** 收起时存下的血量（换伙伴来回切不丢血） */
    public static final String TAG_WOLF_HEALTH = "jiuwei:wolf_saved_health";
    /** 名字标签 */
    public static final String PACK_NAME = "霜狼";

    private static final UUID HP_UUID = UUID.fromString("c41f7e80-2d6b-4a19-9f31-5b0c8d2e7a61");
    private static final UUID SPD_UUID = UUID.fromString("a73d1c05-9e42-4b87-8c60-7f19d2b4e3a8");
    private static final UUID JUMP_UUID = UUID.fromString("d92b6f14-7a58-4c30-b1e9-62f8a0c5d7b3");

    /** 宠物态疾跑 +25%，链接态 +30% */
    private static final double SPD_PET = 0.25D;
    private static final double SPD_LINK = 0.30D;
    /**
     * 1.20.1 玩家的起跳速度写死在 0.42，没有任何可写属性（generic.jump_strength 只对马生效，
     * 对玩家 getAttribute 返回 null），所以 0.6.30~0.6.37 往属性上加 0.26/0.30/0.36 全都无效。
     * 真正能生效的是原版跳跃提升效果：每级 +0.1 起跳速度，3 级 = 0.42+0.4 = 0.82 → 约 4.2 格，
     * 稳过 3 格方块；效果是随玩家同步的，客户端预测与服务端物理一致，不会抖。
     */
    private static final int JUMP_AMP = 3;
    /** 狼群：5 秒一扫、16 格半径、85% 概率吸 1 只、20 只封顶 */
    public static final int PACK_SCAN_TICKS = 100;
    public static final double PACK_SCAN_RANGE = 16.0D;
    public static final double PACK_KEEP_RANGE = 60.0D;
    public static final int PACK_MAX = 20;
    public static final int PACK_UNBIND_TICKS = 200;

    private FrostwolfLink() {}

    // ------------------------------------------------------------ 绑定

    public static void bind(ServerPlayer player, FrostwolfEntity wolf) {
        CompoundTag data = player.getPersistentData();
        data.putString(TAG_UUID, wolf.getUUID().toString());
        data.putString(TAG_DIM, wolf.level().dimension().location().toString());
    }

    /** 当场召一只霜风狼到玩家身边并绑定（面板换伙伴、指令 /jiuwei wolf spawn 共用） */
    public static FrostwolfEntity spawnAndBind(ServerPlayer player) {
        if (!(player.level() instanceof ServerLevel level)) {
            return null;
        }
        FrostwolfEntity wolf = com.ziyete.jiuwei.JiuweiMod.FROSTWOLF.get().create(level);
        if (wolf == null) {
            return null;
        }
        wolf.tameTo(player, false);
        float saved = player.getPersistentData().getFloat(TAG_WOLF_HEALTH);
        if (saved > 0F) {
            wolf.setHealth(Math.min(saved, wolf.getMaxHealth()));
        }
        // 0.6.66：先绑定、再入世界 —— 入世界要过"主人名下只留一只"的去重钩子，
        // 绑定还指着旧 UUID 时新狼会被当成多余的那只拦掉，召唤直接失败。
        bind(player, wolf);
        level.addFreshEntity(wolf);
        // 先入世界再选落点：靠墙召出来同样会塞进方块，用同一个"找空位"逻辑
        placeNearOwner(wolf, player);
        WolfLines.say(player, WolfLines.SPAWN);
        return wolf;
    }

    /** 收起：血量与绑定存进玩家存档，实体删掉，链接态/属性一并摘掉（换九尾上场时用） */
    public static void store(ServerPlayer player) {
        FrostwolfEntity wolf = findBound(player);
        if (wolf != null) {
            // 0.6.51：收起前把锚点 + 整份实体 NBT 快照存好，换回来 / 异常丢失时按它重建
            WolfFollow.remember(player, wolf);
            player.getPersistentData().putFloat(TAG_WOLF_HEALTH, wolf.getHealth());
            if (isLinked(player)) {
                setLinked(player, false);
            }
            wolf.setInvisible(false);
            wolf.setParked(false);
            wolf.setNoAi(false);
            wolf.discard();
        }
        player.getPersistentData().remove(TAG_UUID);
        player.getPersistentData().remove(TAG_DIM);
        player.getPersistentData().putBoolean(TAG_LINKED, false);
        applyModifiers(player);
    }

    /** 放回来：按存档血量重新召一只并绑定（换霜风狼上场时用） */
    public static FrostwolfEntity restore(ServerPlayer player) {
        FrostwolfEntity wolf = findBound(player);
        if (wolf != null) {
            // 同解除合体：先按大尺寸挑好空位挪过去，再恢复碰撞箱，避免一恢复就与玩家重叠互弹
            placeNearOwner(wolf, player);
            wolf.setInvisible(false);
            wolf.setParked(false);
            wolf.setNoAi(false);
            wolf.noPhysics = false;
            return wolf;
        }
        // 0.6.66：真没有本体才重建 —— 优先按存档快照（血量/名字都留着），最后才凭空召；
        // 重建会换 UUID，旧副本可能还躺在存档里，建完立刻按"只留绑定那只"清一遍。
        FrostwolfEntity fresh = WolfFollow.spawnFromSnapshot(player);
        if (fresh == null) {
            fresh = spawnAndBind(player);
        }
        if (fresh != null) {
            WolfFollow.pruneDuplicates(player);
        }
        return fresh;
    }

    public static boolean hasBound(ServerPlayer player) {
        return !player.getPersistentData().getString(TAG_UUID).isEmpty();
    }

    public static boolean isLinked(ServerPlayer player) {
        return player.getPersistentData().getBoolean(TAG_LINKED);
    }

    /** 按 UUID 在玩家当前维度 / 全服维度里找绑定的霜风狼 */
    public static FrostwolfEntity findBound(ServerPlayer player) {
        String id = player.getPersistentData().getString(TAG_UUID);
        if (id.isEmpty() || player.getServer() == null) {
            return null;
        }
        UUID uuid;
        try {
            uuid = UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            return null;
        }
        Entity e = player.serverLevel().getEntity(uuid);
        if (e instanceof FrostwolfEntity wolf && wolf.isAlive()) {
            return wolf;
        }
        for (ServerLevel level : player.getServer().getAllLevels()) {
            Entity other = level.getEntity(uuid);
            if (other instanceof FrostwolfEntity wolf && wolf.isAlive()) {
                return wolf;
            }
        }
        // 0.6.66：已加载实体表里都查不到 —— 以前直接返回 null，调用方（restore / 登录对账 /
        // 换伙伴）就以为"狼没了"另召一只，而旧狼其实躺在未加载区块的存档里，每重进一次多一只
        // （用户报"重进世界出现 4 只霜风狼"）。这里交给跟随模块按锚点读区块再找一遍；
        // 走节流版本：findBound 会被 isNear 之类高频调到，不能每次都去 getChunk。
        FrostwolfEntity offloaded = WolfFollow.locateThrottled(player);
        if (offloaded != null) {
            bind(player, offloaded);
            return offloaded;
        }
        return null;
    }

    /** 绑定的霜风狼是否就在身边（64 格内算"带着"，决定宠物态能不能放冰刃 / 吃被动） */
    public static boolean isNear(ServerPlayer player) {
        FrostwolfEntity wolf = findBound(player);
        return wolf != null && wolf.distanceToSqr(player) <= 64.0D * 64.0D;
    }

    /** 切换链接（合体态）。返回切换后是否处于链接态 */
    public static boolean toggle(ServerPlayer player) {
        if (isLinked(player)) {
            setLinked(player, false);
            return false;
        }
        FrostwolfEntity wolf = findBound(player);
        if (wolf == null) {
            player.displayClientMessage(Component.literal("找不到你的霜风狼（可能被清掉或还没加载）")
                    .withStyle(ChatFormatting.RED), true);
            return false;
        }
        if (wolf.level() != player.level()) {
            wolf.moveTo(player.getX(), player.getY(), player.getZ(), player.getYRot(), 0F);
        }
        setLinked(player, true);
        return true;
    }

    public static void setLinked(ServerPlayer player, boolean linked) {
        player.getPersistentData().putBoolean(TAG_LINKED, linked);
        FrostwolfEntity wolf = findBound(player);
        if (wolf != null) {
            // 切换形态时先收尾可能还在跑的宠物态龙卷（否则狼的 AI / 物理一直关着）
            com.ziyete.jiuwei.skill.FrostwolfSkills.abortWolfTornado(wolf);
            if (linked) {
                park(wolf, player);
            } else {
                // 顺序很关键：先在"停放的 0.02 小碰撞箱"状态下把人挪到空位，再恢复 0.9 尺寸。
                // 反过来（先恢复尺寸再挪）会让 0.9 宽的狼和玩家 0.6 的碰撞箱当场重叠，
                // 原版会把两边互相弹开，实测能把玩家顶走两三格。
                wolf.setDeltaMovement(0D, 0D, 0D);
                placeNearOwner(wolf, player);
                wolf.setInvisible(false);
                wolf.setParked(false);
                wolf.setNoAi(false);
                wolf.noPhysics = false;
            }
        }
        applyModifiers(player);
        // 合体态把玩家本体藏起来（原版皮 + YSM 皮都不该跟狼叠在一起），分离时放回来
        player.setInvisible(linked);
        // 通知客户端换成霜风狼那套形态模型（kind=1），并让同服的人也能看见
        com.ziyete.jiuwei.network.JiuweiNetwork.sendLinkSync(player, linked, 0, 1);
        com.ziyete.jiuwei.network.JiuweiNetwork.sendForm(player);
        // 0.6.23：YSM 那套皮不受 setInvisible 控制，合体态要显式隐藏它（分离时放回）
        com.ziyete.jiuwei.link.YsmBridge.refresh(player);
        if (linked) {
            // 链接态不给飞行（"缺点：不能飞行"）
            if (!player.isCreative() && !player.isSpectator()) {
                player.getAbilities().mayfly = false;
                player.getAbilities().flying = false;
                player.onUpdateAbilities();
            }
            player.displayClientMessage(Component.literal("与霜风狼合体：技能栏已切换为霜风狼（Q 冰刃 / E 尾击 / X 冰封龙卷）")
                    .withStyle(ChatFormatting.AQUA), false);
            WolfLines.say(player, WolfLines.LINK);
        } else {
            player.displayClientMessage(Component.literal("与霜风狼分离 · 回到宠物态")
                    .withStyle(ChatFormatting.GRAY), false);
            WolfLines.say(player, WolfLines.UNLINK);
        }
        if (player.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.SNOWFLAKE, player.getX(), player.getY() + 1.0D, player.getZ(),
                    40, 0.6D, 1.0D, 0.6D, 0.05D);
        }
        // 技能栏整体换一套：立刻按新形态重推一次
        com.ziyete.jiuwei.skill.SkillKit.resend(player);
        // 0.6.80：合体/分离两个瞬间补推 Q/E 槽状态，HUD 才能立刻切"伙伴技能 / 战术装备"
        com.ziyete.jiuwei.network.JiuweiNetwork.sendTacticalSlots(player);
    }

    /**
     * 合体态贴合：口径对齐九尾（LinkState.parkWithPlayer）。
     * <p>
     * 九尾那边是"隐形 + 关 AI + noPhysics + 实体侧 isPushable=false，每 40 tick 拴一次"，
     * 玩家完全感觉不到身上挂着东西。0.6.34 我为了"别掉队"改成每 tick setPos，
     * 反而引入了高频位置同步（客户端插值一直在追），实机看着像身上那只狼在平移。
     * 现在回到九尾口径：只在每 20 tick 的 park 里对齐一次，中间不动。
     */
    private static void park(FrostwolfEntity wolf, ServerPlayer player) {
        if (player.getVehicle() == wolf || wolf.hasPassenger(player)) {
            player.stopRiding();
        }
        // 合体瞬间：背上的外人不能跟着进合体 —— 只请下，不掉血、不锁冷却、不算惩罚。
        // 本队队友留在背上，继续骑这只隐形狼（位置由 positionRider 的 0.95 抬到腰以上）。
        if (!wolf.getPassengers().isEmpty()) {
            for (Entity passenger : new ArrayList<>(wolf.getPassengers())) {
                if (passenger instanceof ServerPlayer rider) {
                    if (!com.ziyete.jiuwei.dialogue.QuestTeam.sameTeam(rider, player)) {
                        rider.stopRiding();
                        rider.displayClientMessage(Component.literal("合体了 —— 从背上下来吧。")
                                .withStyle(ChatFormatting.GRAY), true);
                    }
                } else {
                    // 合体态背上只允许本队玩家，其它实体一律请下
                    passenger.stopRiding();
                }
            }
        }
        wolf.setParked(true);
        wolf.setInvisible(true);
        wolf.setNoAi(true);
        wolf.noPhysics = true;
        wolf.setDeltaMovement(0D, 0D, 0D);
        wolf.moveTo(player.getX(), player.getY(), player.getZ(), player.getYRot(), wolf.getXRot());
    }

    /**
     * 把狼放到主人身边一个"站得下"的位置。
     * <p>
     * 0.6.43 之前解除合体是死板地 moveTo(player.x + 1.0, player.z + 1.0)。
     * 玩家贴着石墙 / 站在墙角解除合体时，那只 0.9 宽的狼直接被塞进方块里——
     * 客户端看到的就是"一坨红色的肉穿在墙上"（腿插进石墙、爪子从方块里伸出来）。
     * 旁边没墙的时候又因为偏移 1.0 太近，跟玩家几乎重叠，贴脸糊住整个镜头。
     * <p>
     * 现在按"背后两斜角 → 左右 → 正前"的顺序，由近到远扫描真实碰撞箱，
     * 只有整只狼的包围盒都不碰方块才落那儿；四周全堵死时退化成放到头顶 2 格。
     */
    public static void placeNearOwner(FrostwolfEntity wolf, ServerPlayer player) {        double bx = player.getX();
        double by = player.getY();
        double bz = player.getZ();
        float yaw = player.getYRot();
        if (wolf.level() instanceof ServerLevel level) {
            double[] angles = {180D, 135D, 225D, 90D, 270D, 45D, 315D, 0D};
            for (double dist : new double[]{1.6D, 2.2D, 3.0D}) {
                for (double ang : angles) {
                    double rad = Math.toRadians(yaw + ang);
                    double x = bx - Math.sin(rad) * dist;
                    double z = bz + Math.cos(rad) * dist;
                    if (fitsWolf(level, wolf, x, by, z)) {
                        wolf.moveTo(x, by, z, yaw, 0F);
                        wolf.setDeltaMovement(0D, 0D, 0D);
                        return;
                    }
                }
            }
        }
        // 一格宽的石缝、封闭箱体里：落头顶 2 格，让它自己掉下来或由 AI 归位
        wolf.moveTo(bx, by + 2.0D, bz, yaw, 0F);
        wolf.setDeltaMovement(0D, 0D, 0D);
    }

    /** 霜风狼实体的体量（合体态会被缩成 0.02，所以这里用固定值量，不读实时盒） */
    private static final double WOLF_W = 0.9D;
    private static final double WOLF_H = 1.2D;

    /** 给定落点上狼的整只包围盒是否不碰方块 */
    private static boolean fitsWolf(ServerLevel level, FrostwolfEntity wolf, double x, double y, double z) {
        net.minecraft.world.phys.AABB box = net.minecraft.world.phys.AABB.ofSize(
                new net.minecraft.world.phys.Vec3(x, y + WOLF_H * 0.5D, z), WOLF_W, WOLF_H, WOLF_W);
        return level.noCollision(box);
    }

    /** 重登 / 复活后把属性与停放状态对一次账 */    public static void syncModifiers(ServerPlayer player) {
        if (hasBound(player)) {
            applyModifiers(player);
            FrostwolfEntity wolf = findBound(player);
            if (wolf != null && isLinked(player)) {
                park(wolf, player);
            }
        }
    }

    private static void applyModifiers(ServerPlayer player) {
        AttributeInstance hp = player.getAttribute(Attributes.MAX_HEALTH);
        AttributeInstance spd = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (hp != null) {
            hp.removeModifier(HP_UUID);
        }
        if (spd != null) {
            spd.removeModifier(SPD_UUID);
        }
        if (!hasBound(player)) {
            return;
        }
        boolean linked = isLinked(player);
        if (spd != null) {
            spd.addPermanentModifier(new AttributeModifier(SPD_UUID, "jiuwei_wolf_speed",
                    linked ? SPD_LINK : SPD_PET, AttributeModifier.Operation.MULTIPLY_BASE));
        }
    }

    /**
     * 跳跃增强（1.20.1 玩家的跳跃强度是硬编码 0.42，没有可写属性）：
     * 走原版跳跃提升效果，每级 +0.1 起跳速度，{@link #JUMP_AMP} 级 = 0.42+0.4 = 0.82，
     * 高度约 v²/0.16 ≈ 4.2 格，3 格方块稳过；分离后撤掉。
     */
    private static void applyJumpBoost(ServerPlayer player) {
        MobEffectInstance cur = player.getEffect(MobEffects.JUMP);
        if (cur != null && cur.getAmplifier() >= JUMP_AMP && cur.getDuration() > 120) {
            return;
        }
        player.addEffect(new MobEffectInstance(MobEffects.JUMP, 300, JUMP_AMP, true, false, false));
    }

    /** 解绑/换伙伴后撤掉我们自己挂的那一层（只认 ambient 的，不碰玩家自己喝的跳跃药水） */
    private static void removeJumpBoost(ServerPlayer player) {
        MobEffectInstance cur = player.getEffect(MobEffects.JUMP);
        if (cur != null && cur.isAmbient() && cur.getAmplifier() >= JUMP_AMP) {
            player.removeEffect(MobEffects.JUMP);
        }
    }

    // ------------------------------------------------------------ 每 tick（玩家）

    public static void tick(ServerPlayer player) {
        // 0.6.51：跟随 / 搬运 / 陪飞（换维度、被传送、离群、跳伞）——没绑定也要跑一遍，让它自己清轨迹
        WolfFollow.onPlayerTick(player);
        // 龙卷冲刺 / 尾击落地这类技能状态跟玩家走，没绑定也要收尾
        com.ziyete.jiuwei.skill.FrostwolfSkills.tickPlayer(player);
        if (!hasBound(player)) {
            removeJumpBoost(player);
            return;
        }
        FrostwolfEntity wolf = findBound(player);
        if (wolf == null) {
            return;
        }
        boolean linked = isLinked(player);

        // 0.6.48：合体态"人还挂在隐形狼的乘客位上"的兜底。
        // park() 只在合体那一瞬间请过一次人，RootVehicle 残留 / 重登 / 换维度都可能让人
        // 又被算成乘客 —— 那样 positionRider 每 tick 会把人按狼的位置摆一次，狼一有微动，
        // 人看着就是"自己一直在走"。这里每 tick 校一次，发现就立刻摘掉。
        if (linked && (player.getVehicle() == wolf || wolf.hasPassenger(player))) {
            player.stopRiding();
        }
        debugMotion(player, wolf, linked);

        // 0.6.28：宠物态（未合体）按 X 冲出去的是狼自己，不是玩家 —— 每 tick 推进一次
        if (!linked && wolf.level() instanceof net.minecraft.server.level.ServerLevel wl) {
            com.ziyete.jiuwei.skill.FrostwolfSkills.tickWolfTornado(wl, wolf, player);
        }

        // 合体期间每 20 tick 拴一次（与九尾 LinkState.tetherBoundFox 同口径）：
        // 玩家跑起来时狼会先落下一段，但它隐形、noPhysics、isPushable=false，
        // 既不挡人也不推人，20 tick 后重新对齐即可 —— 不要每 tick setPos。
        if (linked && player.tickCount % 20 == 0) {
            park(wolf, player);
        }
        // 自愈：分离了但狼还留着"停放"状态（重登 / 换维度 / 上次异常退出都会残留）
        if (!linked && wolf.isParked()) {
            wolf.setParked(false);
            wolf.setInvisible(false);
        }
        // 合体态每 2 秒补一次客户端形态同步（换伙伴、重登、九尾那套误发 clear 都能自愈）
        if (linked && player.tickCount % 40 == 0) {
            com.ziyete.jiuwei.network.JiuweiNetwork.sendLinkSync(player, true, 0, 1);
            if (!player.isInvisible()) {
                player.setInvisible(true);
            }
        }
        // 夜视（链接 / 宠物态都给，每 5 秒续一次）
        if (player.tickCount % 100 == 0) {
            player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 260, 0, true, false, false));
        }
        // 闲置闲聊：每 10 秒掷一次，命中才说话（WolfLines 内部还有 45 秒冷却）
        if (player.tickCount % 200 == 0) {
            WolfLines.maybeChat(player);
        }
        // 属性每 40 tick 对一次账（死亡复活、换维度后会掉）
        if (player.tickCount % 40 == 0) {
            // 0.6.51：40 tick 兜底一次 —— 到达校验 + 换维度/远距漏网
            WolfFollow.tick(player);
            applyModifiers(player);
            // 3 格跳跃只给"玩家与霜风狼合体后"这一路；宠物态（未合体）玩家保持原版手感，
            // 狼自己跳不跳由 FrostwolfEntity 自己挂效果。
            if (linked) {
                applyJumpBoost(player);
            } else {
                removeJumpBoost(player);
            }
            if (linked && !player.isCreative() && !player.isSpectator() && player.getAbilities().mayfly) {
                player.getAbilities().mayfly = false;
                player.getAbilities().flying = false;
                player.onUpdateAbilities();
            }
        }
        // 冰霜行者：脚下 2 格半径，水冻成霜冰
        // 0.6.60：不再要求 onGround —— 在水面上滑行/游泳时玩家 onGround 是 false
        // 0.6.61：也不再要求"有水平速度"。实测站在/浮在水面上时 deltaMovement 接近 0，
        // 原来"只在移动时"这一条直接把"站着踩在水里也结冰"整段挡掉，看着就是"没这个被动"
        if (linked && player.tickCount % 5 == 0 && player.level() instanceof ServerLevel level) {
            frostWalkAround(level, player.blockPosition(), 2);
        }
    }

    /**
     * 只给"不操作却一直在动"这类现场问题用的移动自检：启动客户端/服务端时加
     * {@code -Djiuwei.pushtest=true} 才会输出，每 20 tick 一条。
     * <p>
     * 打四件事：合体/停放标记、当前载具（有没有还挂在隐形狼/九尾上）、玩家的 deltaMovement，
     * 以及 1.2 格内贴着玩家的实体名单 —— 是"被推"、"挂乘客"还是"速度属性来回重置"，
     * 看几十行就能定死，不用猜。
     */
    private static void debugMotion(ServerPlayer player, FrostwolfEntity wolf, boolean linked) {
        if (!Boolean.getBoolean("jiuwei.pushtest")) {
            return;
        }
        if (player.tickCount % 20 != 0) {
            return;
        }
        net.minecraft.world.entity.Entity vehicle = player.getVehicle();
        net.minecraft.world.phys.Vec3 mv = player.getDeltaMovement();
        StringBuilder sb = new StringBuilder("[移动自检] ")
                .append("linked=").append(linked)
                .append(" parked=").append(wolf.isParked())
                .append(" vehicle=").append(vehicle == null ? "无" : vehicle.getType().toString())
                .append(" 狼背乘客=").append(wolf.getPassengers().size())
                .append(" delta=").append(String.format(java.util.Locale.ROOT, "%.5f/%.5f/%.5f", mv.x, mv.y, mv.z))
                .append(" pos=").append(String.format(java.util.Locale.ROOT, "%.3f/%.3f/%.3f",
                        player.getX(), player.getY(), player.getZ()));
        int near = 0;
        for (net.minecraft.world.entity.Entity e : player.level().getEntities(player,
                player.getBoundingBox().inflate(1.2D))) {
            if (e == player || near >= 8) {
                continue;
            }
            sb.append(" | 贴身=").append(e.getType().toString())
                    .append(String.format(java.util.Locale.ROOT, "@%.2f", e.distanceTo(player)));
            near++;
        }
        System.out.println(sb);
    }

    /**
     * 原版冰霜行者：以 center 为中心 r 格半径内，把"水面那层水"冻成霜冰。
     * <p>
     * 0.6.60 改动：
     * <ol>
     *   <li>按"这一列最上面的水"来冻，而不是死盯 center 下面一格 —— 玩家/狼站在水面上下浮动时，
     *       blockPosition 可能已经在水中，原来那个 offset(0,-1,0) 冻的是水里更深的一层，看不出结冰；</li>
     *   <li>要求水面之上是空气（水里深处不冻），与附魔一致；</li>
     *   <li>宠物态的狼也走这个入口（见 {@code FrostwolfEntity#tick}）。</li>
     * </ol>
     */
    /**
     * 0.6.62：「水面」不能只认纯水方块。
     *
     * <p>实测现场卡在这里：海边/河里那一列几乎全是海草、高海草、海带 —— 它们是独立方块，
     * 不是 {@code Blocks.WATER}，旧判定直接 continue，于是"在海水边站半天一格冰都没有"。
     * 现在把这些"长在水里的植物"也算作水体，最上面那一格（上方不再是水）冻成霜冰。
     * 珊瑚类刻意不冻：珊瑚礁被抹成冰不可逆，价值也高。
     */
    private static boolean isWaterBody(net.minecraft.world.level.block.state.BlockState s) {
        if (s.is(net.minecraft.world.level.block.Blocks.WATER)) {
            return true;
        }
        if (!s.getFluidState().isEmpty()) {
            return true;   // waterlogged 方块（含水）
        }
        return s.is(net.minecraft.world.level.block.Blocks.SEAGRASS)
                || s.is(net.minecraft.world.level.block.Blocks.TALL_SEAGRASS)
                || s.is(net.minecraft.world.level.block.Blocks.KELP)
                || s.is(net.minecraft.world.level.block.Blocks.KELP_PLANT)
                || s.is(net.minecraft.world.level.block.Blocks.SEA_PICKLE)
                || s.is(net.minecraft.world.level.block.Blocks.BUBBLE_COLUMN);
    }

    /** 0.6.63：每 40 次调用（约 10 秒）打一次汇总，方便直接看日志定位"为什么没冰" */
    private static int frostLogCounter = 0;

    public static void frostWalkAround(ServerLevel level, net.minecraft.core.BlockPos center, int r) {
        int made = 0;
        int cols = 0;
        int waterCols = 0;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                if (dx * dx + dz * dz > r * r + 1) {
                    continue;
                }
                cols++;
                boolean colWater = false;
                net.minecraft.core.BlockPos base = center.offset(dx, 0, dz);
                // 从 +4 扫到 -4：人和狼经常是"泡在水里"，blockPosition 在水面下方好几格
                for (int dy = 4; dy >= -4; dy--) {
                    net.minecraft.core.BlockPos pos = base.offset(0, dy, 0);
                    net.minecraft.world.level.block.state.BlockState state = level.getBlockState(pos);
                    if (state.is(net.minecraft.world.level.block.Blocks.FROSTED_ICE)) {
                        level.setBlockAndUpdate(pos,
                                net.minecraft.world.level.block.Blocks.FROSTED_ICE.defaultBlockState());
                        colWater = true;
                        made++;
                        break;
                    }
                    if (!isWaterBody(state)) {
                        continue;
                    }
                    colWater = true;
                    net.minecraft.world.level.block.state.BlockState above = level.getBlockState(pos.above());
                    if (isWaterBody(above)) {
                        continue;
                    }
                    level.setBlockAndUpdate(pos,
                            net.minecraft.world.level.block.Blocks.FROSTED_ICE.defaultBlockState());
                    made++;
                    break;
                }
                if (colWater) {
                    waterCols++;
                }
            }
        }
        frostLogCounter++;
        if (frostLogCounter % 40 == 0) {
            com.mojang.logging.LogUtils.getLogger().info(
                    "[冰] 汇总 center={} 半径={} 扫列={} 含水列={} 冻或刷新={}",
                    center, r, cols, waterCols, made);
        }
    }

    // ------------------------------------------------------------ 每 tick（全服）

    /** 狼群：5 秒一扫，吸 16 格内未驯服的原版狼；超 60 格连续 10 秒解绑 */
    public static void tickServer(MinecraftServer server) {
        if (server.overworld().getGameTime() % 20L != 0L) {
            return;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!hasBound(player) || !(player.level() instanceof ServerLevel level)) {
                continue;
            }
            maintainPack(level, player);
        }
    }

    private static void maintainPack(ServerLevel level, ServerPlayer player) {
        // 先处理超距解绑
        List<Wolf> packs = level.getEntitiesOfClass(Wolf.class, player.getBoundingBox().inflate(160.0D),
                w -> player.getUUID().toString().equals(
                        w.getPersistentData().getString(TAG_PACK_OWNER)));
        for (Wolf wolf : packs) {
            if (wolf.distanceToSqr(player) > PACK_KEEP_RANGE * PACK_KEEP_RANGE) {
                int out = wolf.getPersistentData().getInt(TAG_OUT_TICKS) + 20;
                if (out >= PACK_UNBIND_TICKS) {
                    wolf.getPersistentData().remove(TAG_PACK_OWNER);
                    wolf.getPersistentData().remove(TAG_OUT_TICKS);
                    wolf.setCustomName(null);
                    wolf.setPersistenceRequired();
                    continue;
                }
                wolf.getPersistentData().putInt(TAG_OUT_TICKS, out);
            } else {
                wolf.getPersistentData().remove(TAG_OUT_TICKS);
            }
        }
        if (level.getGameTime() % PACK_SCAN_TICKS != 0) {
            return;
        }
        if (packs.size() >= PACK_MAX) {
            return;
        }
        if (level.random.nextDouble() > 0.85D) {
            return;
        }
        List<Wolf> wild = level.getEntitiesOfClass(Wolf.class,
                player.getBoundingBox().inflate(PACK_SCAN_RANGE),
                w -> w.isAlive() && !w.isTame()
                        && w.getPersistentData().getString(TAG_PACK_OWNER).isEmpty());
        if (wild.isEmpty()) {
            return;
        }
        Wolf pick = wild.get(level.random.nextInt(wild.size()));
        pick.getPersistentData().putString(TAG_PACK_OWNER, player.getUUID().toString());
        pick.getPersistentData().remove(TAG_OUT_TICKS);
        // 冰蓝项圈（原版自带染色）+ 名字标签
        pick.setCollarColor(net.minecraft.world.item.DyeColor.LIGHT_BLUE);
        pick.setCustomName(Component.literal(PACK_NAME));
        pick.setCustomNameVisible(true);
        pick.setPersistenceRequired();
        pick.setTarget(null);
        level.sendParticles(ParticleTypes.SNOWFLAKE, pick.getX(), pick.getY() + 1.0D, pick.getZ(),
                12, 0.3D, 0.3D, 0.3D, 0.02D);
    }

    /** 这只狼是不是玩家的霜狼群成员 */
    public static boolean isPackOf(Entity wolf, ServerPlayer player) {
        return player != null && player.getUUID().toString()
                .equals(wolf.getPersistentData().getString(TAG_PACK_OWNER));
    }

    /** 命令 / 调试用：列出当前狼群数量 */
    public static int packSize(ServerLevel level, ServerPlayer player) {
        return level.getEntitiesOfClass(Wolf.class, player.getBoundingBox().inflate(160.0D),
                w -> isPackOf(w, player)).size();
    }

    /** HUD 用：只数 64 格内的狼群（够显示数量就行，别每次扫 160 格） */
    public static int packCountNear(ServerLevel level, ServerPlayer player) {
        return level.getEntitiesOfClass(Wolf.class, player.getBoundingBox().inflate(64.0D),
                w -> w.isAlive() && isPackOf(w, player)).size();
    }

    public static List<Wolf> pack(ServerLevel level, ServerPlayer player) {
        List<Wolf> list = new ArrayList<>();
        for (Wolf wolf : level.getEntitiesOfClass(Wolf.class, player.getBoundingBox().inflate(160.0D))) {
            if (isPackOf(wolf, player)) {
                list.add(wolf);
            }
        }
        return list;
    }

    /** 这个玩家身上有没有"霜风狼系"被动（宠物态或链接态都算） */
    public static boolean hasWolfPassive(ServerPlayer player) {
        return hasBound(player) && isNear(player);
    }

    /** 冰系伤害免疫判定用 */
    public static boolean isImmuneToFreeze(ServerPlayer player) {
        return hasWolfPassive(player);
    }

    public static ResourceLocation dimOf(ServerPlayer player) {
        return player.level().dimension().location();
    }
}