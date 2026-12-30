package com.ziyete.jiuwei.event;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import com.ziyete.jiuwei.link.Combat;
import com.ziyete.jiuwei.link.LinkState;
import com.ziyete.jiuwei.link.TrueDamage;
import com.ziyete.jiuwei.skill.JiuweiSkills;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.List;

/**
 * B 部分的服务端逻辑：
 * - 链接状态下的雷电免疫（受雷伤 -> 回血 + 临时减伤/攻击提升）
 * - 链接状态下近战附带寒冰与麻痹
 * - 复活锚点拦致命伤
 * - 玩家死亡重生后，九尾自动传送到玩家身边
 * - 技能 tick 驱动
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class JiuweiCombatEvents {

    private JiuweiCombatEvents() {}

    /** 近战基线伤害：空手 100，其它近战 200（走 LivingDamageEvent，绕开护甲减免） */
    private static final float UNARMED_DAMAGE = 100.0F;
    private static final float MELEE_DAMAGE = 200.0F;
    /** 同一只敌对生物被打 3 下还没死 -> 直接秒杀 */
    private static final java.util.Map<String, Integer> HIT_COUNT = new java.util.HashMap<>();
    /** 主人对某只怪的连击计数 [次数, 最后一次的 tick]：满 5 下九尾才加入 */
    private static final java.util.Map<String, long[]> ASSIST_HITS = new java.util.HashMap<>();
    /** 连击断档：10 秒没续上就从头数 */
    private static final long ASSIST_WINDOW = 200L;
    /** 苦力怕爆炸对玩家的伤害倍率（原版太温柔，抬到 1.5 倍） */
    private static final float CREEPER_BOOM_MULT = 1.5F;

    /** 主人打到怪了：记一次连击（满 5 下后九尾会自动加入） */
    public static void markAssistHit(Player player, LivingEntity target) {
        if (player == null || target == null || target instanceof Player) {
            return;
        }
        String key = player.getUUID() + "|" + target.getUUID();
        long now = player.tickCount;
        long[] v = ASSIST_HITS.computeIfAbsent(key, k -> new long[]{0L, 0L});
        if (now < v[1] || now - v[1] > ASSIST_WINDOW) {
            v[0] = 0L;
        }
        v[0]++;
        v[1] = now;
    }

    /** 主人对这只怪是不是已经打满 5 下（且还没断档） */
    public static boolean assistReady(Player player, LivingEntity target) {
        if (player == null || target == null) {
            return false;
        }
        long[] v = ASSIST_HITS.get(player.getUUID() + "|" + target.getUUID());
        if (v == null) {
            return false;
        }
        long now = player.tickCount;
        if (now < v[1] || now - v[1] > ASSIST_WINDOW) {
            return false;
        }
        return v[0] >= 5L;
    }

    private static boolean isMelee(LivingDamageEvent event) {
        return event.getSource().getDirectEntity() != null
                && event.getSource().getDirectEntity() == event.getSource().getEntity()
                && !event.getSource().is(DamageTypeTags.IS_PROJECTILE)
                && !event.getSource().is(DamageTypeTags.IS_EXPLOSION)
                && !event.getSource().is(DamageTypeTags.IS_FIRE)
                && !event.getSource().is(DamageTypeTags.IS_LIGHTNING);
    }

    /** 只有"弹道类的直接实体"才算枪械子弹/弓箭；技能（directEntity 是玩家）和爆炸/火焰都不算 */
    private static boolean isBulletOrArrow(net.minecraft.world.damagesource.DamageSource src) {
        if (src.is(DamageTypeTags.IS_EXPLOSION) || src.is(DamageTypeTags.IS_FIRE)
                || src.is(net.minecraft.world.damagesource.DamageTypes.MAGIC)
                || src.is(net.minecraft.world.damagesource.DamageTypes.INDIRECT_MAGIC)) {
            return false;
        }
        net.minecraft.world.entity.Entity direct = src.getDirectEntity();
        if (direct == null) {
            return false;
        }
        if (direct instanceof net.minecraft.world.entity.projectile.Projectile) {
            return true;
        }
        // TACZ 的动能弹不是原版 Projectile，按类名兜底识别
        String cn = direct.getClass().getName();
        return cn.contains("tacz") || cn.contains("KineticBullet");
    }

    /**
     * 受伤第一步：所有伤害先扣护甲板。
     * 挂在 LivingHurtEvent（护甲/附魔减免之前），所以近战、爆炸、摔落、中毒、火焰、
     * 模组自定义伤害都会先走护甲板；只有 /kill、虚空这类强制抹除不挡。
     * （不要同时挂在 LivingDamageEvent，否则一块板会被扣两次）
     */
    @SubscribeEvent
    public static void onPlayerHurtEarly(LivingHurtEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        net.minecraft.world.damagesource.DamageSource source = event.getSource();
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)
                || source.is(net.minecraft.world.damagesource.DamageTypes.FELL_OUT_OF_WORLD)) {
            return;
        }
        // 倒地期间锁血：不再吃普通伤害；但 0.6.16 起「敌方玩家阵营」打中要扣可救援窗口
        if (com.ziyete.jiuwei.link.Downed.isDowned(player)) {
            event.setCanceled(true);
            net.minecraft.world.entity.player.Player attacker =
                    com.ziyete.jiuwei.link.Squad.owningPlayer(source.getEntity());
            if (attacker == null) {
                attacker = com.ziyete.jiuwei.link.Squad.owningPlayer(source.getDirectEntity());
            }
            boolean enemy = attacker != null && attacker != player
                    && !com.ziyete.jiuwei.link.Squad.sameSquad(player, attacker);
            // 0.6.16：倒地扣秒跟九尾免伤走同一个开关入口（模组开关优先，没设才回落原版）
            boolean pvp = com.ziyete.jiuwei.link.PvpSwitch.enabled(player.getServer());
            if (enemy && pvp) {
                int seconds = com.ziyete.jiuwei.link.WeaponClass.secondsFor(source);
                com.ziyete.jiuwei.link.Downed.shortenWindow(player, seconds * 20,
                        attacker.getName().getString());
            }
            return;
        }
        // 0.4.133：进战时间戳挪到这里记 —— 以前只在 LivingDamage 记，
        // 一些模组/枪械伤害走完 Hurt 就被护甲板吃掉、Damage 分支提前 return，
        // 结果"刚挨打就判定脱战"，呼吸回甲立刻起来。
        com.ziyete.jiuwei.link.Combat.mark(player);
        // 原版生物统一加强：僵尸 30 一下（一块护甲板 5 下）、苦力怕/自爆幻翼统一 60；先换伤害再让护甲板吸收
        com.ziyete.jiuwei.link.MobDamageBoost.apply(event);
        com.ziyete.jiuwei.link.DamageWatch.onHurt(player, source, event.getAmount());
        float left = com.ziyete.jiuwei.link.ArmorPlates.absorb(player, event.getAmount());
        // 行为学习：不管是什么模组的生物，只要它打了玩家，九尾就记住这种怪
        if (source.getEntity() instanceof net.minecraft.world.entity.LivingEntity attacker) {
            com.ziyete.jiuwei.entity.HorrorMobs.learn(attacker, player);
        }
        if (Boolean.getBoolean("jiuwei.featuretest")) {
            com.mojang.logging.LogUtils.getLogger().info("[特测] 伤害入站 类型={} 量={} 剩余={} 板={}",
                    source.getMsgId(), event.getAmount(), left,
                    com.ziyete.jiuwei.link.ArmorPlates.getCurrent(player));
        }
        if (left < event.getAmount()) {
            event.setAmount(Math.max(0.0F, left));
        }
    }

    /** 雷电免疫：链接形态下挨雷不掉血，反而回血 + 临时增益 */
    @SubscribeEvent
    public static void onLivingDamage(LivingDamageEvent event) {
        // 0.6.19：霜风狼被动"免疫冰伤"——带着霜风狼的时候，冰冻/细雪冻伤一律不吃
        if (event.getEntity() instanceof ServerPlayer wolfOwner
                && event.getSource().is(net.minecraft.world.damagesource.DamageTypes.FREEZE)
                && com.ziyete.jiuwei.link.FrostwolfLink.isImmuneToFreeze(wolfOwner)) {
            wolfOwner.setTicksFrozen(0);
            event.setAmount(0.0F);
            event.setCanceled(true);
            return;
        }
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            // 经济：命中敌对生物固定 +10（村民、动物、宠物一律不给）
            // 枪械/弓箭的伤害挂在子弹实体上，顺着 owner 找回开枪的人
            ServerPlayer earner = com.ziyete.jiuwei.util.KillerResolver.playerOf(event.getSource());
            if (earner != null
                    && com.ziyete.jiuwei.entity.HorrorMobs.isHostileish(event.getEntity())
                    && event.getAmount() > 0.0F && event.getAmount() < 1.0E6F) {
                // 0.4.133：枪械/弓箭的伤害挂在子弹实体上，走不到上面那条 attacker 分支，
                // 顺着 owner 找回开枪的人再记一次进战
                com.ziyete.jiuwei.link.Combat.mark(earner);
                com.ziyete.jiuwei.economy.Wallet.add(earner,
                        com.ziyete.jiuwei.economy.Wallet.HIT_BOUNTY);
            }
            // 0.4.133：自己出手也算进战 —— 不然只打怪不挨打时，
            // 战斗计时一直是"很久以前"，一枪打出去护甲就开始回
            if (event.getSource().getEntity() instanceof ServerPlayer attacker
                    && event.getAmount() > 0.0F) {
                com.ziyete.jiuwei.link.Combat.mark(attacker);
            }
            // 攻击方是玩家、目标不是玩家：近战按基线重算，枪械/弓箭只乘等级倍率
            if (event.getSource().getEntity() instanceof ServerPlayer attacker
                    && event.getAmount() < 1.0E6F) {
                int lv = com.ziyete.jiuwei.item.WeaponUpgrade.getLevel(attacker.getMainHandItem());
                if (isMelee(event)) {
                    float base = attacker.getMainHandItem().isEmpty() ? UNARMED_DAMAGE : MELEE_DAMAGE;
                    if (lv > 0) {
                        base *= (float) com.ziyete.jiuwei.item.WeaponUpgrade.multiplier(lv);
                    }
                    if (LinkState.isLinked(attacker)) {
                        base += 4.0F;
                    }
                    event.setAmount(base);
                } else if (lv > 0 && isBulletOrArrow(event.getSource())) {
                    // 枪械子弹 / 弓箭：保留弹道算出来的原始伤害，再吃武器等级倍率
                    // 注意：只认"直接实体是弹道"的伤害，技能（indirectMagic 的直伤实体是玩家）不吃倍率
                    event.setAmount(event.getAmount()
                            * (float) com.ziyete.jiuwei.item.WeaponUpgrade.multiplier(lv));
                }
            }
            return;
        }

        Combat.mark(player);

        // 兜底：有些模组/伤害路径只发 LivingDamage 不发 LivingHurt（比如直接算完再 setAmount），
        // 这时护甲板会整个漏掉。同一 tick 已经吃过就不再重复扣（ArmorPlates 里有防重）。
        net.minecraft.world.damagesource.DamageSource src0 = event.getSource();
        if (!src0.is(DamageTypeTags.BYPASSES_INVULNERABILITY)
                && !src0.is(net.minecraft.world.damagesource.DamageTypes.FELL_OUT_OF_WORLD)
                && !com.ziyete.jiuwei.link.Downed.isDowned(player)
                && !com.ziyete.jiuwei.link.ArmorPlates.absorbedThisTick(player)
                && event.getAmount() > 0.0F) {
            com.ziyete.jiuwei.link.DamageWatch.onHurt(player, src0, event.getAmount());
            float left0 = com.ziyete.jiuwei.link.ArmorPlates.absorb(player, event.getAmount());
            if (left0 < event.getAmount()) {
                event.setAmount(Math.max(0.0F, left0));
            }
        }

        // 倒地：致命伤害不直接死，先进入倒地等救援（/kill 例外；虚空只认自制维度）
        boolean voidDamage = event.getSource().is(net.minecraft.world.damagesource.DamageTypes.FELL_OUT_OF_WORLD);
        boolean voidRescuable = voidDamage && com.ziyete.jiuwei.link.SafeSpot.isOwnDimension(player);
        if (voidDamage) {
            // 诊断：看一眼虚空判定到底在什么高度触发（创造模式实测用）
            com.mojang.logging.LogUtils.getLogger().info(
                    "[虚空判定] y={} x={} z={} 维度={} 血量={} 已倒地={} 可自救={}",
                    String.format("%.1f", player.getY()),
                    String.format("%.1f", player.getX()),
                    String.format("%.1f", player.getZ()),
                    player.level().dimension().location(),
                    player.getHealth(),
                    com.ziyete.jiuwei.link.Downed.isDowned(player),
                    voidRescuable);
        }
        // 自制维度掉虚空：1.20.1 的虚空伤害只有每次 4 点（每 tick 一次），等"打到没血"要磨好几秒，
        // 所以一沾上虚空就立刻抬回落脚点 —— 只传送，不倒地（人被救回安全点就算过关，
        // 不再顺带送一条命；抬回来后自带 3 秒抗性保护）。
        // 自制维度掉虚空：1.20.1 的虚空伤害只有每次 4 点（每 tick 一次），等"打到没血"要磨好几秒，
        // 所以一沾上虚空就立刻抬回落脚点 —— 只传送，不倒地（人被救回安全点就算过关，
        // 不再顺带送一条命；抬回来后自带 3 秒抗性保护）。
        // 已经倒地的也会被抬回来（状态保持倒地，免得在虚空里被一格格磨死）。
        if (voidRescuable) {
            if (com.ziyete.jiuwei.link.SafeSpot.rescue(player)) {
                event.setCanceled(true);
                return;
            }
        }
        boolean lethalAllowed = voidDamage
                // 其他维度的虚空走原版（生命归零、不倒地）
                ? false
                : event.getAmount() < 1.0E6F
                && !event.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY);
        // 0.6.63：合体态致命伤 —— 先让伙伴替你倒下（解合 + 伙伴真死读秒 + 玩家一次性回满），
        // 这一下不落地；伙伴已经死了，之后没有挡刀的，再致命才直接进倒地。
        if (!com.ziyete.jiuwei.link.Downed.isDowned(player)
                && event.getAmount() >= player.getHealth()
                && lethalAllowed
                && (com.ziyete.jiuwei.link.LinkState.isLinked(player)
                        || com.ziyete.jiuwei.link.FrostwolfLink.isLinked(player))
                && (com.ziyete.jiuwei.link.FoxRevive.foxSacrifice(player)
                        || com.ziyete.jiuwei.link.WolfRevive.wolfSacrifice(player))) {
            player.setHealth(player.getMaxHealth());
            event.setAmount(0.0F);
            return;
        }
        if (!com.ziyete.jiuwei.link.Downed.isDowned(player)
                && event.getAmount() >= player.getHealth()
                && lethalAllowed) {
            event.setCanceled(true);
            com.ziyete.jiuwei.link.Downed.enter(player);
            return;
        }

        // 免死符：防一次必死伤害，保底 10 点
        if (event.getAmount() >= player.getHealth()
                && com.ziyete.jiuwei.link.ArmorPlates.hasLastStand(player)
                && com.ziyete.jiuwei.link.ArmorPlates.lastStandReady(player)) {
            com.ziyete.jiuwei.link.ArmorPlates.triggerLastStand(player);
            event.setAmount(0.0F);
            player.setHealth(Math.min(player.getMaxHealth(), 10.0F));
            if (player.level() instanceof ServerLevel level) {
                level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING,
                        player.getX(), player.getY() + 1.2D, player.getZ(), 60, 0.6D, 0.9D, 0.6D, 0.4D);
                level.playSound(null, player.blockPosition(), SoundEvents.TOTEM_USE,
                        SoundSource.PLAYERS, 1.0F, 1.0F);
            }
            player.displayClientMessage(Component.literal("免死符生效 · 保留 10 点生命")
                    .withStyle(ChatFormatting.GOLD), true);
            com.ziyete.jiuwei.link.PlayerLines.savedFromDeath(player);
            return;
        }

        // 护甲板已在 LivingHurtEvent 阶段先吃掉了，这里不再重复扣

        // 0.6.59：链接态放行九尾或霜风狼任一 —— 原来只认九尾的 TAG_LINKED，
        // 狼合体态在这里就被早退挡掉，于是血量归零时解体 / 读秒 / 倒地全都不触发
        if (!(LinkState.isLinked(player) || com.ziyete.jiuwei.link.FrostwolfLink.isLinked(player))
                || event.getAmount() <= 0.0F) {
            return;
        }

        // 雷电：紫夜专属（冰九尾不吃这条）
        if (event.getSource().is(DamageTypeTags.IS_LIGHTNING)
                && com.ziyete.jiuwei.skill.SkillKit.variantOf(player) == 1) {
            event.setAmount(0.0F);
            player.setHealth(Math.min(player.getMaxHealth(), player.getHealth() + 8.0F));
            player.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 200, 1, true, true, true));
            player.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 200, 1, true, true, true));
            ServerLevel level = player.serverLevel();
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                    player.getX(), player.getY() + 1.0D, player.getZ(), 60, 0.6D, 1.0D, 0.6D, 0.25D);
            level.playSound(null, player.blockPosition(), SoundEvents.LIGHTNING_BOLT_IMPACT,
                    SoundSource.PLAYERS, 1.0F, 1.5F);
            player.displayClientMessage(Component.literal("雷电被九尾之力吞没：生命回复 · 临时护体")
                    .withStyle(ChatFormatting.AQUA), true);
            return;
        }

        // 链接生命值被打空：不是玩家死，是九尾替你倒下 -> 立刻变回玩家，3 秒倒计时后归位
        if (event.getAmount() >= player.getHealth()
                && com.ziyete.jiuwei.link.FoxRevive.foxSacrifice(player)) {
            event.setAmount(0.0F);
            return;
        }

        // 0.6.51：霜风狼合体态同样挡刀 —— 链接生命值被打空，是狼替你倒下，玩家不死
        if (event.getAmount() >= player.getHealth()
                && com.ziyete.jiuwei.link.WolfRevive.wolfSacrifice(player)) {
            event.setAmount(0.0F);
            return;
        }

        // 致命伤 -> 复活锚点
        if (event.getAmount() >= player.getHealth() && JiuweiSkills.tryRevive(player)) {
            event.setAmount(0.0F);
        }
    }

    /** 近战强化：链接形态下的近战附带寒冰与短麻痹；任何生物挨九尾三下没死就被抹掉 */
    @SubscribeEvent
    public static void onLivingHurt(LivingHurtEvent event) {
        LivingEntity target = event.getEntity();
        if (target.level().isClientSide || target instanceof Player) {
            return;
        }
        net.minecraft.world.entity.Entity src = event.getSource().getEntity();
        if (src == null || src == target) {
            return;
        }

        // 谁算"九尾出手"：链接变身的玩家本人，或者九尾本体
        ServerPlayer player = null;
        if (src instanceof ServerPlayer sp) {
            if (!LinkState.isLinked(sp)) {
                return;
            }
            player = sp;
        } else if (!(src instanceof JiuweiFoxEntity)) {
            return;
        }

        // 三击必杀：同一个目标被同一个九尾打到第 3 下还活着，直接抹掉（不限生物类型）
        // 计数已经提前到"出手"那一刻（AttackEntityEvent / 九尾 doHurtTarget），
        // 这里只负责正常怪身上的寒冰与麻痹，避免和"打不动也计数"重复加一
        if (target.isDeadOrDying()) {
            HIT_COUNT.remove(src.getUUID() + "|" + target.getUUID());
        }

        if (player == null) {
            // 九尾本体咬的：给点寒冰就够了，不额外叠状态
            return;
        }
        target.addEffect(new MobEffectInstance(JiuweiMod.PARALYSIS.get(), 60, 0), player);
        target.setTicksFrozen(Math.max(target.getTicksFrozen(), 100));
        if (player.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.SNOWFLAKE,
                    target.getX(), target.getY() + 1.0D, target.getZ(), 20, 0.4D, 0.6D, 0.4D, 0.05D);
        }
    }

    /**
     * 出手即计数：链接玩家砍到活体目标时，不管这一下有没有被免伤吃掉都算一次。
     * 这样"机制怪打不动"也能在第三下触发抹除；前两下被免伤挡住的，走真伤补一次。
     */
    @SubscribeEvent
    public static void onAttackEntity(net.minecraftforge.event.entity.player.AttackEntityEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        // 九尾的"帮忙"门槛：主人对同一只怪打满 5 下，它才会加入（不管有没有合体）
        if (event.getTarget() instanceof LivingEntity assist && !(assist instanceof Player)) {
            markAssistHit(player, assist);
        }
        if (!LinkState.isLinked(player)) {
            return;
        }
        if (event.getTarget() instanceof Player) {
            return;
        }
        net.minecraft.world.entity.Entity target = event.getTarget();
        net.minecraft.world.damagesource.DamageSource source = player.damageSources().playerAttack(player);
        float expect = meleeExpect(player);
        strike(target, player, source, expect);
        // 本来就是"硬免伤"的直接补真伤；override hurt 那种交给看门狗下一 tick 补
        if (target instanceof LivingEntity living && living.isInvulnerableTo(source)) {
            TrueDamage.hit(living, expect, source);
            event.setCanceled(true);
        }
    }

    /** 玩家这一下的预期伤害：沿用模组自己的近战基线（空手 100 / 持近战 200） */
    private static float meleeExpect(ServerPlayer player) {
        net.minecraft.world.item.ItemStack held = player.getMainHandItem();
        boolean armed = !held.isEmpty() && held.getAttributeModifiers(
                net.minecraft.world.entity.EquipmentSlot.MAINHAND).containsKey(
                net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE);
        return armed ? MELEE_DAMAGE : UNARMED_DAMAGE;
    }

    /** 同一 tick 里 melee(LivingHurt) 和 AttackEntity 会各来一次，靠它去重 */
    private static final java.util.Map<String, Long> LAST_STRIKE = new java.util.concurrent.ConcurrentHashMap<>();

    /** 三击必杀的统一入口：计数 -> 第 3 下抹除 -> 前两下登记免伤看门狗 */
    public static void strike(net.minecraft.world.entity.Entity target, net.minecraft.world.entity.Entity src,
                              net.minecraft.world.damagesource.DamageSource source, float expect) {
        if (target instanceof Player || src == null || src == target || target == null) {
            return;
        }
        if (TrueDamage.isInternal()) {
            return;
        }
        // 自己人不进"三击必杀"：伤害已经在 SquadEvents 里被拦成 0，
        // 这里再计数就会在第 3 下 hardKillAny 把自家九尾/霜风狼直接抹除（0.6.55）。
        if (com.ziyete.jiuwei.link.Squad.isFriendly(src, target)) {
            return;
        }
        String key = src.getUUID() + "|" + target.getUUID();
        // 同一 tick 重复上报（近战同时触发 AttackEntityEvent 和 LivingAttackEvent，枪械也只该算一次）
        long now = target.level().getGameTime();
        Long last = LAST_STRIKE.put(key, now);
        if (last != null && last == now) {
            return;
        }
        if (LAST_STRIKE.size() > 512) {
            LAST_STRIKE.clear();
        }
        int hits = HIT_COUNT.merge(key, 1, Integer::sum);
        String tid = target.getType().toShortString();
        if (hits == 1) {
            // 第一次命中就记一笔，日志里能看出到底是哪只怪（"打不死"的排查全靠这行）
            com.mojang.logging.LogUtils.getLogger().info("[九尾] 锁定 目标={} 来源={} 活体={}",
                    tid, src.getType().toShortString(), target instanceof LivingEntity);
        }
        if (Boolean.getBoolean("jiuwei.killtest") || Boolean.getBoolean("jiuwei.ultdebug")) {
            com.mojang.logging.LogUtils.getLogger().info("[秒杀自检] 计数={} 目标={} 来源={} 血量={}",
                    hits, tid, src.getType().toShortString(),
                    target instanceof LivingEntity living ? living.getHealth() : -1.0F);
        }
        if (hits >= 3) {
            HIT_COUNT.remove(key);
            // 机制怪（hurt 直接 return false / 长期无敌 / 压根不是活体）走通杀：摘无敌标记 + 清零 + 移除 + discard
            TrueDamage.hardKillAny(target, source);
            if (target.level() instanceof ServerLevel level) {
                level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME,
                        target.getX(), target.getY() + 1.0D, target.getZ(),
                        40, 0.4D, 0.6D, 0.4D, 0.1F);
                level.playSound(null, target.blockPosition(), SoundEvents.WITHER_DEATH,
                        SoundSource.PLAYERS, 0.7F, 1.4F);
            }
            if (src instanceof ServerPlayer sp) {
                sp.displayClientMessage(Component.literal("九尾裁决 · 直接抹除")
                        .withStyle(ChatFormatting.LIGHT_PURPLE), true);
            }
            com.mojang.logging.LogUtils.getLogger().info("[秒杀自检] 触发三击必抹除 目标={} 已移除={}",
                    tid, target.isRemoved());
            return;
        }
        if (target instanceof LivingEntity living) {
            TrueDamage.watch(living, expect, source);
        }
    }

    /**
     * 任何来源的攻击都记账（近战、枪械、弓弩、爆炸全走这里）。
     * 注意挂的是 LivingAttackEvent，它在 isInvulnerableTo 判定之前触发：
     * 那只"打不死"的树形怪就算伤害被免疫吃掉，链接状态下打满 3 下照样直接抹除。
     */
    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOWEST)
    public static void onAnyAttack(net.minecraftforge.event.entity.living.LivingAttackEvent event) {
        if (TrueDamage.isInternal()) {
            return;
        }
        LivingEntity victim = event.getEntity();
        if (victim.level().isClientSide || victim instanceof Player) {
            return;
        }
        net.minecraft.world.entity.Entity src = event.getSource().getEntity();
        ServerPlayer player = null;
        if (src instanceof ServerPlayer sp) {
            player = sp;
        } else if (src instanceof com.ziyete.jiuwei.entity.JiuweiFoxEntity fox
                && fox.getOwner() instanceof ServerPlayer owner) {
            player = owner;
        }
        if (player == null || !com.ziyete.jiuwei.link.LinkState.isLinked(player)) {
            return;
        }
        strike(victim, src, event.getSource(), Math.max(1.0F, event.getAmount()));
    }

    /** 吃完/喝完一件东西：护甲板、药剂各有一句玩家自述 */
    @SubscribeEvent
    public static void onUseItemFinish(net.minecraftforge.event.entity.living.LivingEntityUseItemEvent.Finish event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            com.ziyete.jiuwei.link.PlayerLines.tickUseItem(player, event.getItem());
        }
    }

    /** 每 20 tick 兜底：链接状态下确保能飞 */
    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.player instanceof ServerPlayer startPlayer
                && event.phase == TickEvent.Phase.START) {
            // 降落伞缓降：必须在玩家物理计算之前钉住竖直速度，END 阶段再 clamp 会被重力拉快
            com.ziyete.jiuwei.link.Parachute.tickStart(startPlayer);
            // 蛋的对话期间：把玩家钉在原地，只能站着打字
            com.ziyete.jiuwei.link.EggEvent.hold(startPlayer);
            return;
        }
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (!(event.player instanceof ServerPlayer player)) {
            return;
        }
        // 宠物头像状态（每秒推一次，三种状态见 FoxHudSync）
        com.ziyete.jiuwei.link.FoxHudSync.tick(player);
        // 已经死透的人：下面这些回血/护甲/氧气系统一律不许碰，
        // 否则会把人从 0 血抬回 1 血 → 服务端认为"他没死"，客户端的重生请求被忽略 →
        // 点"重生"一直卡在死亡界面（只有"标题屏幕"能点）。重生流程交回原版。
        if (!player.isAlive() || player.isDeadOrDying() || player.getHealth() <= 0.0F) {
            return;
        }
        // 护甲板回充 / 氧气瓶 / 豚游（回充要先脱战）
        com.ziyete.jiuwei.link.FoxRevive.tick(player);
        // 九尾在身边：把监守者的「黑暗」效果驱散掉，画面不会再突然一黑
        com.ziyete.jiuwei.link.WardenShield.tick(player);
        // 饥饿减速：每秒把 exhaustion 打折，饱食度掉得慢一些（全局，不看链接）
        com.ziyete.jiuwei.link.HungerFlow.tick(player);
        com.ziyete.jiuwei.link.ArmorPlates.tick(player);
        // 「循环利用」铭刻：到点把 Q/E 槽里的投掷物从背包同种物品补回上限
        com.ziyete.jiuwei.link.TacticalSlots.tickRecycle(player);
        // 加特林：无限子弹（弹匣/备弹补满）+ 压过热（自己 5 tick 节流，只认主手）
        com.ziyete.jiuwei.item.MinigunTweaks.tick(player, false);
        // 生命保险：血量掉到 5 颗心以下立刻补一口（有生命上限铭刻则补得更多）
        com.ziyete.jiuwei.link.LowHpGuard.tick(player);
        com.ziyete.jiuwei.link.Combat.tick(player);
        // 玩家传送（/tp、末影珍珠、回城、出生点跳转）时把九尾当场一起带走：
        // 每 tick 记位置，单 tick 跳 10 格以上就判定为传送，不管多远都搬过来
        // 九尾吟唱储备：每 60 秒回 1 次，最多 5 次（不倒地也要走）
        com.ziyete.jiuwei.link.Downed.tickChantCharges(player);
        com.ziyete.jiuwei.link.FoxFollow.onPlayerTick(player);
        // 越战越勇的 10 秒回血窗口（不吃饥饿）
        com.ziyete.jiuwei.link.Fervor.tick(player);
        // 降落伞：缓降 + 落地自动收伞
        com.ziyete.jiuwei.link.Parachute.tick(player);
        if (player.tickCount % 20 == 0) {
            // 护甲板只在背包里堆 32 块，多了掉在脚边
            com.ziyete.jiuwei.link.ArmorPlates.trimOverflow(player);
            // 九尾 10 格内给夜视，出范围只留 3 秒
            com.ziyete.jiuwei.link.FoxAura.tick(player);
            // 蛋丢了满一天没捡 / 蛋消失了 -> 紫夜的对话
            com.ziyete.jiuwei.link.EggEvent.tick(player, player.getServer());
            // SSC 形态一变就把新的技能清单重发一遍（不然界面还停在上一个形态的技能）
            com.ziyete.jiuwei.link.SscFormSync.tick(player);
        }
        if (player.tickCount % 40 == 0) {
            applySwimBonus(player);
            applyReach(player);
            // 合体期间把本体拴在身边：飞得再远也不会丢
            if (com.ziyete.jiuwei.link.LinkState.isLinked(player)) {
                com.ziyete.jiuwei.link.LinkState.tetherBoundFox(player);
            }
            // 主人换维度（下界 / 末地 / 别的模组维度）时，绑定的九尾跟着搬过去
            com.ziyete.jiuwei.link.FoxFollow.tick(player);
            // 主手 tacz 枪：按强化等级同步主弹匣容量（换枪 / 重进世界都能对上）
            com.ziyete.jiuwei.item.TaczLink.syncHeldCapacity(player);
        }
        // 破甲疾：使用物品（打护甲板 / 换弹 / 吃东西）时不减速
        if (player.tickCount % 2 == 0) {
            tickBreakFree(player);
        }
        // 台词：换完弹 / 附近冒出敌对生物（反射查弹量降到 10 次/秒）
        if (player.tickCount % 2 == 0) {
            com.ziyete.jiuwei.link.PlayerLines.tickReload(player);
        }
        com.ziyete.jiuwei.link.PlayerLines.tickSpotHostile(player);
        // 冲刺速度加成
        com.ziyete.jiuwei.link.Movement.tick(player);
        // 耐饥腹：饥饿消耗 -60%（用缓慢补饱食度近似）
        if (com.ziyete.jiuwei.link.ArmorPlates.hasHungerSave(player) && player.tickCount % 100 == 0) {
            if (player.getFoodData().getFoodLevel() < 20) {
                player.getFoodData().eat(1, 0.5F);
            }
        }
        if (!LinkState.isLinked(player)) {
            return;
        }
        // 头顶有空气才给飞：一格高的矿洞里不让飘起来，免得卡墙/影响挖矿
        // 创造/旁观本来就靠游戏模式飞，这条不能把他们按在地上
        if (player.tickCount % 20 == 0 && !player.isCreative() && !player.isSpectator()) {
            boolean headroom = player.level().isEmptyBlock(player.blockPosition().above(2));
            if (player.getAbilities().mayfly != headroom) {
                player.getAbilities().mayfly = headroom;
                if (!headroom) {
                    player.getAbilities().flying = false;
                }
                player.onUpdateAbilities();
            }
        }
        if (Boolean.getBoolean("jiuwei.killtest")) {
            killTest(player);
        }
    }

    /** 三击必杀自检（-Djiuwei.killtest=true）：造一只 300 血的僵尸，用"链接形态攻击"打三下 */
    private static net.minecraft.world.entity.Mob VICTIM;
    private static int KILL_STEP;

    private static void killTest(ServerPlayer player) {
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }
        if (KILL_STEP == 0 && player.tickCount > 120) {
            net.minecraft.world.entity.Mob mob = net.minecraft.world.entity.EntityType.ZOMBIE.create(level);
            if (mob != null) {
                mob.setPos(player.getX() + 2.0D, player.getY(), player.getZ());
                mob.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH)
                        .setBaseValue(100000.0D);
                mob.setHealth(100000.0F);
                mob.setPersistenceRequired();
                mob.setNoAi(true);
                level.addFreshEntity(mob);
                VICTIM = mob;
                KILL_STEP = 1;
                com.mojang.logging.LogUtils.getLogger().info("[秒杀自检] 僵尸就位 生命={}", mob.getHealth());
            }
            return;
        }
        if (VICTIM == null || KILL_STEP > 3) {
            return;
        }
        if (!VICTIM.isAlive()) {
            com.mojang.logging.LogUtils.getLogger().info("[秒杀自检] 目标已被其它来源打死（测试第 {} 下之前）", KILL_STEP);
            KILL_STEP = 9;
            return;
        }
        if (player.tickCount % 20 != 0) {
            return;
        }
        boolean hurt = VICTIM.hurt(player.damageSources().playerAttack(player), 1.0F);
        com.mojang.logging.LogUtils.getLogger().info("[秒杀自检] 第 {} 下 命中={} 剩余生命={}",
                KILL_STEP, hurt, VICTIM.getHealth());
        KILL_STEP++;
        if (!VICTIM.isAlive()) {
            com.mojang.logging.LogUtils.getLogger().info("[秒杀自检] 目标已死亡，三击生效");
        }
    }

    private static final java.util.UUID BREAKFREE_UUID =
            java.util.UUID.fromString("c4b9a1e2-77d3-4a51-9f0c-2e6d8b1a3f55");

    /** 破甲疾 / 快手：换弹、进食、装护甲板时不减速 */
    private static void tickBreakFree(ServerPlayer player) {
        var speed = player.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
        if (speed == null) {
            return;
        }
        // 破甲疾（专做不减速）和快手（换弹/进食/护甲板全包）都吃这套
        boolean marked = com.ziyete.jiuwei.link.ArmorPlates.hasBreakFree(player)
                || com.ziyete.jiuwei.link.ArmorPlates.hasQuickHand(player);
        boolean taczBusy = marked && com.ziyete.jiuwei.item.QuickReload.isTaczBusy(player);
        boolean using = player.isUsingItem();
        boolean busy = using || taczBusy;
        boolean applied = speed.getModifier(BREAKFREE_UUID) != null;
        if (busy && marked && !applied) {
            // 原版「使用物品」会把前进/平移输入压到 20%，速度补 5 倍正好抵回来
            speed.addTransientModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                    BREAKFREE_UUID, "jiuwei_breakfree",
                    4.0D, net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.MULTIPLY_BASE));
        } else if (!busy && applied) {
            speed.removeModifier(BREAKFREE_UUID);
        }
        // TACZ 换弹会强制退出疾跑，体感就是"一换弹就跑不动"：铭刻过的边换弹边保持疾跑
        if (taczBusy && marked && player.zza > 0.0F && !player.isShiftKeyDown()
                && !player.isInWater() && player.getFoodData().getFoodLevel() > 6) {
            if (!player.isSprinting()) {
                player.setSprinting(true);
            }
        }
    }

    private static final java.util.UUID REACH_UUID =
            java.util.UUID.fromString("8d1f4a6c-2b90-4be1-9c33-5a7e0d2f6b11");
    private static final java.util.UUID REACH_LINK_UUID =
            java.util.UUID.fromString("8d1f4a6c-2b90-4be1-9c33-5a7e0d2f6b12");
    private static final java.util.UUID BLOCK_REACH_UUID =
            java.util.UUID.fromString("8d1f4a6c-2b90-4be1-9c33-5a7e0d2f6b13");

    /**
     * 近战攻击距离（1.20.1 Forge 自带 forge:entity_reach 属性，默认 3 格）：
     * 普通 +0.75，链接形态再多 +0.75，加起来 4.5 格，挥刀不再"贴着才能打"。
     * 顺带给方块交互距离 +0.25，开箱挖矿手感一致。
     */
    private static void applyReach(ServerPlayer player) {
        var reach = player.getAttribute(net.minecraftforge.common.ForgeMod.ENTITY_REACH.get());
        if (reach != null) {
            if (reach.getModifier(REACH_UUID) == null) {
                reach.addPermanentModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                        REACH_UUID, "jiuwei_reach", 0.75D,
                        net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADDITION));
            }
            boolean linked = LinkState.isLinked(player);
            boolean applied = reach.getModifier(REACH_LINK_UUID) != null;
            if (linked && !applied) {
                reach.addPermanentModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                        REACH_LINK_UUID, "jiuwei_reach_link", 0.75D,
                        net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADDITION));
            } else if (!linked && applied) {
                reach.removeModifier(REACH_LINK_UUID);
            }
        }
        var blockReach = player.getAttribute(net.minecraftforge.common.ForgeMod.BLOCK_REACH.get());
        if (blockReach != null && blockReach.getModifier(BLOCK_REACH_UUID) == null) {
            blockReach.addPermanentModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                    BLOCK_REACH_UUID, "jiuwei_block_reach", 0.25D,
                    net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADDITION));
        }
    }

    /** 豚游：水里持续给一点推进，游起来明显更快 */
    private static void applySwimBonus(ServerPlayer player) {
        if (!com.ziyete.jiuwei.link.ArmorPlates.hasSwim(player)) {
            return;
        }
        if (!player.isInWater()) {
            return;
        }
        net.minecraft.world.phys.Vec3 motion = player.getDeltaMovement();
        player.setDeltaMovement(motion.x * 1.18D, motion.y, motion.z * 1.18D);
        player.hurtMarked = true;
    }

    /** -Djiuwei.selfbar 的自检计时（只在调试开关打开时用） */
    private static int selfBarTick = 0;
    /** -Djiuwei.respawntest 的自检计时：倒地 -> 放弃(真死) -> 等测试脚本点重生 */
    private static int respawnTestTick = 0;
    private static int respawnTestStage = 0;
    private static int respawnTestStageTick = 0;

    /** 服务端全局 tick：吟唱进度、下雪粒子 */
    // ===== 临场自测：冰霜行者（只在 -Djiuwei.icecanary=true 时跑，跑完自动停服） =====
    private static int iceCanaryStage = 0;
    private static int iceCanaryTicks = 0;
    private static int iceCanaryBase = 0;
    private static int iceCx = 0;
    private static int iceCz = 0;
    private static int iceCy = 64;

    private static int countFrostedIce(net.minecraft.server.level.ServerLevel level) {
        int n = 0;
        for (int dx = -10; dx <= 10; dx++) {
            for (int dz = -10; dz <= 10; dz++) {
                for (int dy = -4; dy <= 8; dy++) {
                    if (level.getBlockState(new net.minecraft.core.BlockPos(iceCx + dx, iceCy + dy, iceCz + dz))
                            .is(net.minecraft.world.level.block.Blocks.FROSTED_ICE)) {
                        n++;
                    }
                }
            }
        }
        return n;
    }

    private static int countSeagrass(net.minecraft.server.level.ServerLevel level) {
        int n = 0;
        for (int dx = -10; dx <= 10; dx++) {
            for (int dz = -10; dz <= 10; dz++) {
                for (int dy = -4; dy <= 8; dy++) {
                    if (level.getBlockState(new net.minecraft.core.BlockPos(iceCx + dx, iceCy + dy, iceCz + dz))
                            .is(net.minecraft.world.level.block.Blocks.SEAGRASS)) {
                        n++;
                    }
                }
            }
        }
        return n;
    }

    private static int clearFrostedIce(net.minecraft.server.level.ServerLevel level) {
        int n = 0;
        for (int dx = -10; dx <= 10; dx++) {
            for (int dz = -10; dz <= 10; dz++) {
                for (int dy = -4; dy <= 8; dy++) {
                    net.minecraft.core.BlockPos p = new net.minecraft.core.BlockPos(iceCx + dx, iceCy + dy, iceCz + dz);
                    if (level.getBlockState(p).is(net.minecraft.world.level.block.Blocks.FROSTED_ICE)) {
                        level.setBlockAndUpdate(p, net.minecraft.world.level.block.Blocks.WATER.defaultBlockState());
                        n++;
                    }
                }
            }
        }
        return n;
    }

    private static void iceCanary(MinecraftServer server) {
        if (!Boolean.getBoolean("jiuwei.icecanary")) {
            return;
        }
        net.minecraft.server.level.ServerLevel level = server.overworld();
        iceCanaryTicks++;
        if (iceCanaryStage == 0) {
            // 在出生点附近造一个 13x13 水池（含 3 层水），上面 3 层清空
            net.minecraft.core.BlockPos sp = level.getSharedSpawnPos();
            iceCx = sp.getX();
            iceCz = sp.getZ();
            iceCy = sp.getY();
            for (int dx = -6; dx <= 6; dx++) {
                for (int dz = -6; dz <= 6; dz++) {
                    for (int dy = 0; dy < 3; dy++) {
                        // 最上面一层隔一格放海草：现场就是"海水里长满海草，一格冰都冻不出来"
                        net.minecraft.world.level.block.state.BlockState fill =
                                (dy == 2 && ((dx + dz) & 1) == 0)
                                        ? net.minecraft.world.level.block.Blocks.SEAGRASS.defaultBlockState()
                                        : net.minecraft.world.level.block.Blocks.WATER.defaultBlockState();
                        level.setBlockAndUpdate(new net.minecraft.core.BlockPos(iceCx + dx, iceCy + dy, iceCz + dz),
                                fill);
                        level.setBlockAndUpdate(new net.minecraft.core.BlockPos(iceCx + dx, iceCy + 3 + dy, iceCz + dz),
                                net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                    }
                }
            }
            iceCanaryStage = 1;
            com.mojang.logging.LogUtils.getLogger().info(
                    "[冰测] 水池已建：中心 ({},{},{})，水层 y={}..{}", iceCx, iceCy, iceCz, iceCy, iceCy + 2);
            return;
        }
        if (iceCanaryStage == 1 && iceCanaryTicks >= 3) {
            com.ziyete.jiuwei.link.FrostwolfLink.frostWalkAround(level,
                    new net.minecraft.core.BlockPos(iceCx, iceCy + 2, iceCz), 3);
            iceCanaryBase = countFrostedIce(level);
            com.mojang.logging.LogUtils.getLogger().info(
                    "[冰测] A 直接调用 frostWalkAround（半径3，中心=水面）→ 霜冰数={}", iceCanaryBase);
            com.mojang.logging.LogUtils.getLogger().info(
                    "[冰测] 池内残余海草={}（原 25 格；被冻掉几格说明海草格也认成水面了）",
                    countSeagrass(level));
            com.ziyete.jiuwei.entity.FrostwolfEntity wolf =
                    com.ziyete.jiuwei.JiuweiMod.FROSTWOLF.get().create(level);
            if (wolf != null) {
                int cleared = clearFrostedIce(level);
                iceCanaryBase = countFrostedIce(level);
                com.mojang.logging.LogUtils.getLogger().info(
                        "[冰测] 清掉 {} 格霜冰、还原成水，基准归零（当前 {}）", cleared, iceCanaryBase);
                wolf.moveTo(iceCx + 0.5D, iceCy + 3.0D, iceCz + 0.5D, 0.0F, 0.0F);
                level.addFreshEntity(wolf);
                com.mojang.logging.LogUtils.getLogger().info(
                        "[冰测] 已生成霜风狼于 ({}.5,{},{}.5)，等 40 tick 观察宠物态", iceCx, iceCy + 3, iceCz);
            } else {
                com.mojang.logging.LogUtils.getLogger().info("[冰测] 狼创建失败（create 返回 null）");
            }
            iceCanaryStage = 2;
            iceCanaryTicks = 0;
            return;
        }
        if (iceCanaryStage == 2 && iceCanaryTicks >= 40) {
            int now = countFrostedIce(level);
            com.mojang.logging.LogUtils.getLogger().info(
                    "[冰测] B 狼自己 tick 40 tick → 霜冰总数={}（A 之后基准 {}，新增 {}）",
                    now, iceCanaryBase, now - iceCanaryBase);
            iceCanaryStage = 3;
            server.halt(false);
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        MinecraftServer server = event.getServer();
        // 冰霜行者临场自测（-Djiuwei.icecanary=true 才跑，跑完自动停服）
        iceCanary(server);
        // 0.6.65：挡刀解合后的 3 tick 回满校正（原版死亡流程那一帧可能把回满覆盖成半血）
        for (net.minecraft.server.level.ServerPlayer rp : server.getPlayerList().getPlayers()) {
            long refillUntil = rp.getPersistentData().getLong(com.ziyete.jiuwei.link.FoxRevive.TAG_REFILL_UNTIL);
            if (refillUntil <= 0L) {
                continue;
            }
            if (server.getTickCount() <= refillUntil) {
                if (rp.getHealth() < rp.getMaxHealth()) {
                    rp.setHealth(rp.getMaxHealth());
                }
            } else {
                rp.getPersistentData().remove(com.ziyete.jiuwei.link.FoxRevive.TAG_REFILL_UNTIL);
                com.mojang.logging.LogUtils.getLogger().info(
                        "[挡刀] 回满校正结束：{} 最终血 {}/{} 倒地={} 读秒={}",
                        rp.getName().getString(), (int) rp.getHealth(), (int) rp.getMaxHealth(),
                        com.ziyete.jiuwei.link.Downed.isDowned(rp),
                        com.ziyete.jiuwei.link.FoxRevive.pending(rp)
                                || com.ziyete.jiuwei.link.WolfRevive.pending(rp));
            }
        }
        // 护甲自检：血量掉了但护甲板没掉，会打 [护甲自检] 日志
        com.ziyete.jiuwei.link.DamageWatch.tick(server);
        // 0.6.63：重生后护甲补推（1s / 3s / 6s 各一次），重生那一帧的包丢了也能补上
        for (net.minecraft.server.level.ServerPlayer rp : server.getPlayerList().getPlayers()) {
            net.minecraft.nbt.CompoundTag pd = rp.getPersistentData();
            if (!pd.contains("jiuwei:plate_resend")) {
                continue;
            }
            long plateTick = server.overworld().getGameTime();
            if (plateTick < pd.getLong("jiuwei:plate_resend")) {
                continue;
            }
            int plateStage = pd.getInt("jiuwei:plate_resend_stage");
            com.ziyete.jiuwei.network.JiuweiNetwork.sendPlates(rp);
            com.mojang.logging.LogUtils.getLogger().info("[护甲] 重生补推 {}/3 {} -> {}/{}",
                    plateStage + 1, rp.getName().getString(),
                    com.ziyete.jiuwei.link.ArmorPlates.getCurrent(rp),
                    com.ziyete.jiuwei.link.ArmorPlates.getMax(rp) * com.ziyete.jiuwei.link.ArmorPlates.PER_PLATE);
            if (plateStage >= 2) {
                pd.remove("jiuwei:plate_resend");
                pd.remove("jiuwei:plate_resend_stage");
            } else {
                pd.putInt("jiuwei:plate_resend_stage", plateStage + 1);
                pd.putLong("jiuwei:plate_resend", plateTick + (plateStage == 0 ? 40L : 60L));
            }
        }
        // 开局补给：登录时排队，这里倒数到点再发（避开其他模组登录瞬间清背包）
        com.ziyete.jiuwei.item.StarterKit.tickServer(server);
        // 队伍状态 3 秒刷一遍（HUD 名单 / 面板成员 / 邀请倒计时都用它）
        if (server.overworld().getGameTime() % 60L == 0L) {
            com.ziyete.jiuwei.link.SquadTeams.syncAll(server);
        }
        // 掉线清理每秒跑一次：60 秒不回来自动离队，队长走了就随机交接
        if (server.overworld().getGameTime() % 20L == 0L) {
            com.ziyete.jiuwei.link.SquadTeams.tickOffline(server);
            // 0.6.16：主人离线满 60 秒，把世界里的狐狸移走
            com.ziyete.jiuwei.link.FoxPark.tickServer(server);
            // 0.6.47：主人离线满 60 秒，霜风狼同样收进兜里（血记进账本，重进按血量重建）
            com.ziyete.jiuwei.link.WolfPark.tickServer(server);
            // 0.6.17：临时共享的 YSM 模型，作者离线满 60 分钟就撤掉（删 auth + 撤销授权 + reload）
            com.ziyete.jiuwei.link.YsmShare.tickServer(server);
            // 0.6.18：技能激活探针（测试实例用，正式玩法没这个文件就什么都不做）
            com.ziyete.jiuwei.skill.SkillLearn.probe(server);
            // 0.6.18：霜风狼的狼群（5 秒一扫 16 格、20 只封顶、超 60 格 10 秒解绑）
            com.ziyete.jiuwei.link.FrostwolfLink.tickServer(server);
            // tacz 老枪补救：手上枪的 NBT 里没有 GunFireMode 时补一个，
            // 不然每次点击都弹 tacz 的"未知开火模式，无法射击"
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                com.ziyete.jiuwei.item.TaczShop.ensureFireMode(p.getMainHandItem());
                com.ziyete.jiuwei.item.TaczShop.ensureFireMode(p.getOffhandItem());
            }
        }
        // 队伍标注（ALT 单击 / 标注敌人）：过期清理 + 变化时重新下发
        com.ziyete.jiuwei.link.SquadPings.tick(server);
        // 调试用（-Djiuwei.selfbar=true）：进世界约 8 秒自动倒地、10 秒自动开始自救，
        // 专门用来截"按 X 之后的蓝色自救读条"，不需要外部按键
        if (Boolean.getBoolean("jiuwei.selfbar")) {
            // 循环模式：一直倒地 + 一直自救，蓝色读条会在屏幕上反复出现，方便截图
            selfBarTick++;
            if (selfBarTick >= 150) {
                for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                    if (!p.isAlive()) {
                        continue;
                    }
                    if (!com.ziyete.jiuwei.link.Downed.isDowned(p)) {
                        com.ziyete.jiuwei.link.Downed.enter(p);
                    } else if ((selfBarTick % 20) == 0) {
                        com.ziyete.jiuwei.link.Downed.setFreeRescue(p,
                                Math.max(1, com.ziyete.jiuwei.link.Downed.freeRescueLeft(p)));
                        com.ziyete.jiuwei.link.Downed.selfRescue(p);
                    }
                }
            }
        }
        // 调试用（-Djiuwei.respawntest=true）：进世界 2 秒自动倒地，6 秒后服务端直接"放弃"（真死），
        // 之后由测试脚本去点死亡界面的重生按钮，用来验证重生 / 复活兜底整条链路
        if (Boolean.getBoolean("jiuwei.respawntest")) {
            respawnTestTick++;
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                if (!p.isAlive()) {
                    continue;
                }
                // 阶段0：进世界 2 秒倒地；阶段1：再等 4 秒服务端直接放弃（真死）
                if (respawnTestStage == 0 && respawnTestTick >= 40
                        && !com.ziyete.jiuwei.link.Downed.isDowned(p)) {
                    com.ziyete.jiuwei.link.Downed.enter(p);
                    respawnTestStage = 1;
                    respawnTestStageTick = respawnTestTick;
                    com.mojang.logging.LogUtils.getLogger().info(
                            "[重生测试] 已倒地 {} · 血 {}/{}", p.getName().getString(),
                            (int) p.getHealth(), (int) p.getMaxHealth());
                } else if (respawnTestStage == 1 && respawnTestTick - respawnTestStageTick >= 80
                        && com.ziyete.jiuwei.link.Downed.isDowned(p)) {
                    com.ziyete.jiuwei.link.Downed.giveUp(p);
                    respawnTestStage = 2;
                    com.mojang.logging.LogUtils.getLogger().info(
                            "[重生测试] 已放弃(真死) {} · 血 {} · deathTime {} · dying {}",
                            p.getName().getString(), (int) p.getHealth(), p.deathTime,
                            p.isDeadOrDying());
                }
            }
        }
        // 免伤看门狗：上一 tick 砍了却没掉血的，这里补真伤
        com.ziyete.jiuwei.link.TrueDamage.tick();
        // 终极轮盘：读秒到点就落地（巨化 / 核弹）
        com.ziyete.jiuwei.link.Ultimate.tick(server);
        for (ServerLevel level : server.getAllLevels()) {
            JiuweiSkills.tick(level);
            com.ziyete.jiuwei.skill.AreaZones.tick(level);
        }
        // 倒地流血 / 救援进度
        com.ziyete.jiuwei.link.RescueHold.tick(server);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            // 复活兜底：不管是原版重生还是第三方模组原地复活，活过来就把血补到一半
            com.ziyete.jiuwei.link.Downed.tickReviveRecovery(player);
            com.ziyete.jiuwei.link.Downed.tick(player);
            // 0.6.53：记"最后落脚点"（掉虚空自救用；内部 20 tick 节流，站着才记）
            com.ziyete.jiuwei.link.SafeSpot.track(player);
            // 0.6.16：重生冷却到点自动帮玩家重生
            com.ziyete.jiuwei.link.PlayerRevive.tick(player);
            // 0.6.16 / 0.6.41：旁观者与死亡界面立即停放（九尾），退出旁观或复活恢复
            com.ziyete.jiuwei.link.FoxPark.tick(player);
            // 0.6.41：霜风狼同样——旁观 / 倒下收起，回来放出
            com.ziyete.jiuwei.link.WolfPark.tick(player);
            // 0.6.41：霜风狼复活倒计时（读秒照走，到点按条件放）
            com.ziyete.jiuwei.link.WolfRevive.tick(player);
            // 0.6.51：每秒查一次"绑定在、但全维度都摸不到狼" → 连续 3 次直接补回，不进读秒
            if (player.tickCount % 20 == 0) {
                com.ziyete.jiuwei.link.WolfRevive.checkMissing(player);
            }
            com.ziyete.jiuwei.item.QuickReload.tick(player);
            // 技能栏（冷却 / 储存 / 大招能量）与形态被动
            com.ziyete.jiuwei.skill.SkillKit.tick(player);
            // 0.6.18：技能激活闸（长按 2 秒 + 100 级）的服务端计时与旧存档兜底
            com.ziyete.jiuwei.skill.SkillLearn.tick(player);
            com.ziyete.jiuwei.link.FormPassive.tick(player);
            // 0.6.18：霜风狼绑定 / 合体态 / 冰霜行者 / 夜视 / 跳跃与速度属性对账
            com.ziyete.jiuwei.link.FrostwolfLink.tick(player);
            // 0.6.50：霜狼群数量对账（每 5 秒一次，数量变了才发包；背包效果栏「霜狼群 ×N」用）
            if (server.getTickCount() % 100 == 0) {
                int pack = com.ziyete.jiuwei.link.FrostwolfLink.packCountNear(player.serverLevel(), player);
                if (player.getPersistentData().getInt("jiuwei:pack_sync") != pack) {
                    player.getPersistentData().putInt("jiuwei:pack_sync", pack);
                    com.ziyete.jiuwei.network.JiuweiNetwork.sendWolfPack(player, pack);
                }
            }
            // 0.6.23：合体态把 YSM 皮临时藏起来（YSM 接管渲染时不然画不出形态模型）
            com.ziyete.jiuwei.link.YsmBridge.sync(player);
            // 原版动物偶尔开口：链接状态下附近牲口来一句 + 做个动作
            if (server.getTickCount() % 100 == 0) {
                com.ziyete.jiuwei.dialogue.AnimalChatter.tick(player);
            }
            // 齐射：第一发打完后补射（tacz 不在时这里是空操作）
            com.ziyete.jiuwei.item.RpgSalvo.tick(player);
            com.ziyete.jiuwei.economy.RefitFee.tick(player);
        }
        // 排队等空间的九尾：每秒看一次，玩家挖出空间了就把它们接过来
        if (server.getTickCount() % 20 == 0) {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                var data = player.getPersistentData();
                if (!data.contains(TAG_TP_WAIT)) {
                    continue;
                }
                if (player.level().getGameTime() > data.getLong(TAG_TP_WAIT)) {
                    data.remove(TAG_TP_WAIT);
                    continue;
                }
                if (foxFits(player)) {
                    data.remove(TAG_TP_WAIT);
                    teleportFoxesToPlayer(player);
                }
            }
        }
    }

    /** 登录时把链接属性补齐 */
    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            // 清掉"上一 tick 位置"缓存，避免下个人用同一个 UUID 时误判成传送
            com.ziyete.jiuwei.link.FoxFollow.forget(player);
            com.ziyete.jiuwei.link.WolfFollow.forget(player);
            // 合体态下线：把 YSM 皮放回来，免得下次登录（可能已解除链接）还是隐形的
            // 0.6.76：下线时命令源已经跑不动了，这里只清缓存；真正的"放回皮"在登录对账里做
            com.ziyete.jiuwei.link.YsmBridge.forget(player.getUUID());
            com.ziyete.jiuwei.item.StarterKit.forget(player.getUUID());
            // 0.6.52：生命保险的提示去重缓存跟人走，下线就清
            com.ziyete.jiuwei.link.LowHpGuard.forget(player);
            // 0.6.53：掉虚空的落点记录也跟人走
            com.ziyete.jiuwei.link.SafeSpot.forget(player);
            // 0.6.16：记下真实下线时间，离线满 60 秒就把狐狸移出世界
            com.ziyete.jiuwei.link.FoxPark.onLogout(player);
            // 0.6.47：骑在霜风狼上退出时先把人请下，狼留在原地（不然原版把载具打包进玩家存档，
            // 观感就是"人退出，狼也跟着一起消失"）；离线满 60 秒才把狼收进兜里
            com.ziyete.jiuwei.link.WolfPark.onLogout(player);
            // 0.6.17：把 YSM 临时模型的"最后在线时间"冻在这一刻，离线满 60 分钟撤下
            com.ziyete.jiuwei.link.YsmShare.onLogout(player);
            // 0.6.18：长按激活会话跟人走，人一走就作废
            com.ziyete.jiuwei.skill.SkillLearn.onLogout(player);
        }
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            // 0.6.47：上次骑在霜风狼上退出的，原版存档里带着 RootVehicle，
            // 重进会直接坐回狼背上 —— 先请下来；再按离线时长决定狼是留原地还是收进兜里
            com.ziyete.jiuwei.link.WolfPark.onLogin(player);
            // 0.6.51：登录兜底 —— 绑定还在但摸不到狼，同样立刻补回（不进复活读秒）
            com.ziyete.jiuwei.link.WolfRevive.checkOnLogin(player);
            LinkState.syncModifiers(player);
            // 0.6.22：谁上场就对账一次（霜风狼上场时别让九尾又自动补召回来）
            com.ziyete.jiuwei.link.Companions.syncOnJoin(player);
            com.ziyete.jiuwei.economy.RefitFee.forget(player);
            com.ziyete.jiuwei.item.StarterKit.queueIfFirst(player);
            com.ziyete.jiuwei.link.BagStore.sync(player);
            com.ziyete.jiuwei.network.JiuweiNetwork.sendPlates(player);
            com.ziyete.jiuwei.link.ArmorPlates.sendMarks(player);
            // 0.6.76：Q/E 战术槽全量同步（HUD 与独立界面都吃这一份）
            // 0.6.77：老档槽里只有"背包第几格"的引用，登录时先一次性搬成真物品，再同步
            com.ziyete.jiuwei.link.TacticalSlots.migrateOldSlots(player);
            com.ziyete.jiuwei.link.TacticalSlots.sync(player);
            // 0.6.76：YSM 让位登录对账 —— 重登后命令源才真能跑，必须重新确认一次
            com.ziyete.jiuwei.link.YsmBridge.reconcileOnLogin(player);
            com.ziyete.jiuwei.link.ArmorPlates.applyMaxHealthModifier(player);
            com.ziyete.jiuwei.network.JiuweiNetwork.sendWallet(player,
                    com.ziyete.jiuwei.economy.Wallet.get(player));
            if (Boolean.getBoolean("jiuwei.supplytest")) {
                String r1 = com.ziyete.jiuwei.link.Supply.run(player);
                int cdLeft = com.ziyete.jiuwei.link.Supply.cooldownLeft(player);
                com.mojang.logging.LogUtils.getLogger().info("[补测] 第一次补给：{}（冷却={} tick）", r1, cdLeft);
                com.ziyete.jiuwei.link.Supply.markUsed(player);
                int left = com.ziyete.jiuwei.link.Supply.cooldownLeft(player);
                com.mojang.logging.LogUtils.getLogger().info("[补测] 标记后冷却剩余 {} tick", left);
                boolean hasRecipe = player.server.getRecipeManager()
                        .byKey(new net.minecraft.resources.ResourceLocation("jiuwei", "armor_plate_slime"))
                        .isPresent();
                boolean hasCut = player.server.getRecipeManager()
                        .byKey(new net.minecraft.resources.ResourceLocation("jiuwei", "iron_plate_stonecutting"))
                        .isPresent();
                com.mojang.logging.LogUtils.getLogger().info("[补测] 合成配方 黏液={} 切石={}", hasRecipe, hasCut);
            }
            if (Boolean.getBoolean("jiuwei.ammotest")) {
                com.ziyete.jiuwei.event.JiuweiAmmoTest.run(player);
            }
        }
    }

    /** 重生后：属性补齐，并把所有属于他的九尾传送到身边 */
    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        com.mojang.logging.LogUtils.getLogger().info("[重生] 收到重生事件：{}", player.getName().getString());
        // 重生这一串必须走完：任何一步出错都只记日志，绝不能把重生流程打断
        // （打断的表现就是"点了重生按钮卡在死亡界面、没回到复活点"）
        try {
            LinkState.syncModifiers(player);
        } catch (Throwable t) {
            com.mojang.logging.LogUtils.getLogger().warn("[重生] 属性补齐失败：{}", t.toString());
        }
        try {
            com.ziyete.jiuwei.link.Downed.resetOnRespawn(player);
            com.ziyete.jiuwei.link.ArmorPlates.sendMarks(player);
            // 0.6.76：重生后槽状态重发一遍，并让 YSM 让位重新对账
            com.ziyete.jiuwei.link.TacticalSlots.sync(player);
            com.ziyete.jiuwei.link.YsmBridge.reconcileOnLogin(player);
            // 0.6.59：护甲点数也要重推一次 —— 客户端在死亡时会把数值清零，
            // 只发铭刻不发点数，重生后 HUD 就卡在「护甲 0/450」不动（其实服务端还有值）
            com.ziyete.jiuwei.network.JiuweiNetwork.sendPlates(player);
            // 0.6.63：重生这一包在客户端重建连接时经常丢，记下 1s/3s/6s 三次补推
            player.getPersistentData().putInt("jiuwei:plate_resend_stage", 0);
            player.getPersistentData().putLong("jiuwei:plate_resend", player.level().getGameTime() + 20L);
            com.ziyete.jiuwei.link.ArmorPlates.applyMaxHealthModifier(player);
            com.ziyete.jiuwei.link.LowHpGuard.reset(player);
        } catch (Throwable t) {
            com.mojang.logging.LogUtils.getLogger().warn("[重生] 倒地状态复位失败：{}", t.toString());
        }
        try {
            // 每条命给 1 次免费自救：以前死后清零又不补，玩家重生后按 X 永远"没反应"
            com.ziyete.jiuwei.link.Downed.setFreeRescue(player,
                    Math.max(1, com.ziyete.jiuwei.link.Downed.freeRescueLeft(player)));
            // 复活血量兜底：低于一半上限就补到一半（避免重生后血条只剩一丝）
            if (player.isAlive()) {
                float want = player.getMaxHealth() * 0.5F;
                if (player.getHealth() < want) {
                    player.setHealth(want);
                }
            }
            com.mojang.logging.LogUtils.getLogger().info("[重生] 血量 {}/{} · 免费自救 {} 次",
                    (int) player.getHealth(), (int) player.getMaxHealth(),
                    com.ziyete.jiuwei.link.Downed.freeRescueLeft(player));
        } catch (Throwable t) {
            com.mojang.logging.LogUtils.getLogger().warn("[重生] 血量/自救补发失败：{}", t.toString());
        }
        try {
            // 护身黄格：死亡时快照，复活写回（内容不跟着掉落）
            com.ziyete.jiuwei.link.BagStore.onRespawn(player);
        } catch (Throwable t) {
            com.mojang.logging.LogUtils.getLogger().warn("[重生] 行囊写回失败：{}", t.toString());
        }
        try {
            // 死亡补给：随机一把枪 + 少量护甲板 + 少量随机食物（只发真死过的那一次）
            com.ziyete.jiuwei.link.DeathKit.giveIfPending(player);
        } catch (Throwable t) {
            com.mojang.logging.LogUtils.getLogger().warn("[重生] 死亡补给发放失败：{}", t.toString());
        }
        try {
            // 空投部署（如果玩家选了空投，拉高 + 开伞）
            com.ziyete.jiuwei.link.Deploy.applyOnRespawn(player);
        } catch (Throwable t) {
            com.mojang.logging.LogUtils.getLogger().warn("[重生] 空投部署失败：{}", t.toString());
        }
        try {
            teleportFoxesToPlayer(player);
        } catch (Throwable t) {
            com.mojang.logging.LogUtils.getLogger().warn("[重生] 九尾召回失败：{}", t.toString());
        }
        try {
            // 0.6.59：死亡/旁观时被停放的伙伴，重生这一帧就放出来（不只等 tick 兜底），
            // 再把狼拉回身边 —— 原来这里只有九尾的召回，狼死了/丢了就没有补回这一段
            com.ziyete.jiuwei.link.FoxPark.restore(player);
            com.ziyete.jiuwei.link.WolfPark.restore(player);
            com.ziyete.jiuwei.link.WolfFollow.tick(player);
            // 0.6.62：重生这一帧就把"丢失"的伙伴拉回来 —— 不等每秒 1 次的丢失确认（3 次才补）
            if (com.ziyete.jiuwei.link.FrostwolfLink.hasBound(player)
                    && com.ziyete.jiuwei.link.Companions.isWolf(player)
                    && !com.ziyete.jiuwei.link.WolfRevive.counting(player)
                    && !com.ziyete.jiuwei.link.WolfPark.isParked(player)
                    && com.ziyete.jiuwei.link.WolfFollow.locate(player) == null) {
                com.ziyete.jiuwei.link.WolfRevive.respawnAt(player);
            }
            if (com.ziyete.jiuwei.link.FoxBinding.getBoundUUID(player) != null
                    && !com.ziyete.jiuwei.link.FoxRevive.counting(player)
                    && !com.ziyete.jiuwei.link.FoxPark.isParked(player)
                    && com.ziyete.jiuwei.link.FoxFollow.locate(player) == null) {
                com.ziyete.jiuwei.link.FoxFollow.restore(player);
            }
        } catch (Throwable t) {
            com.mojang.logging.LogUtils.getLogger().warn("[重生] 伙伴恢复失败：{}", t.toString());
        }
        com.mojang.logging.LogUtils.getLogger().info("[重生] {} 已完成重生流程，位置 {}",
                player.getName().getString(), player.blockPosition());
    }

    /**
     * 0.6.66：一个主人名下只允许一只霜风狼 —— 存档里已经叠出来的旧副本，一进世界就拦掉。
     * <p>
     * 只在"主人有绑定 UUID、且这只不是绑定那只"时拦；天降巨狼、原版狼群（Wolf）都不在此列。
     * spawnAndBind / spawnFromSnapshot / 跨维度重建都改成"先绑定再入世界"，正主要召的这只不会被误拦。
     */
    @SubscribeEvent
    public static void onFrostwolfJoin(net.minecraftforge.event.entity.EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) {
            return;
        }
        if (!(event.getEntity() instanceof com.ziyete.jiuwei.entity.FrostwolfEntity wolf)) {
            return;
        }
        if (wolf.isUltWolf() || !wolf.isTame() || wolf.getOwnerUUID() == null) {
            return;
        }
        var server = event.getLevel().getServer();
        if (server == null) {
            return;
        }
        ServerPlayer owner = server.getPlayerList().getPlayer(wolf.getOwnerUUID());
        if (owner == null) {
            return;
        }
        String bound = owner.getPersistentData()
                .getString(com.ziyete.jiuwei.link.FrostwolfLink.TAG_UUID);
        if (bound.isEmpty() || bound.equals(wolf.getUUID().toString())) {
            return;
        }
        event.setCanceled(true);
        wolf.discard();
        com.mojang.logging.LogUtils.getLogger().warn(
                "[霜风狼去重] 拦下一只重复的霜风狼：主人={} 绑定={} 这只={}",
                owner.getName().getString(), bound, wolf.getUUID());
    }

    /** 越战越勇连杀 + 击杀赏金（按血量）：玩家亲手打死的算给玩家，九尾打死的算给主人 */
    @SubscribeEvent
    public static void onHostileKilled(net.minecraftforge.event.entity.living.LivingDeathEvent event) {
        if (event.getEntity().level().isClientSide) {
            return;
        }
        net.minecraft.world.entity.LivingEntity victim = event.getEntity();
        if (victim instanceof Player) {
            return;
        }
        // 九尾刚放倒一只怪：主人正倒地的话，立刻把九尾叫回主人身边开始吟唱（不等下一 tick 的判定）
        if (event.getSource().getEntity() instanceof com.ziyete.jiuwei.entity.JiuweiFoxEntity killerFox
                && killerFox.getOwnerUUID() != null) {
            net.minecraft.server.level.ServerPlayer foxOwner =
                    killerFox.getServer() == null ? null : killerFox.getServer().getPlayerList()
                            .getPlayer(killerFox.getOwnerUUID());
            if (foxOwner != null && com.ziyete.jiuwei.link.Downed.isDowned(foxOwner)
                    && foxOwner.level() == killerFox.level()) {
                foxOwner.getPersistentData().remove(com.ziyete.jiuwei.link.Downed.TAG_FOX_CHANT);
                com.ziyete.jiuwei.link.Downed.recallFoxToOwner(killerFox, foxOwner);
            }
        }
        if (!com.ziyete.jiuwei.entity.HorrorMobs.isHostileish(victim)) {
            return;
        }
        // 谁拿的赏金：玩家自己杀 -> 玩家；九尾杀 -> 主人
        // 枪械/弓箭的伤害挂在子弹实体上，这里顺着 owner 找回开枪的人
        ServerPlayer shooter = com.ziyete.jiuwei.util.KillerResolver.playerOf(event.getSource());
        ServerPlayer earner = null;
        if (shooter != null && shooter != victim) {
            earner = shooter;
        } else if (event.getSource().getEntity() instanceof com.ziyete.jiuwei.entity.JiuweiFoxEntity fox
                && fox.getOwner() instanceof ServerPlayer owner) {
            earner = owner;
        }
        if (earner != null) {
            int bounty = Math.max(5, (int) Math.ceil(victim.getMaxHealth()));
            // 辐射区维度里打的怪，赏金翻倍（原来 10 就变 20）
            if (victim.level().dimension().equals(com.ziyete.jiuwei.command.JiuweiCommands.RAD_DIM)) {
                bounty *= 2;
            }
            com.ziyete.jiuwei.economy.Wallet.add(earner, bounty);
            // 终极轮盘充能：只算"敌对生物"，玩家自己杀或九尾杀都算给主人
            com.ziyete.jiuwei.link.Ultimate.addKill(earner);
            // 九尾正在复活倒计时：每杀 3 只怪减 1 秒
            com.ziyete.jiuwei.link.FoxRevive.onMobKilled(earner);
        // 0.6.41：霜风狼的复活倒计时同样吃减秒
        com.ziyete.jiuwei.link.WolfRevive.onMobKilled(earner);
            // 0.6.16：玩家重生冷却也攒减秒额度
            com.ziyete.jiuwei.link.PlayerRevive.onMobKilled(earner);
            if (shooter != null && shooter != victim) {
                com.ziyete.jiuwei.link.Fervor.onHostileKill(shooter);
            }
        }
        // 玩家倒地时：九尾刚清完这只怪 -> 立刻飞到主人 5 格范围内守着吟唱
        if (event.getSource().getEntity() instanceof com.ziyete.jiuwei.entity.JiuweiFoxEntity fox
                && fox.getOwner() instanceof ServerPlayer owner
                && com.ziyete.jiuwei.link.Downed.isDowned(owner)) {
            com.ziyete.jiuwei.link.Downed.recallFoxToOwner(fox, owner);
        }
    }

    /** 跟随：玩家死亡时就把九尾拉过去，重生后也拉一次 */
    @SubscribeEvent
    public static void onPlayerDeath(net.minecraftforge.event.entity.living.LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            // 0.6.64：合体态兜底 —— 不管伤害从哪条路径来（枪械 / 爆炸 / 模组直接改血），
            // 只要人以合体态被打到 0，就走"伙伴替你倒下"：解合 + 伙伴真死读秒 + 人一次性回满，
            // 这一下不算死亡。伙伴已经倒下，之后没有挡刀的，再致命就正常进倒地。
            if (!event.isCanceled()
                    && !com.ziyete.jiuwei.link.Downed.isDowned(player)
                    && !com.ziyete.jiuwei.link.HardcoreRevive.canRevive(player)
                    && (com.ziyete.jiuwei.link.LinkState.isLinked(player)
                            || com.ziyete.jiuwei.link.FrostwolfLink.isLinked(player))) {
                boolean saved = false;
                try {
                    saved = com.ziyete.jiuwei.link.FoxRevive.foxSacrifice(player)
                            || com.ziyete.jiuwei.link.WolfRevive.wolfSacrifice(player);
                } catch (Throwable t) {
                    com.mojang.logging.LogUtils.getLogger().warn("[挡刀] 兜底替死失败：{}", t.toString());
                }
                if (saved) {
                    event.setCanceled(true);
                    player.setHealth(player.getMaxHealth());
                    com.mojang.logging.LogUtils.getLogger().info(
                            "[挡刀] 死亡事件兜底：{} 已解合并一次性回满 {}，本次不算死亡",
                            player.getName().getString(), (int) player.getHealth());
                    return;
                }
            }
            // 快速复苏：极限模式 + 有附魔 + 还有次数 → 这次死亡直接顶掉
            if (!event.isCanceled()
                    && !com.ziyete.jiuwei.link.Downed.gaveUp(player)
                    && com.ziyete.jiuwei.link.HardcoreRevive.canRevive(player)) {
                event.setCanceled(true);
                com.ziyete.jiuwei.link.HardcoreRevive.revive(player);
                // 快速复苏顶掉死亡：只清必清的（快速复苏 / 呼吸回甲），其他铭刻保留
                com.ziyete.jiuwei.link.ArmorPlates.onDeathMarks(player, true);
                return;
            }
            com.ziyete.jiuwei.link.BagStore.onDeath(player);
            // 敌对玩家击杀给九尾复活减时间（同队不算）
            ServerPlayer killer = com.ziyete.jiuwei.util.KillerResolver.playerOf(event.getSource());
            if (killer != null && killer != player
                    && !com.ziyete.jiuwei.dialogue.QuestTeam.sameTeam(killer, player)) {
                com.ziyete.jiuwei.link.FoxRevive.onPvpKilled(killer);
        com.ziyete.jiuwei.link.WolfRevive.onPvpKilled(killer);
                com.ziyete.jiuwei.link.PlayerRevive.onPvpKilled(killer);
            }
            // 记一笔"这次是真死了"：重生事件在首次进游戏也会触发，不能不加判断就发死亡补给
            com.ziyete.jiuwei.link.DeathKit.markDeath(player);
            // 打上"死过一次"的标记：Desiderio 这类模组是原地复活、不发 PlayerRespawnEvent，
            // 只靠重生事件补血会漏（表现就是点完重生血条只剩 1 滴）
            com.ziyete.jiuwei.link.Downed.markDeath(player);
            // 0.6.16：真死 → 开重生冷却（主世界 5 秒 / 辐射维度 60 秒，抵扣存下来的减秒额度）
            com.ziyete.jiuwei.link.PlayerRevive.onDeath(player);
            // 真死：快速救援 / 呼吸回甲必清，其他铭刻随机留 3 个；免费自救清零
            com.ziyete.jiuwei.link.ArmorPlates.onDeathMarks(player, false);
            com.ziyete.jiuwei.link.Downed.setFreeRescue(player, 0);
            com.ziyete.jiuwei.link.LowHpGuard.reset(player);
            teleportFoxesToPlayer(player);
            // 0.6.63：玩家真死 —— 上场伙伴跟着倒下走正常死亡读秒（灰头像），不是只 park 收起
            try {
                killActiveCompanion(player);
            } catch (Throwable t) {
                com.mojang.logging.LogUtils.getLogger().warn("[死亡] 伙伴随死失败：{}", t.toString());
            }
        }
    }

    private static final String TAG_TP_WAIT = "jiuwei:fox_tp_wait";

    /** 目标点放得下 1.8 格高吗？（矿道/1 格高的地方先不传，免得卡住挡路） */
    private static boolean foxFits(ServerPlayer player) {
        net.minecraft.core.BlockPos feet = player.blockPosition();
        net.minecraft.world.level.Level level = player.level();
        return level.isEmptyBlock(feet) && level.isEmptyBlock(feet.above());
    }

    /**
     * 骑上别人的伙伴之后再动手打这一队 —— 当场掀下来、扣他自身生命上限 35%、
     * 并锁 600 tick（30 秒）不许再上任何伙伴。狼和九尾同一套。
     * <p>
     * 判定只写一条：骑手不是这个伙伴主人的队友，且对己方造成了实际伤害。
     * 同队之间本来就有友伤拦截、伤不到自己人，能走到这里的一定是外人 ——
     * 不需要再判"是不是敌方"，那是把同一件事写两遍。
     * 近战走 AttackEntityEvent（伤害被别的模组取消也算），远程/枪械/投掷物走 LivingHurtEvent。
     */
    @SubscribeEvent
    public static void onRiderAttackAlly(net.minecraftforge.event.entity.player.AttackEntityEvent event) {
        if (event.getTarget().level().isClientSide) {
            return;
        }
        punishRiderHittingAlly(event.getEntity(), event.getTarget());
    }

    @SubscribeEvent
    public static void onRiderHurtAlly(LivingHurtEvent event) {
        if (event.getEntity().level().isClientSide) {
            return;
        }
        Entity attacker = event.getSource().getEntity();
        if (attacker != null) {
            punishRiderHittingAlly(attacker, event.getEntity());
        }
    }

    private static void punishRiderHittingAlly(Entity attacker, Entity victim) {
        if (!(attacker instanceof ServerPlayer rider) || rider == victim) {
            return;
        }
        Entity vehicle = rider.getVehicle();
        // 只有"骑着伙伴"才吃这套惩罚；走路打人不算
        if (!(vehicle instanceof com.ziyete.jiuwei.entity.FrostwolfEntity)
                && !(vehicle instanceof JiuweiFoxEntity)) {
            return;
        }
        ServerPlayer ally = allySideOf(victim);
        if (ally == null) {
            return;
        }
        // 保险：同队走不到这里（友伤已拦），这行只是兜住将来友伤口径变化
        if (com.ziyete.jiuwei.dialogue.QuestTeam.sameTeam(rider, ally)) {
            return;
        }
        long now = rider.level().getGameTime();
        if (rider.getPersistentData().getLong(
                com.ziyete.jiuwei.entity.FrostwolfEntity.TAG_RIDE_BAN_UNTIL) > now) {
            return;
        }
        int cooldown = com.ziyete.jiuwei.entity.FrostwolfEntity.KICK_COOLDOWN_TICKS;
        rider.getPersistentData().putLong(
                com.ziyete.jiuwei.entity.FrostwolfEntity.TAG_RIDE_BAN_UNTIL, now + cooldown);
        if (vehicle instanceof com.ziyete.jiuwei.entity.FrostwolfEntity wolf) {
            wolf.kickRiders(cooldown);
        } else if (vehicle instanceof JiuweiFoxEntity fox) {
            fox.kickRiders(cooldown);
        } else {
            rider.stopRiding();
        }
        float need = rider.getMaxHealth() * com.ziyete.jiuwei.entity.FrostwolfEntity.KICK_DAMAGE_FRACTION;
        float remain = com.ziyete.jiuwei.link.ArmorPlates.absorb(rider, need);
        if (remain > 0.0F) {
            // 魔法伤害穿盔甲；护甲板已经在上面先吸掉了一部分
            rider.hurt(rider.damageSources().magic(), remain);
        }
        rider.displayClientMessage(Component.literal("对别人的人动手 —— 被掀下坐骑，30 秒内上不了任何伙伴。")
                .withStyle(ChatFormatting.RED), true);
        if (rider.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.ANGRY_VILLAGER,
                    rider.getX(), rider.getY() + 1.4D, rider.getZ(), 8, 0.3D, 0.3D, 0.3D, 0.0D);
        }
    }

    /**
     * 0.6.48：外人骑在伙伴背上挨打 → 当场掀下来、沿伤害来向击飞一段。
     * <p>
     * 只有"骑手不是这只伙伴主人的队友"才吃这一下（主人自己骑自家伙伴被打，正常待着）；
     * 掀下之后顺手把 30 秒禁骑记上，免得他掉下来再点右键又爬上去。
     * 和"攻击己方单位吃 35% + 禁骑"那条并行，互不替代。
     */
    @SubscribeEvent
    public static void onBackRiderHurt(LivingHurtEvent event) {
        if (event.getEntity().level().isClientSide) {
            return;
        }
        if (!(event.getEntity() instanceof ServerPlayer rider)) {
            return;
        }
        Entity vehicle = rider.getVehicle();
        if (!(vehicle instanceof com.ziyete.jiuwei.entity.FrostwolfEntity)
                && !(vehicle instanceof JiuweiFoxEntity)) {
            return;
        }
        if (!(rider.level() instanceof ServerLevel level)) {
            return;
        }
        java.util.UUID ownerId = vehicle instanceof com.ziyete.jiuwei.entity.FrostwolfEntity wf
                ? wf.getOwnerUUID()
                : ((JiuweiFoxEntity) vehicle).getOwnerUUID();
        net.minecraft.world.entity.player.Player ownerRaw = ownerId == null ? null : level.getPlayerByUUID(ownerId);
        ServerPlayer owner = ownerRaw instanceof ServerPlayer sp ? sp : null;
        if (owner == null || com.ziyete.jiuwei.dialogue.QuestTeam.sameTeam(rider, owner)) {
            return;
        }
        long now = level.getGameTime();
        if (rider.getPersistentData().getLong(
                com.ziyete.jiuwei.entity.FrostwolfEntity.TAG_RIDE_BAN_UNTIL) > now) {
            return;
        }
        int cooldown = com.ziyete.jiuwei.entity.FrostwolfEntity.KICK_COOLDOWN_TICKS;
        rider.getPersistentData().putLong(
                com.ziyete.jiuwei.entity.FrostwolfEntity.TAG_RIDE_BAN_UNTIL, now + cooldown);

        // 击飞方向：从攻击者指向骑手（横向），没有攻击者就沿骑手背面推
        Entity attacker = event.getSource().getEntity();
        net.minecraft.world.phys.Vec3 dir = attacker == null
                ? rider.getLookAngle().multiply(-1.0D, 0.0D, -1.0D)
                : new net.minecraft.world.phys.Vec3(rider.getX() - attacker.getX(), 0.0D,
                        rider.getZ() - attacker.getZ());
        if (dir.lengthSqr() < 1.0E-4D) {
            dir = new net.minecraft.world.phys.Vec3(1.0D, 0.0D, 0.0D);
        }
        dir = dir.normalize();

        if (vehicle instanceof com.ziyete.jiuwei.entity.FrostwolfEntity wolf) {
            wolf.kickRiders(cooldown);
        } else if (vehicle instanceof JiuweiFoxEntity fox) {
            fox.kickRiders(cooldown);
        }
        rider.stopRiding();
        rider.setDeltaMovement(dir.x * 1.2D, 0.55D, dir.z * 1.2D);
        rider.hurtMarked = true;
        rider.displayClientMessage(Component.literal("从别人伙伴背上被掀下来了 —— 30 秒内上不了任何伙伴。")
                .withStyle(ChatFormatting.GOLD), true);
        level.sendParticles(ParticleTypes.POOF,
                rider.getX(), rider.getY() + 1.0D, rider.getZ(), 10, 0.3D, 0.3D, 0.3D, 0.02D);
    }

    /** 被打的东西属于哪一边（自己就是玩家，或是某人的伙伴） */    private static ServerPlayer allySideOf(Entity victim) {
        if (victim instanceof ServerPlayer sp) {
            return sp;
        }
        if (victim instanceof com.ziyete.jiuwei.entity.FrostwolfEntity wolf) {
            return wolf.ownerPlayer();
        }
        if (victim instanceof JiuweiFoxEntity fox && fox.getOwnerUUID() != null
                && fox.level() instanceof ServerLevel level) {
            return level.getServer().getPlayerList().getPlayer(fox.getOwnerUUID());
        }
        return null;
    }

    /** 0.6.63：玩家真死 —— 让上场伙伴真死一次，走 onBoundXxxDied 的读秒（灰头像），
     *  而不是只把实体 park 收起；实体本来就不在的，直接挂读秒。 */
    private static void killActiveCompanion(ServerPlayer player) {
        if (com.ziyete.jiuwei.link.Companions.isWolf(player)) {
            com.ziyete.jiuwei.entity.FrostwolfEntity wolf = com.ziyete.jiuwei.link.WolfFollow.locate(player);
            if (wolf != null) {
                wolf.setParked(false);
                wolf.setInvisible(false);
                wolf.setNoAi(false);
                net.minecraft.world.damagesource.DamageSource src = wolf.damageSources().genericKill();
                wolf.hurt(src, Float.MAX_VALUE);
                if (wolf.isAlive()) {
                    wolf.setHealth(0.0F);
                    wolf.die(src);
                }
            } else if (com.ziyete.jiuwei.link.FrostwolfLink.hasBound(player)
                    && !com.ziyete.jiuwei.link.WolfRevive.counting(player)) {
                com.ziyete.jiuwei.link.WolfRevive.startCountdown(player, "霜风狼随你倒下");
            }
            return;
        }
        net.minecraft.world.entity.Entity fox = com.ziyete.jiuwei.link.FoxBinding.getBound(player);
        if (fox == null) {
            fox = com.ziyete.jiuwei.link.FoxBinding.findAnywhere(player);
        }
        if (fox instanceof net.minecraft.world.entity.Mob mob) {
            mob.setInvisible(false);
            mob.setNoAi(false);
            net.minecraft.world.damagesource.DamageSource src = mob.damageSources().genericKill();
            mob.hurt(src, Float.MAX_VALUE);
            if (mob.isAlive()) {
                mob.setHealth(0.0F);
                mob.die(src);
            }
        } else if (com.ziyete.jiuwei.link.FoxBinding.getBoundUUID(player) != null
                && !com.ziyete.jiuwei.link.FoxRevive.counting(player)) {
            com.ziyete.jiuwei.link.FoxRevive.startCountdown(player,
                    com.ziyete.jiuwei.skill.SkillKit.variantOf(player), "九尾随你倒下");
        }
    }

    private static void teleportFoxesToPlayer(ServerPlayer player) {        // 空间不够就先记下，等玩家挖出空间再传（最多等 30 秒）
        if (!foxFits(player)) {
            if (!player.getPersistentData().contains(TAG_TP_WAIT)) {
                player.getPersistentData().putLong(TAG_TP_WAIT,
                        player.level().getGameTime() + 600L);
                player.displayClientMessage(Component.literal("这里太窄，九尾先在外面等你挖开空间")
                        .withStyle(ChatFormatting.GRAY), true);
            }
            return;
        }
        player.getPersistentData().remove(TAG_TP_WAIT);
        // 绑定的那只：交给 FoxFollow（跨维度用它自带的传送器，不会崩也不会留在原地）
        com.ziyete.jiuwei.link.FoxFollow.pull(player, false);
        MinecraftServer server = player.server;
        for (ServerLevel level : server.getAllLevels()) {
            List<JiuweiFoxEntity> foxes = level.getEntitiesOfClass(JiuweiFoxEntity.class,
                    player.getBoundingBox().inflate(512.0D),
                    fox -> fox.isTame() && fox.isOwnedBy(player));
            for (JiuweiFoxEntity fox : foxes) {
                fox.teleportTo(player.getX(), player.getY(), player.getZ());
                level.sendParticles(ParticleTypes.PORTAL,
                        fox.getX(), fox.getY() + 1.0D, fox.getZ(), 30, 0.4D, 0.6D, 0.4D, 0.15D);
            }
        }
    }
}
