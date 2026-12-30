package com.ziyete.jiuwei.link;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import com.ziyete.jiuwei.skill.SkillKit;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.List;
import java.util.UUID;

/**
 * 形态被动（冰九尾 / 紫夜分开算）：
 *
 * 冰九尾 —— 免疫冰冻伤害与减速、细雪里能像游泳一样浮起来、雪地/冰面走得更快；
 *            链接时额外给被动飞行（沿用原有链接飞行），非链接时滑铲距离加成（Movement 里读标记）。
 * 紫夜   —— 免疫雷电伤害，被雷劈到加临时护体与力量；走路麻痹周围生物；
 *            非链接时钓鱼上鱼速度快 75%。
 * 两者共有：绑定九尾在场就给夜视；有概率白嫖不死图腾（九尾实体那边本来就每 8 分钟给一次）。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class FormPassive {

    private static final UUID SNOW_SPEED_ID = UUID.fromString("6d1f2a3b-4c5d-6e7f-8091-a2b3c4d5e6f7");
    private static final String SNOW_MODIFIER = "jiuwei:snow_speed";
    private static final String TAG_FISH_ACC = "jiuwei:fish_acc";
    private static final String TAG_WARM = "jiuwei:last_warm_tick";
    /** 上一 tick 是不是站在冰雪上（用来判定"刚脱离冰雪"的那一刻） */
    private static final String TAG_ON_SNOW = "jiuwei:on_snow";

    private FormPassive() {}

    /** 免伤：冰免疫冻结伤害，紫免疫雷电（同时给临时护体/力量）。链接与否都给。 */
    @SubscribeEvent
    public static void onHurt(LivingHurtEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.level().isClientSide) {
            return;
        }
        if (event.getAmount() <= 0.0F) {
            return;
        }
        int variant = SkillKit.variantOf(player);
        // 没有绑定九尾就什么都不给
        if (LinkState.findBoundAnywhere(player) == null) {
            return;
        }
        if (variant == 0 && event.getSource().is(DamageTypeTags.IS_FREEZING)) {
            event.setAmount(0.0F);
            player.setTicksFrozen(0);
            return;
        }
        if (variant == 1 && event.getSource().is(DamageTypeTags.IS_LIGHTNING)) {
            event.setAmount(0.0F);
            player.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 200, 1, true, true, true));
            player.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 200, 1, true, true, true));
            player.serverLevel().sendParticles(net.minecraft.core.particles.ParticleTypes.ELECTRIC_SPARK,
                    player.getX(), player.getY() + 1.0D, player.getZ(), 50, 0.6D, 1.0D, 0.6D, 0.25D);
            player.displayClientMessage(net.minecraft.network.chat.Component
                    .literal("雷电图腾：免疫雷伤 · 临时护体与力量")
                    .withStyle(net.minecraft.ChatFormatting.LIGHT_PURPLE), true);
        }
    }

    /** 每 tick 驱动：夜视、雪地加速、细雪上浮、紫夜麻痹光环、钓鱼加速、冻结清零 */
    public static void tick(ServerPlayer player) {
        JiuweiFoxEntity fox = LinkState.findBoundAnywhere(player);
        if (fox == null) {
            removeSnowSpeed(player);
            return;
        }
        int variant = SkillKit.variantOf(player);

        // 共有：夜视（不限距离，绑定着就有）
        MobEffectInstance nv = player.getEffect(MobEffects.NIGHT_VISION);
        if (nv == null || nv.getDuration() < 600) {
            player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION,
                    800, 0, true, false, true));
        }

        Vec3 motion = player.getDeltaMovement();
        boolean onSnow = standingOnSnowOrIce(player);
        boolean wasOnSnow = player.getPersistentData().getBoolean(TAG_ON_SNOW);
        if (onSnow) {
            applySnowSpeed(player);
        } else {
            removeSnowSpeed(player);
            // 刚脱离冰雪地形：白给 速度 II 15 秒（趁着"雪地加成"掉下来的惯性）
            if (wasOnSnow) {
                player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 300, 1, true, true, true));
                player.displayClientMessage(net.minecraft.network.chat.Component
                        .literal("冰雪加速 · 速度 II 15 秒")
                        .withStyle(net.minecraft.ChatFormatting.AQUA), true);
            }
        }
        if (onSnow != wasOnSnow) {
            player.getPersistentData().putBoolean(TAG_ON_SNOW, onSnow);
        }

        if (variant == 0) {
            // 冰冻：细雪里冻不起来
            if (player.getTicksFrozen() > 0) {
                player.setTicksFrozen(0);
            }
            // 细雪：上浮实际由客户端 PowderSnowSwim 执行（服务端改玩家速度无效），
            // 这里只负责清冻结条和缓慢，别再动 setPos 免得和客户端打架
            if (player.isInPowderSnow) {
                player.setTicksFrozen(0);
                if (player.tickCount % 10 == 0) {
                    player.removeEffect(MobEffects.MOVEMENT_SLOWDOWN);
                }
            }
        } else {
            // 紫夜：走路麻痹周围（链接时才开）
            if (LinkState.isLinked(player) && player.tickCount % 10 == 0) {
                List<LivingEntity> around = player.level().getEntitiesOfClass(LivingEntity.class,
                        player.getBoundingBox().inflate(6.0D),
                        e -> e != player && e.isAlive() && !SquadTeams.isAlly(player, e));
                for (LivingEntity e : around) {
                    e.addEffect(new MobEffectInstance(JiuweiMod.PARALYSIS.get(), 80, 0), player);
                }
            }
            // 钓鱼上鱼快 75%
            if (!LinkState.isLinked(player)) {
                accelerateFishing(player);
            }
            // 被雷劈到的临时护体：走上面的 onHurt
        }
    }

    private static boolean standingOnSnowOrIce(ServerPlayer player) {
        BlockPos below = player.blockPosition().below();
        var state = player.level().getBlockState(below);
        return state.is(Blocks.SNOW) || state.is(Blocks.SNOW_BLOCK) || state.is(Blocks.POWDER_SNOW)
                || state.is(Blocks.ICE) || state.is(Blocks.PACKED_ICE) || state.is(Blocks.BLUE_ICE)
                || state.is(Blocks.FROSTED_ICE);
    }

    private static void applySnowSpeed(ServerPlayer player) {
        AttributeInstance attr = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (attr == null) {
            return;
        }
        if (attr.getModifier(SNOW_SPEED_ID) == null) {
            attr.addTransientModifier(new AttributeModifier(SNOW_SPEED_ID, SNOW_MODIFIER,
                    0.45D, AttributeModifier.Operation.MULTIPLY_TOTAL));
        }
    }

    private static void removeSnowSpeed(ServerPlayer player) {
        AttributeInstance attr = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (attr != null && attr.getModifier(SNOW_SPEED_ID) != null) {
            attr.removeModifier(SNOW_SPEED_ID);
        }
    }

    /** 钓鱼：把 FishingHook 的 timeUntilLured 额外往前推（每 4 tick 推 3，等于快 75%） */
    private static void accelerateFishing(ServerPlayer player) {
        FishingHook hook = player.fishing;
        if (hook == null) {
            return;
        }
        CompoundTag data = player.getPersistentData();
        int acc = data.getInt(TAG_FISH_ACC) + 3;
        if (acc >= 4) {
            int cut = acc / 4;
            acc = acc % 4;
            try {
                java.lang.reflect.Field f = FishingHook.class.getDeclaredField("timeUntilLured");
                f.setAccessible(true);
                int left = f.getInt(hook);
                if (left > 0) {
                    f.setInt(hook, Math.max(0, left - cut));
                }
            } catch (Throwable ignored) {
            }
        }
        data.putInt(TAG_FISH_ACC, acc);
    }
}
