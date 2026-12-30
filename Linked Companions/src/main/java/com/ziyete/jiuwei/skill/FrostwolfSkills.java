package com.ziyete.jiuwei.skill;

import com.ziyete.jiuwei.entity.FrostBladeEntity;
import com.ziyete.jiuwei.entity.FrostwolfEntity;
import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import com.ziyete.jiuwei.link.FrostwolfLink;
import com.ziyete.jiuwei.link.SquadTeams;
import com.ziyete.jiuwei.link.TrueDamage;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * 霜风狼（虹光 044）的三项技能 + 冰锥，全部跑在服务端。
 *
 * 三个技能都按"霜风狼自身的 300 点生命"作为伤害基数：
 * - 冰封龙卷：敌方玩家 50%（150）、敌方生物 95%（285）
 * - 霜刺尾击：落地 60，目标冷冻值 ≥60% 时额外 +85%（合计 111）
 * - 回旋冰刃：首跳 78，停留期间每 0.25 秒再吃 10（原版截图口径 78 + 39）
 *
 * 伤害分档统一入口 {@link #tiered}：本模组生物、敌方玩家驯服宠物一律收口 200，
 * 外面来的怪按技能写明数值（不加封顶）。
 */
public final class FrostwolfSkills {

    /** 龙卷：冲 20 格 / 3 秒 / 沿途 4×4 破坏 / 脚下铺雪 */
    public static final double TORNADO_RANGE = 20.0D;
    public static final int TORNADO_TICKS = 60;
    public static final double TORNADO_SPEED = 0.55D;
    public static final double TORNADO_HIT_RADIUS = 3.5D;
    /** 尾击：跳向 16 格内最近的敌人，落地 4 格范围 */
    public static final double TAIL_RANGE = 16.0D;
    public static final double TAIL_RADIUS = 4.0D;
    public static final float TAIL_DAMAGE = 60.0F;
    /** 冰刃：去程 22 格（0.6.31 加两格） */
    public static final double BLADE_RANGE = 22.0D;

    private static final String K_TORNADO_UNTIL = "jiuwei:tornado_until";
    private static final String K_TORNADO_DX = "jiuwei:tornado_dx";
    private static final String K_TORNADO_DZ = "jiuwei:tornado_dz";
    /** 宠物态（未合体）龙卷：冲刺的是霜风狼自己，数据存在狼身上，玩家原地不动 */
    private static final String K_WOLF_UNTIL = "jiuwei:wolf_tornado_until";
    private static final String K_WOLF_DX = "jiuwei:wolf_tornado_dx";
    private static final String K_WOLF_DZ = "jiuwei:wolf_tornado_dz";
    private static final String K_TAIL_LAND = "jiuwei:tail_land";
    private static final String K_TAIL_TARGET = "jiuwei:tail_target";

    private FrostwolfSkills() {}

    // ---------------------------------------------------------------- 伤害分档

    /**
     * 我方对目标的伤害收口。
     * 本模组生物（九尾狐 / 霜风狼）与敌方玩家的驯服宠物：固定 200；
     * 其他目标：按技能写明数值原样结算。
     */
    public static float tiered(ServerPlayer caster, LivingEntity target, float raw) {
        if (target instanceof JiuweiFoxEntity || target instanceof FrostwolfEntity) {
            return 200.0F;
        }
        if (target instanceof OwnableEntity ownable && ownable.getOwnerUUID() != null
                && !caster.getUUID().equals(ownable.getOwnerUUID())) {
            return 200.0F;
        }
        return raw;
    }

    /** 同一目标 1 秒内只结算一次（龙卷这种逐 tick 伤害用） */
    public static boolean dedupe(LivingEntity target, String key) {
        long now = target.level().getGameTime();
        long last = target.getPersistentData().getLong(key);
        if (now - last < 20L) {
            return false;
        }
        target.getPersistentData().putLong(key, now);
        return true;
    }

    private static float wolfHp(ServerPlayer player) {
        FrostwolfEntity wolf = FrostwolfLink.findBound(player);
        return wolf != null ? (float) wolf.getMaxHealth() : 300.0F;
    }

    /**
     * 结算一次伤害：玩家目标先吃护甲板（走九尾那套 6 格护甲板），剩下的进血量；
     * 生物目标走真伤通道（能穿机制怪）。
     */
    public static void deal(ServerPlayer caster, LivingEntity target, float amount) {
        if (!(caster.level() instanceof ServerLevel level)) {
            return;
        }
        net.minecraft.world.damagesource.DamageSource src =
                level.damageSources().indirectMagic(caster, caster);
        if (target instanceof ServerPlayer other) {
            float left = com.ziyete.jiuwei.link.ArmorPlates.absorb(other, amount);
            if (left > 0.5F) {
                other.hurt(src, left);
            }
            return;
        }
        TrueDamage.hit(target, amount, src);
    }

    // ---------------------------------------------------------------- 回旋冰刃

    public static boolean blade(ServerPlayer player) {
        if (!(player.level() instanceof ServerLevel level)) {
            return false;
        }
        // 已经飞在外面：再按一次 = 立即召回（原路飞回，不瞬移）
        for (FrostBladeEntity flying : level.getEntitiesOfClass(FrostBladeEntity.class,
                player.getBoundingBox().inflate(80.0D), b -> b.isAlive() && b.isMine(player))) {
            if (!flying.isReturning()) {
                flying.setReturning(true);
                level.playSound(null, player.blockPosition(), SoundEvents.TRIDENT_RETURN,
                        SoundSource.PLAYERS, 1.0F, 1.2F);
                // 主动召回奖励：这个技能的充能倒计时直接减 2 秒（40 tick）
                boolean shortened = SkillKit.shortenRechargeBySkill(player, SkillDefs.SKILL_BLADE, 40);
                player.displayClientMessage(Component.literal(shortened
                                ? "冰刃召回 —— 回程照旧结算沿途伤害 · 冷却 -2 秒"
                                : "冰刃召回 —— 回程照旧结算沿途伤害")
                        .withStyle(ChatFormatting.AQUA), true);
                // 动画：甩头
                FrostwolfLink.findBound(player);
                return true;
            }
        }
        FrostBladeEntity blade = new FrostBladeEntity(level, player);
        Vec3 eye = player.getEyePosition();
        blade.setPos(eye.x, eye.y - 0.2D, eye.z);
        // 回程飞回霜风狼嘴里（不是玩家身边）：合体态狼就贴在玩家身上，宠物态狼在旁边
        FrostwolfEntity home = FrostwolfLink.findBound(player);
        if (home != null) {
            blade.setHome(home);
        }
        Vec3 look = player.getLookAngle();
        blade.shoot(look.x, look.y, look.z, 1.35F, 1.0F);
        level.addFreshEntity(blade);
        level.playSound(null, player.blockPosition(), SoundEvents.TRIDENT_THROW,
                SoundSource.PLAYERS, 1.2F, 1.0F);
        player.displayClientMessage(Component.literal("回旋冰刃 · 飞 22 格后原路飞回")
                .withStyle(ChatFormatting.AQUA), true);
        return true;
    }

    /**
     * 宠物态：狼自己甩出回旋冰刃（0.6.32，用户要求"非链接时候按情况用自己技能"）。
     * 归属仍记在主人身上（伤害结算 / 召回 / isMine 全按主人算），
     * 但发射点在狼的眼睛、方向朝目标，所以看着是狼自己甩的头。
     */
    public static boolean wolfBlade(ServerPlayer owner, FrostwolfEntity wolf, LivingEntity target) {
        if (!(wolf.level() instanceof ServerLevel level) || target == null || !target.isAlive()) {
            return false;
        }
        Vec3 from = wolf.getEyePosition().subtract(0.0D, 0.15D, 0.0D);
        Vec3 dir = target.getEyePosition().subtract(from);
        if (dir.lengthSqr() < 1.0E-4D) {
            return false;
        }
        dir = dir.normalize();
        FrostBladeEntity blade = new FrostBladeEntity(level, owner);
        blade.setPos(from.x, from.y, from.z);
        // 回程飞回狼嘴里（不是玩家身边）：主人只负责伤害归属
        blade.setHome(wolf);
        blade.shoot(dir.x, dir.y, dir.z, 1.35F, 1.0F);
        level.addFreshEntity(blade);
        level.playSound(null, wolf.blockPosition(), SoundEvents.TRIDENT_THROW,
                SoundSource.NEUTRAL, 0.9F, 1.25F);
        level.sendParticles(ParticleTypes.SNOWFLAKE, from.x, from.y, from.z,
                8, 0.2D, 0.2D, 0.2D, 0.03D);
        return true;
    }

    // ---------------------------------------------------------------- 霜刺尾击

    public static boolean tailSmash(ServerPlayer player) {
        if (!(player.level() instanceof ServerLevel level)) {
            return false;
        }
        Optional<LivingEntity> found = nearestEnemy(player, TAIL_RANGE);
        if (found.isEmpty()) {
            player.displayClientMessage(Component.literal("霜刺尾击：16 格内没有敌人")
                    .withStyle(ChatFormatting.GRAY), true);
            return false;
        }
        LivingEntity target = found.get();
        CompoundTag data = player.getPersistentData();
        data.putLong(K_TAIL_LAND, level.getGameTime() + 8L);
        data.putString(K_TAIL_TARGET, target.getUUID().toString());
        // 直接朝目标跳过去（不蓄力）
        Vec3 dir = target.position().subtract(player.position()).normalize();
        player.setDeltaMovement(dir.x * 1.4D, 0.75D, dir.z * 1.4D);
        player.hurtMarked = true;

        FrostwolfEntity wolf = FrostwolfLink.findBound(player);
        if (wolf != null) {
            wolf.setAnimState(FrostwolfEntity.ANIM_CROUCH, 12);
        }
        level.playSound(null, player.blockPosition(), SoundEvents.RABBIT_JUMP,
                SoundSource.PLAYERS, 1.0F, 0.8F);
        player.displayClientMessage(Component.literal("霜刺尾击 · 扑向 " + target.getName().getString())
                .withStyle(ChatFormatting.AQUA), true);
        return true;
    }

    private static void land(ServerLevel level, ServerPlayer player) {
        CompoundTag data = player.getPersistentData();
        data.remove(K_TAIL_LAND);
        String targetId = data.getString(K_TAIL_TARGET);
        data.remove(K_TAIL_TARGET);
        float dmg = TAIL_DAMAGE;
        // 目标冷冻值 ≥60%：额外 +85%（合计 111）
        LivingEntity main = null;
        if (!targetId.isEmpty()) {
            try {
                var e = level.getEntity(java.util.UUID.fromString(targetId));
                if (e instanceof LivingEntity living && living.isAlive()) {
                    main = living;
                }
            } catch (IllegalArgumentException ignored) {
            }
        }
        if (main != null && frozenPercent(main) >= 60.0D) {
            dmg = (float) (TAIL_DAMAGE * 1.85F);
        }
        int hit = 0;
        AABB area = player.getBoundingBox().inflate(TAIL_RADIUS);
        for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, area,
                e -> e.isAlive() && !isFriendly(player, e))) {
            hit++;
            float amount = tiered(player, target, dmg);
            deal(player, target, amount);
            target.setTicksFrozen(Math.max(target.getTicksFrozen(), 100));
            target.push(0D, 0.4D, 0D);
            target.hurtMarked = true;
        }
        level.sendParticles(ParticleTypes.ITEM_SNOWBALL, player.getX(), player.getY() + 0.2D, player.getZ(),
                60, TAIL_RADIUS * 0.7D, 0.3D, TAIL_RADIUS * 0.7D, 0.1D);
        for (int i = 0; i < 24; i++) {
            double a = Math.PI * 2.0D / 24.0D * i;
            level.sendParticles(ParticleTypes.SNOWFLAKE,
                    player.getX() + Math.cos(a) * TAIL_RADIUS, player.getY() + 0.2D,
                    player.getZ() + Math.sin(a) * TAIL_RADIUS, 2, 0.1D, 0.2D, 0.1D, 0.03D);
        }
        level.playSound(null, player.blockPosition(), SoundEvents.GLASS_BREAK,
                SoundSource.PLAYERS, 1.4F, 0.8F);
        player.displayClientMessage(Component.literal("霜刺落地 · 命中 " + hit + " 个目标"
                        + (dmg > TAIL_DAMAGE ? "（冷冻加成 111）" : ""))
                .withStyle(ChatFormatting.AQUA), true);
    }

    private static double frozenPercent(LivingEntity e) {
        // 冷冻值上限 300 tick（原版 freezing 满值）；≥60% 即 ≥180
        return Math.min(100.0D, e.getTicksFrozen() * 100.0D / 300.0D);
    }

    // ---------------------------------------------------------------- 冰封龙卷（X）

    public static boolean tornado(ServerPlayer player) {
        if (Boolean.getBoolean("jiuwei.dbgskill")) {
            com.mojang.logging.LogUtils.getLogger().info("[jiuwei-dbg] tornado 进入，bound=" + com.ziyete.jiuwei.link.FrostwolfLink.hasBound(player)
                    + " linked=" + com.ziyete.jiuwei.link.FrostwolfLink.isLinked(player));
        }
        if (!(player.level() instanceof ServerLevel level)) {
            return false;
        }
        CompoundTag data = player.getPersistentData();
        if (data.getLong(K_TORNADO_UNTIL) > level.getGameTime()) {
            player.displayClientMessage(Component.literal("冰封龙卷还在持续").withStyle(ChatFormatting.GRAY), true);
            return false;
        }
        Vec3 look = player.getLookAngle();
        double len = Math.sqrt(look.x * look.x + look.z * look.z);
        double dx = len < 1.0E-4D ? 0D : look.x / len;
        double dz = len < 1.0E-4D ? 1D : look.z / len;
        data.putLong(K_TORNADO_UNTIL, level.getGameTime() + TORNADO_TICKS);
        data.putDouble(K_TORNADO_DX, dx);
        data.putDouble(K_TORNADO_DZ, dz);
        FrostwolfEntity wolf = FrostwolfLink.findBound(player);
        if (wolf != null) {
            wolf.setAnimState(FrostwolfEntity.ANIM_FLICK, TORNADO_TICKS);
        }
        level.playSound(null, player.blockPosition(), SoundEvents.ENDER_DRAGON_GROWL,
                SoundSource.PLAYERS, 0.9F, 1.6F);
        player.displayClientMessage(Component.literal("冰封龙卷 · 冲刺 " + (int) TORNADO_RANGE + " 格 / 3 秒")
                .withStyle(ChatFormatting.AQUA), true);
        return true;
    }

    /** 每 tick：龙卷冲刺、沿途破坏与伤害；尾击落地判定（由 FrostwolfLink.tick 调） */
    public static void tickPlayer(ServerPlayer player) {
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }
        CompoundTag data = player.getPersistentData();
        long now = level.getGameTime();

        long tailAt = data.getLong(K_TAIL_LAND);
        if (tailAt > 0 && now >= tailAt) {
            land(level, player);
        }

        long until = data.getLong(K_TORNADO_UNTIL);
        if (until <= 0) {
            return;
        }
        if (now >= until) {
            data.remove(K_TORNADO_UNTIL);
            player.displayClientMessage(Component.literal("冰封龙卷结束").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        double dx = data.getDouble(K_TORNADO_DX);
        double dz = data.getDouble(K_TORNADO_DZ);
        // 冲刺：贴地（保留起跳能力，不给飞行）
        double vy = player.getDeltaMovement().y;
        player.setDeltaMovement(dx * TORNADO_SPEED, vy, dz * TORNADO_SPEED);
        player.hurtMarked = true;
        player.setSprinting(true);

        BlockPos feet = player.blockPosition().below();
        // 沿途 4×4 破坏（除基岩外）+ 脚下铺雪
        int broke = 0;
        for (int ox = -1; ox <= 2; ox++) {
            for (int oz = -1; oz <= 2; oz++) {
                for (int oy = 0; oy <= 2; oy++) {
                    BlockPos pos = feet.offset(ox, oy, oz);
                    BlockState state = level.getBlockState(pos);
                    if (state.isAir()) {
                        continue;
                    }
                    if (isUnbreakable(state)) {
                        continue;
                    }
                    level.destroyBlock(pos, false, player);
                    broke++;
                }
            }
        }
        if (broke > 0) {
            level.sendParticles(ParticleTypes.ITEM_SNOWBALL, player.getX(), player.getY() + 0.6D, player.getZ(),
                    14, 1.6D, 0.6D, 1.6D, 0.14D);
        }
        if (level.getBlockState(feet).isAir()) {
            level.setBlockAndUpdate(feet, Blocks.SNOW.defaultBlockState());
        }
        // 撞上的敌人：击飞 + 分档伤害（同一目标 1 秒一次）
        AABB area = player.getBoundingBox().inflate(TORNADO_HIT_RADIUS);
        for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, area,
                e -> e.isAlive() && !isFriendly(player, e))) {
            if (!dedupe(target, "jiuwei:tornado_hit")) {
                continue;
            }
            float hp = wolfHp(player);
            float raw = target instanceof ServerPlayer ? hp * 0.5F : hp * 0.95F;
            float amount = tiered(player, target, raw);
            deal(player, target, amount);
            // 5% 延迟冻伤：0.5 秒后加冷冻值
            target.setTicksFrozen(Math.max(target.getTicksFrozen(), 60));
            target.push(0D, 1.1D, 0D);
            target.hurtMarked = true;
            level.sendParticles(ParticleTypes.SNOWFLAKE, target.getX(), target.getY() + 1.0D, target.getZ(),
                    24, 0.5D, 0.6D, 0.5D, 0.08D);
        }
        if (now % 4 == 0) {
            level.sendParticles(ParticleTypes.SNOWFLAKE, player.getX(), player.getY() + 1.0D, player.getZ(),
                    18, 1.8D, 1.4D, 1.8D, 0.12D);
            level.sendParticles(ParticleTypes.CLOUD, player.getX(), player.getY(), player.getZ(),
                    8, 1.4D, 0.4D, 1.4D, 0.05D);
        }
    }

    private static boolean isUnbreakable(BlockState state) {
        return state.is(Blocks.BEDROCK) || state.is(Blocks.BARRIER) || state.is(Blocks.COMMAND_BLOCK)
                || state.is(Blocks.CHAIN_COMMAND_BLOCK) || state.is(Blocks.REPEATING_COMMAND_BLOCK)
                || state.is(Blocks.END_PORTAL) || state.is(Blocks.END_PORTAL_FRAME)
                || state.is(Blocks.NETHER_PORTAL) || state.is(Blocks.END_GATEWAY)
                || state.is(Blocks.STRUCTURE_BLOCK) || state.is(Blocks.STRUCTURE_VOID)
                || state.is(Blocks.LIGHT);
    }

    // ---------------------------------------------------------------- 公共

    private static Optional<LivingEntity> nearestEnemy(ServerPlayer player, double range) {
        return player.serverLevel().getEntitiesOfClass(LivingEntity.class,
                        player.getBoundingBox().inflate(range),
                        e -> e.isAlive() && !isFriendly(player, e))
                .stream()
                .min(Comparator.comparingDouble(e -> e.distanceToSqr(player)));
    }

    public static boolean isFriendly(ServerPlayer player, LivingEntity e) {
        if (e == player) {
            return true;
        }
        if (e instanceof Player other) {
            return !player.canHarmPlayer(other);
        }
        if (e instanceof JiuweiFoxEntity fox) {
            return player.getUUID().equals(fox.getOwnerUUID());
        }
        if (e instanceof FrostwolfEntity wolf) {
            return player.getUUID().equals(wolf.getOwnerUUID());
        }
        if (SquadTeams.isAlly(player, e)) {
            return true;
        }
        // 0.6.54：被动 / 中立生物一律不打。
        // 这里以前只把玩家、队友、自家九尾/霜风狼、自家狼群算友好，于是牛、羊、猪、鸡、兔子、
        // 村民、铁傀儡、马驴、鱼这些全被当成"敌人"，宠物态的自主冰刃和近战就追着它们打。
        // 现在只认怪物类（僵尸/骷髅/苦力怕/蜘蛛/掠夺者/猪灵…）是敌人；
        // 敌方玩家的九尾与霜风狼在上面已单独判过（自家 true / 敌方 false）。
        if (e.getType().getCategory() != net.minecraft.world.entity.MobCategory.MONSTER) {
            return true;
        }
        // 自己的霜狼群（原版狼）
        return FrostwolfLink.isPackOf(e, player);
    }

    /** 冰封龙卷的落点：准星所指方块上方安全落点 → 前方 8 格 → 就近目标方向 */
    public static Vec3 tornadoAnchor(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(player.getLookAngle().scale(TORNADO_RANGE));
        var hit = level.clip(new net.minecraft.world.level.ClipContext(eye, end,
                net.minecraft.world.level.ClipContext.Block.COLLIDER,
                net.minecraft.world.level.ClipContext.Fluid.ANY, player));
        if (hit.getType() != net.minecraft.world.phys.HitResult.Type.MISS) {
            BlockPos above = BlockPos.containing(hit.getLocation()).above();
            while (above.getY() < level.getMaxBuildHeight() && !safe(level, above)) {
                above = above.above();
                if (above.getY() - player.getBlockY() > 6) {
                    break;
                }
            }
            if (safe(level, above)) {
                return Vec3.atBottomCenterOf(above);
            }
        }
        BlockPos forward = player.blockPosition().relative(player.getDirection(), 8);
        if (safe(level, forward)) {
            return Vec3.atBottomCenterOf(forward);
        }
        return player.getLookAngle().scale(TORNADO_RANGE).add(player.position());
    }

    private static boolean safe(ServerLevel level, BlockPos pos) {
        return level.getBlockState(pos.below()).isSolid()
                && level.getBlockState(pos).getFluidState().isEmpty()
                && level.getBlockState(pos.above()).getFluidState().isEmpty();
    }

    /** 非链接按 X：把伙伴召到准星位置，之后**由霜风狼自己冲**（玩家原地不动） */
    public static boolean summonTornado(ServerPlayer player) {
        FrostwolfEntity wolf = FrostwolfLink.findBound(player);
        if (wolf == null) {
            // 0.6.26：找不到狼时以前是静默 return false（玩家只觉得"按 X 没反应"），改成明说原因
            player.displayClientMessage(Component.literal(
                    "找不到你的霜风狼（还没召唤 / 已阵亡），先让它回到身边再按 X")
                    .withStyle(ChatFormatting.RED), true);
            return false;
        }
        if (!(player.level() instanceof ServerLevel level)) {
            return false;
        }
        // 0.6.28：宠物态只让狼冲，绝不把玩家自己甩出去（以前这里 return tornado(player)，
        // 结果未合体按 X 是玩家本人被龙卷带着撞墙破方块）
        if (Boolean.getBoolean("jiuwei.dbgskill")) {
            com.mojang.logging.LogUtils.getLogger().info("[jiuwei-dbg] summonTornado 进入 linked=" + FrostwolfLink.isLinked(player)
                    + " wolf=" + wolf.getUUID() + " ownerPos=" + player.position());
        }
        CompoundTag wd = wolf.getPersistentData();
        if (wd.getLong(K_WOLF_UNTIL) > level.getGameTime()) {
            player.displayClientMessage(Component.literal("霜风狼的龙卷还在冲").withStyle(ChatFormatting.GRAY), true);
            return false;
        }
        // 0.6.29：不再把狼 tp 到准星落点（落点回退到身边时狼会整个人糊在玩家脸上、还互相推挤）
        // 0.6.50：起点改回"主人身边"——宠物态跑多远都不该在远处放。先按 8 向 × 3 距找身边空位
        // （placeNearOwner 优先背后两斜角，正好不会贴在脸上），同一 tick 就从那儿起步，
        // 不会出现"传送完站着不动"的画面。
        com.ziyete.jiuwei.link.FrostwolfLink.placeNearOwner(wolf, player);
        Vec3 start = wolf.position();
        level.sendParticles(ParticleTypes.SNOWFLAKE, start.x, start.y + 0.5D, start.z,
                50, 1.0D, 0.6D, 1.0D, 0.08D);
        level.playSound(null, BlockPos.containing(start), SoundEvents.ENDERMAN_TELEPORT,
                SoundSource.PLAYERS, 1.0F, 1.4F);

        Vec3 look = player.getLookAngle();
        double len = Math.sqrt(look.x * look.x + look.z * look.z);
        double dx = len < 1.0E-4D ? 0D : look.x / len;
        double dz = len < 1.0E-4D ? 1D : look.z / len;
        wd.putLong(K_WOLF_UNTIL, level.getGameTime() + TORNADO_TICKS);
        wd.putDouble(K_WOLF_DX, dx);
        wd.putDouble(K_WOLF_DZ, dz);
        wolf.setAnimState(FrostwolfEntity.ANIM_FLICK, TORNADO_TICKS);
        // 冲刺期间把 AI 和物理全关掉：跟随主人的目标会把它拽回去，物理会把它和墙互相挤
        wolf.setNoAi(true);
        wolf.noPhysics = true;
        player.displayClientMessage(Component.literal("霜风狼自己冲出去了（冰封龙卷）")
                .withStyle(ChatFormatting.AQUA), true);
        return true;
    }

    /** 宠物态龙卷：每 tick 由 FrostwolfLink.tick 驱动，狼前进 + 沿途破坏 + 撞人结算 */
    public static void abortWolfTornado(FrostwolfEntity wolf) {
        CompoundTag wd = wolf.getPersistentData();
        if (!wd.contains(K_WOLF_UNTIL)) {
            return;
        }
        wd.remove(K_WOLF_UNTIL);
        wd.remove(K_WOLF_DX);
        wd.remove(K_WOLF_DZ);
        wolf.setNoAi(false);
        wolf.noPhysics = false;
        wolf.setDeltaMovement(Vec3.ZERO);
        wolf.setSprinting(false);
    }

    public static void tickWolfTornado(ServerLevel level, FrostwolfEntity wolf, ServerPlayer owner) {
        CompoundTag wd = wolf.getPersistentData();
        long until = wd.getLong(K_WOLF_UNTIL);
        if (until <= 0) {
            return;
        }
        long now = level.getGameTime();
        if (now >= until) {
            wd.remove(K_WOLF_UNTIL);
            wd.remove(K_WOLF_DX);
            wd.remove(K_WOLF_DZ);
            // 冲刺结束把 AI / 物理还给狼
            wolf.setNoAi(false);
            wolf.noPhysics = false;
            wolf.setDeltaMovement(Vec3.ZERO);
            wolf.setSprinting(false);
            return;
        }
        double dx = wd.getDouble(K_WOLF_DX);
        double dz = wd.getDouble(K_WOLF_DZ);
        // 跟着 AI 走会把它拽回主人身边，冲刺期间每 tick 掐掉寻路，位移由这里说了算
        // 0.6.29：改成直接摆坐标（move() 走碰撞会被墙体挤得来回弹，观感是狼在原地抽搐）
        wolf.getNavigation().stop();
        wolf.setDeltaMovement(Vec3.ZERO);
        wolf.setPos(wolf.getX() + dx * TORNADO_SPEED, wolf.getY(), wolf.getZ() + dz * TORNADO_SPEED);
        float yaw = (float) (Math.atan2(dz, dx) * (180.0D / Math.PI)) - 90.0F;
        wolf.setYRot(yaw);
        wolf.setYHeadRot(yaw);
        wolf.setSprinting(true);
        if (Boolean.getBoolean("jiuwei.dbgskill") && now % 10 == 0) {
            com.mojang.logging.LogUtils.getLogger().info("[jiuwei-dbg] 狼冲刺 tick wolfPos=" + wolf.position() + " ownerPos=" + owner.position());
        }
        BlockPos feet = wolf.blockPosition().below();
        for (int ox = -1; ox <= 2; ox++) {
            for (int oz = -1; oz <= 2; oz++) {
                for (int oy = 0; oy <= 2; oy++) {
                    BlockPos pos = feet.offset(ox, oy, oz);
                    BlockState state = level.getBlockState(pos);
                    if (state.isAir() || isUnbreakable(state)) {
                        continue;
                    }
                    level.destroyBlock(pos, false, wolf);
                }
            }
        }
        if (level.getBlockState(feet).isAir()) {
            level.setBlockAndUpdate(feet, Blocks.SNOW.defaultBlockState());
        }
        AABB area = wolf.getBoundingBox().inflate(TORNADO_HIT_RADIUS);
        for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, area,
                e -> e.isAlive() && !isFriendly(owner, e))) {
            if (!dedupe(target, "jiuwei:tornado_hit")) {
                continue;
            }
            float hp = wolfHp(owner);
            float raw = target instanceof ServerPlayer ? hp * 0.5F : hp * 0.95F;
            deal(owner, target, tiered(owner, target, raw));
            target.setTicksFrozen(Math.max(target.getTicksFrozen(), 60));
            target.push(0D, 1.1D, 0D);
            target.hurtMarked = true;
            level.sendParticles(ParticleTypes.SNOWFLAKE, target.getX(), target.getY() + 1.0D, target.getZ(),
                    24, 0.5D, 0.6D, 0.5D, 0.08D);
        }
        if (now % 4 == 0) {
            level.sendParticles(ParticleTypes.SNOWFLAKE, wolf.getX(), wolf.getY() + 1.0D, wolf.getZ(),
                    18, 1.8D, 1.4D, 1.8D, 0.12D);
            level.sendParticles(ParticleTypes.CLOUD, wolf.getX(), wolf.getY(), wolf.getZ(),
                    8, 1.4D, 0.4D, 1.4D, 0.05D);
        }
    }
}
