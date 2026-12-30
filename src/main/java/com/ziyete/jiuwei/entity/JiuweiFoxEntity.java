package com.ziyete.jiuwei.entity;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.dialogue.FoxDialogue;
import com.ziyete.jiuwei.dialogue.JiuweiLines;
import com.ziyete.jiuwei.link.FoxBinding;
import com.ziyete.jiuwei.link.LinkState;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.FollowOwnerGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.SitWhenOrderedToGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimatableManager;
import software.bernie.geckolib.core.animation.AnimationController;
import software.bernie.geckolib.core.animation.AnimationState;
import software.bernie.geckolib.core.animation.RawAnimation;
import software.bernie.geckolib.core.object.PlayState;
import software.bernie.geckolib.util.GeckoLibUtil;

/**
 * 九尾狐实体。
 *
 * A 部分已实现：
 * - 双外观（冰狐 / 狐狐），用狐铃切换，NBT 持久化
 * - 随机台词：附近敌对、附近结构、所装模组（恐怖/宝可梦/国产游戏/枪械）、天气、昼夜、闲聊，带限频
 * - 自动补刀：一次攻击没打死，2 秒后直接 kill
 * - 每日早晨给玩家随机物品
 * - 给玩家挂"不死图腾"效果（挡一次致命伤）
 * - 未链接（未驯服）时无敌
 *
 * B 部分（链接形态、技能）在下一阶段接入。
 */
public class JiuweiFoxEntity extends TamableAnimal implements GeoEntity {

    private static final EntityDataAccessor<Integer> DATA_VARIANT =
            SynchedEntityData.defineId(JiuweiFoxEntity.class, EntityDataSerializers.INT);
    /** 终极技能"究极巨化"：渲染放大用，客户端只看这个同步标记 */
    private static final EntityDataAccessor<Boolean> DATA_GIANT =
            SynchedEntityData.defineId(JiuweiFoxEntity.class, EntityDataSerializers.BOOLEAN);
    /** 巨化剩余 tick（只在服务端算，到 0 把 DATA_GIANT 关掉） */
    private int giantTicks;
    /** 主人挖矿时是否正悬停在头顶（进入/退出各做一次无重力开关） */
    private boolean miningHover;

    private static final RawAnimation IDLE = RawAnimation.begin().thenLoop("idle");
    private static final RawAnimation WALK = RawAnimation.begin().thenLoop("walk");
    private static final RawAnimation RUN = RawAnimation.begin().thenLoop("run");
    private static final RawAnimation SIT = RawAnimation.begin().thenLoop("sit");
    private static final RawAnimation SNEAK = RawAnimation.begin().thenLoop("sneak");
    private static final RawAnimation JUMP = RawAnimation.begin().thenPlay("jump");
    private static final RawAnimation FLY = RawAnimation.begin().thenLoop("fly");
    private static final RawAnimation EYE_FLY = RawAnimation.begin().thenLoop("elytra_fly");
    private static final RawAnimation SWIM = RawAnimation.begin().thenLoop("swim");
    private static final RawAnimation SWING = RawAnimation.begin().thenPlay("swing_hand");
    private static final RawAnimation ATTACKED = RawAnimation.begin().thenPlay("attacked");

    // ===== 玩家变身后的"影子实体"动作状态（由渲染器每帧喂进来） =====
    private boolean formMode;
    private boolean formMoving;
    private boolean formSprinting;
    private boolean formSneaking;
    private boolean formFlying;
    private boolean formSwimming;
    private boolean formJumping;
    private int formSwingTicks;

    /** 影子实体用：每帧同步玩家的动作状态 */
    public void setFormPose(boolean moving, boolean sprinting, boolean sneaking,
                            boolean flying, boolean swimming, boolean jumping) {
        this.formMode = true;
        this.formMoving = moving;
        this.formSprinting = sprinting;
        this.formSneaking = sneaking;
        this.formFlying = flying;
        this.formSwimming = swimming;
        this.formJumping = jumping;
    }

    /** 影子实体用：玩家出拳 / 挥动武器时播一下攻击动画 */
    public void formSwing() {
        this.formSwingTicks = 6;
    }

    /** 只排除技术性物品，其余（含所有模组物品）都进池子 */
    private static final java.util.Set<String> GIFT_BLACKLIST = java.util.Set.of(
            "minecraft:air", "minecraft:barrier", "minecraft:light", "minecraft:structure_void",
            "minecraft:command_block", "minecraft:chain_command_block", "minecraft:repeating_command_block",
            "minecraft:command_block_minecart", "minecraft:structure_block", "minecraft:jigsaw",
            "minecraft:debug_stick", "minecraft:knowledge_book", "minecraft:mob_spawner");

    /** 懒加载的全部物品池：游戏加载了哪些模组，就有哪些物品 */
    private static java.util.List<Item> GIFT_POOL;

    public static java.util.List<Item> giftPool() {
        if (GIFT_POOL == null) {
            java.util.List<Item> pool = new java.util.ArrayList<>();
            for (Item item : net.minecraftforge.registries.ForgeRegistries.ITEMS.getValues()) {
                ResourceLocation id = net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(item);
                if (id == null) {
                    continue;
                }
                String key = id.toString();
                if (GIFT_BLACKLIST.contains(key) || id.getPath().endsWith("_spawn_egg")) {
                    continue;
                }
                if (item.getMaxStackSize() <= 0) {
                    continue;
                }
                pool.add(item);
            }
            GIFT_POOL = pool;
        }
        return GIFT_POOL;
    }

    /** 服务端重新载入时清掉缓存 */
    public static void invalidateGiftPool() {
        GIFT_POOL = null;
    }

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    private int talkCooldown;
    private long lastGiftDay = -1L;
    private LivingEntity pendingKill;
    private int killDeadline;

    /** 同一只目标被连打了几下（3 下打不死就秒） */
    private LivingEntity formTarget;
    private int hitCount;

    /** 打不到的锁定目标：连续 6 秒没路 / 看不见就放弃，封禁 10 秒不再锁 */
    private static final int STUCK_LIMIT = 120;
    /** 目标还在自己的活动范围内（48 格内）时给足 12 秒，先靠飞行/绕路去够，别轻易算“跟丢” */
    private static final int STUCK_LIMIT_KEEP = 240;
    /** 活动范围：这以内不许随便丢目标 */
    private static final double KEEP_RANGE = 48.0D;
    private static final int BAN_TICKS = 200;
    private LivingEntity stuckTarget;
    private int stuckTicks;
    private final java.util.Map<java.util.UUID, Long> targetBan = new java.util.HashMap<>();

    /**
     * 卡位看门狗（"原地踏步"专用）：每秒结算一次实际位移，
     * 连续两秒"想走"却几乎没挪动，就清导航并挪到目标/主人身边自救。
     */
    private static final double WATCH_MIN_MOVE = 0.4D;
    private double watchX;
    private double watchZ;
    private boolean watchReady;
    private int stuckSteps;
    private int watchCooldown;
    /** 导航连续走不通的 tick 数：飞行只在真的走不通时接管，别一停导航就以为"够不到" */
    private int noPathTicks;

    /**
     * 0.6.58：这次死亡是"允许的玩家阵营伤害"打出来的（敌方玩家 + PVP 开）。
     * 标了就放它死到底，不再被 keepUnlinkedInvincible 每 tick 补满血 ——
     * 以前补满 → 死亡动画被重置、血条瞬间回满，看着就是"抽搐 / 假死"，
     * 面板的复活倒计时也因为实体一直活着而没进。
     */
    private boolean allowedDeath;

    /** 0.6.58：复仇窗口 —— 哪个敌方玩家打了它、还剩多少 tick。到期或离主人太远就放弃，不追满图 */
    private java.util.UUID revengePlayer;
    private int revengeTicks;
    private static final int REVENGE_TICKS = 300;      // 15 秒
    private static final double REVENGE_RANGE = 32.0D;  // 离主人超过 32 格就撒手

    public JiuweiFoxEntity(EntityType<? extends TamableAnimal> type, Level level) {
        super(type, level);
        this.setPersistenceRequired();
        // 0.9 x 1.75 的大体格：默认 0.6 的抬腿高度爬不上一整格台阶，
        // 站在台阶 / 田埂 / 楼梯边上就会一直往前顶、腿在动脚不挪（"原地踏步"）
        this.setMaxUpStep(1.0F);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return TamableAnimal.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 300.0D)         // 300 点（生命提升后规格）
                .add(Attributes.MOVEMENT_SPEED, 0.32D)
                .add(Attributes.ARMOR, 8.0D)
                .add(Attributes.ATTACK_DAMAGE, 8.0D)
                .add(Attributes.FOLLOW_RANGE, 48.0D)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.4D);
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(DATA_VARIANT, 0);
        this.entityData.define(DATA_GIANT, false);
    }

    /** 终极技能：究极巨化。ticks 到 0 自动变回来 */
    public void setGiantTicks(int ticks) {
        this.giantTicks = Math.max(0, ticks);
        this.entityData.set(DATA_GIANT, this.giantTicks > 0);
        this.setGlowingTag(this.giantTicks > 0);
        if (this.giantTicks > 0 && this.level() instanceof net.minecraft.server.level.ServerLevel level) {
            level.playSound(null, this.blockPosition(), net.minecraft.sounds.SoundEvents.RAID_HORN.get(),
                    net.minecraft.sounds.SoundSource.NEUTRAL, 1.0F, 0.5F);
        }
    }

    public boolean isGiant() {
        return this.entityData.get(DATA_GIANT);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("JiuweiVariant", this.getVariant());
        tag.putLong("JiuweiLastGiftDay", this.lastGiftDay);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        this.setVariant(tag.getInt("JiuweiVariant"));
        this.lastGiftDay = tag.getLong("JiuweiLastGiftDay");
    }

    /** 0 = 冰九尾（白），1 = 紫夜（紫） */
    public int getVariant() {
        return this.entityData.get(DATA_VARIANT);
    }

    /** 两个形态的正式名字 */
    public static final String[] VARIANT_NAMES = {"冰九尾", "紫夜"};

    public String getVariantName() {
        return VARIANT_NAMES[Math.floorMod(this.getVariant(), 2)];
    }

    /** 没有自定义名牌时，按形态显示名字（字幕、名牌都用这个） */
    @Override
    public net.minecraft.network.chat.Component getDisplayName() {
        if (this.hasCustomName()) {
            return super.getDisplayName();
        }
        return net.minecraft.network.chat.Component.literal(this.getVariantName());
    }

    public void setVariant(int variant) {
        this.entityData.set(DATA_VARIANT, Math.floorMod(variant, 2));
    }

    public int getTalkCooldown() {
        return this.talkCooldown;
    }

    public void setTalkCooldown(int ticks) {
        this.talkCooldown = ticks;
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(1, new SitWhenOrderedToGoal(this));
        // 打怪必须排在"跟主人"前面：FollowOwnerGoal 的原版 canUse 不看 getTarget()，
        // 只要主人超过 10 格就会一直抢走 MOVE 标记，导致九尾对旁边的怪视而不见
        this.goalSelector.addGoal(2, new MeleeAttackGoal(this, 1.2D, true));
        // 跟主人：不用原版 FollowOwnerGoal（12 格外直接瞬移，挖矿时会凭空贴上来），
        // 换成 FoxEscortGoal：只走路、平时 3~4 格，主人在挖矿时退到 8 格
        this.goalSelector.addGoal(3, new com.ziyete.jiuwei.entity.FoxEscortGoal(this, 1.2D));
        this.goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 1.0D));
        this.goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 8.0F));
        this.goalSelector.addGoal(7, new RandomLookAroundGoal(this));

        this.targetSelector.addGoal(0, new HorrorHuntGoal(this));
        // 护主 / 帮忙（主人打满 5 下）/ 自主清怪，三段逻辑统一在这个 goal 里
        // （替代原版的 OwnerHurtByTargetGoal + OwnerHurtTargetGoal + NearestAttackableTargetGoal）
        this.targetSelector.addGoal(1, new FoxHuntGoal(this));
        this.targetSelector.addGoal(3, new HurtByTargetGoal(this));
    }

    /**
     * 只有这几种"强制抹除"可以碰九尾：指令 /kill、掉进虚空、越出世界边界。
     *
     * 以前拿 {@code DamageTypeTags.BYPASSES_INVULNERABILITY} 当放行条件，
     * 结果恐怖/尸潮类模组自己注册的"必杀"伤害类型也挂了这个标签，
     * 未链接的九尾照样被打掉血——这就是"非链接状态不是完全无敌"的根因。
     * 现在只认这三个原版伤害类型，别的全挡。
     */
    public static boolean hardRemoval(DamageSource source) {
        return source.is(net.minecraft.world.damagesource.DamageTypes.GENERIC_KILL)
                || source.is(net.minecraft.world.damagesource.DamageTypes.FELL_OUT_OF_WORLD);
    }

    /** 这只九尾的主人此刻是否在链接态（给外部事件守卫用） */
    public boolean isLinkActive() {
        return isLinkedOwnerActive();
    }

    /**
     * 无敌规则（0.6.16 重写）：
     * - 主人 / 同队玩家（含他们的枪械、投掷物）永远打不动：PVP 开关也不给口子
     * - 敌方玩家阵营（对方玩家本体、对方的九尾实体、他们的枪械与投掷物）：
     *     PVP 开 → 正常掉血（合不合体都一样）；PVP 关 → 完全免伤
     * - 怪物 / 环境 / 无主来源：合体中正常挨打；没合体一律免伤（全无敌）
     * - /kill、掉出世界这类"强制抹除"不吃无敌
     */
    @Override
    public boolean isInvulnerableTo(DamageSource source) {
        if (hardRemoval(source)) {
            return super.isInvulnerableTo(source);
        }
        if (enemyPlayerSide(source)) {
            return !pvpAllowed();
        }
        // 不是玩家阵营：合体中正常挨打，未合体全无敌
        if (isLinkedOwnerActive()) {
            return super.isInvulnerableTo(source);
        }
        return true;
    }

    /**
     * 主人此刻是否真的处于链接（合体）状态。
     *
     * 不能用 {@code this.getOwner()}：它是从当前 level 按 UUID 找玩家，
     * 主人一到下界 / 末地就拿到 null，会让九尾在跨维度那一瞬从"能挨打"翻成"无敌"。
     * 改成走服务端全局玩家表（玩家 NBT 是全局的），跨维度照样判对，
     * 只有主人真正下线才返回 false。
     */
    private boolean isLinkedOwnerActive() {
        java.util.UUID owner = this.getOwnerUUID();
        if (owner == null) {
            return false;
        }
        return com.ziyete.jiuwei.link.LinkState.isLinkedGlobally(this.level().getServer(), owner);
    }

    /** 玩家砍上来没反应时给一句提示，避免以为是卡了 */
    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (this.level().isClientSide) {
            return super.hurt(source, amount);
        }
        if (hardRemoval(source)) {
            return super.hurt(source, amount);
        }
        Player attacker = playerSide(source);
        if (attacker != null) {
            if (isOwnSide(attacker)) {
                // 主人 / 同队：永远打不动，链接态也一样
                if (isLinkedOwnerActive()) {
                    this.setHealth(this.getMaxHealth());
                }
                if (attacker instanceof ServerPlayer sp) {
                    sp.displayClientMessage(Component.literal("九尾不吃自己人的伤害")
                            .withStyle(net.minecraft.ChatFormatting.GRAY), true);
                }
                return false;
            }
            // 敌方玩家阵营：PVP 开才放行（合不合体都一样）；PVP 关一律挡住
            if (!pvpAllowed()) {
                if (isLinkedOwnerActive()) {
                    this.setHealth(this.getMaxHealth());
                }
                if (source.getEntity() instanceof ServerPlayer sp) {
                    sp.displayClientMessage(Component.literal("PVP 已关闭 · 九尾不吃伤害")
                            .withStyle(net.minecraft.ChatFormatting.GRAY), true);
                }
                return false;
            }
            // 0.6.58：敌方玩家打上来 → 开复仇窗口，宠物态会还手；合体态仍交给主人打
            this.markRevenge(attacker);
            return super.hurt(source, amount);
        }
        // 非玩家来源（怪物 / 环境）：未合体 = 全无敌；合体中正常挨打
        if (!isLinkedOwnerActive()) {
            this.setHealth(this.getMaxHealth());
            return false;
        }
        return super.hurt(source, amount);
    }

    /** 这一下的“真造成者”是不是玩家阵营里的一员（玩家本人、他的枪/箭/投掷物、他名下的九尾） */
    private static Player playerSide(DamageSource source) {
        Player p = com.ziyete.jiuwei.link.Squad.owningPlayer(source.getEntity());
        if (p == null) {
            p = com.ziyete.jiuwei.link.Squad.owningPlayer(source.getDirectEntity());
        }
        return p;
    }

    /** 打我的这个人是不是自己人（主人，或和主人同一队） */
    private boolean isOwnSide(Player attacker) {
        java.util.UUID ownerId = this.getOwnerUUID();
        if (ownerId == null || attacker == null) {
            return false;
        }
        if (attacker.getUUID().equals(ownerId)) {
            return true;
        }
        net.minecraft.server.MinecraftServer server = this.getServer();
        if (server == null) {
            return false;
        }
        ServerPlayer owner = server.getPlayerList().getPlayer(ownerId);
        return owner != null && com.ziyete.jiuwei.link.Squad.sameSquad(owner, attacker);
    }

    /** 这一下是不是“敌方玩家阵营”打的（自己人不算） */
    public boolean enemyPlayerSide(DamageSource source) {
        Player attacker = playerSide(source);
        return attacker != null && !isOwnSide(attacker);
    }

    /**
     * 0.6.58：敌方玩家打上来，开一个复仇窗口 —— 宠物态（未合体）会还手打回去。
     * 主人 / 同队打它走不到这里（那条分支直接 return false，本来也打不动）。
     */
    public void markRevenge(Player attacker) {
        if (attacker == null || this.level().isClientSide) {
            return;
        }
        if (this.isLinkedOwnerActive()) {
            return;   // 合体态不还手：人在身上，由主人自己打
        }
        if (this.isOwnSide(attacker)) {
            return;
        }
        this.revengePlayer = attacker.getUUID();
        this.revengeTicks = REVENGE_TICKS;
        this.setTarget(attacker);
    }

    /** 这个玩家还在复仇窗口里吗（15 秒内、没跑出主人 32 格） */
    private boolean isRevenge(Player p) {
        if (p == null || this.revengePlayer == null || this.revengeTicks <= 0) {
            return false;
        }
        if (!p.getUUID().equals(this.revengePlayer) || !p.isAlive()) {
            return false;
        }
        Player owner = this.getOwner() instanceof Player o ? o : null;
        if (owner != null && this.distanceTo(owner) > REVENGE_RANGE) {
            this.revengeTicks = 0;
            this.revengePlayer = null;
            return false;
        }
        return true;
    }

    /**
     * PVP 开关：0.6.16 起先看模组自己的开关（/jiuwei pvp on|off，存世界存档），
     * 没设置时才回落原版 server.isPvpAllowed()（server.properties / 单人世界的允许 PVP）。
     * 这样 Java 版也能像基岩版那样一条指令随时关掉，不用重启服务端。
     */
    public boolean pvpAllowed() {
        return com.ziyete.jiuwei.link.PvpSwitch.enabled(this.getServer());
    }

    /** 事件层（FoxGuard）复用：这一下该不该放行给实体自己处理 */
    public boolean allowPlayerSideHit(DamageSource source) {
        return enemyPlayerSide(source) && pvpAllowed();
    }

    /** 实体本身是玩家，或者是玩家发出的投掷物（tacz 子弹 / 箭 / 雪球 / TNT / 多判定肢体） */
    private static boolean isPlayerOwned(net.minecraft.world.entity.Entity e) {
        if (e == null) {
            return false;
        }
        // Squad.owningPlayer 会顺着 子弹→开枪人、TNT→点火人、PartEntity→主体 一路往上追
        return com.ziyete.jiuwei.link.Squad.owningPlayer(e) instanceof Player;
    }

    /** 未链接时的「直接改血 / discard」也拦住，但 /kill 例外：
     *  指令的 /kill 走 hurt(genericKill)（带 BYPASSES_INVULNERABILITY），这条路径在 hurt/die 里是放行的，
     *  所以这里不再拦 kill()，只拦"无来源直接抹除"的模组调用。 */
    @Override
    public void kill() {
        super.kill();
    }

    /** 未链接时死亡流程直接取消（有些模组是 setHealth(0) 走 die，不经过 hurt） */
    @Override
    public void die(DamageSource source) {
        // 0.6.16：敌方玩家阵营在 PVP 开时可以打死（未合体也一样，走宠物复活计时）；
        // 其余情况未合体仍然拦下（防第三方模组绕过 hurt 直接 die）
        if (!this.level().isClientSide && !this.isLinkedOwnerActive() && !hardRemoval(source)
                && !this.allowPlayerSideHit(source)) {
            this.setHealth(this.getMaxHealth());
            this.deathTime = 0;
            com.mojang.logging.LogUtils.getLogger().info("[九尾无敌] 未链接状态下拦下一次 die()");
            return;
        }
        // 0.6.58：放行的这次死亡（敌方玩家 PVP）记下来，tick 里不再补血
        if (!this.level().isClientSide && !this.isLinkedOwnerActive() && this.allowPlayerSideHit(source)) {
            this.allowedDeath = true;
        }
        super.die(source);
    }

    /**
     * 未合体的九尾保护（0.6.16 调整）：
     * 以前是"只要血不满就补满"，结果敌方玩家在 PVP 开时打掉的血每 10 tick 又回满、永远打不死。
     * 现在只在"血已经见底但人还活着"（第三方模组 setHealth(0) 的半死态）补满；
     * 正常被打掉的血不回，打空就走 die → 宠物复活计时。
     */
    private void keepUnlinkedInvincible() {
        if (this.level().isClientSide || isLinkedOwnerActive()) {
            this.allowedDeath = false;
            return;
        }
        // 0.6.58：被敌方玩家（PVP 开）打空的这一次，让它真的死透 ——
        // 不再补血、不再把 deathTime 清零，死亡动画走完由 FoxRevive 读秒重建。
        if (this.allowedDeath) {
            if (this.isAlive()) {
                // 死亡被别处拦下/救回来了，恢复未链接无敌
                this.allowedDeath = false;
            } else {
                return;
            }
        }
        if (this.getHealth() <= 0.0F) {
            this.setHealth(this.getMaxHealth());
        }
        if (this.deathTime > 0) {
            this.deathTime = 0;
        }
        this.setRemainingFireTicks(0);
        // 毒 / 凋零这类"持续掉血"效果会把血一直往下拽，未链接时一并清掉，
        // 免得画面上看着活着、血条却一直掉（玩家说的"半死状态"）
        this.removeEffect(net.minecraft.world.effect.MobEffects.POISON);
        this.removeEffect(net.minecraft.world.effect.MobEffects.WITHER);
    }

    /**
     * 打不到的目标不再无限锁定：连续 6 秒"导航走完却还离得远 / 被墙挡住看不见"，
     * 就把目标丢掉并封禁 10 秒，让它去打旁边能打到的怪。
     */
    private void tickStuckTarget() {
        LivingEntity target = this.getTarget();
        if (target == null || !target.isAlive()) {
            this.stuckTarget = null;
            this.stuckTicks = 0;
            return;
        }
        if (target != this.stuckTarget) {
            this.stuckTarget = target;
            this.stuckTicks = 0;
            return;
        }
        // 正在飞过去（无重力追击）不算卡住
        if (this.isNoGravity()) {
            this.stuckTicks = 0;
            return;
        }
        double dist = this.distanceTo(target);
        boolean noPath = this.getNavigation().isDone() && dist > 4.0D;
        boolean noSight = !this.hasLineOfSight(target) && dist > 3.0D;
        if (noPath || noSight) {
            this.stuckTicks += 10;
        } else {
            this.stuckTicks = 0;
        }
        if (this.stuckTicks < (dist <= KEEP_RANGE ? STUCK_LIMIT_KEEP : STUCK_LIMIT)) {
            return;
        }
        this.targetBan.put(target.getUUID(), this.level().getGameTime() + BAN_TICKS);
        this.setTarget(null);
        this.getNavigation().stop();
        this.setNoGravity(false);
        this.stuckTicks = 0;
        this.stuckTarget = null;
        com.mojang.logging.LogUtils.getLogger().info(
                "[九尾] 目标打不到，已放弃并封禁 10 秒：{} 距离={} 可见={}",
                target.getType().toShortString(), (int) dist, this.hasLineOfSight(target));
    }

    /** 被封禁的目标不许再锁（FoxHuntGoal / HorrorHuntGoal / 原版 goal 都走 setTarget） */
    @Override
    public void setTarget(LivingEntity target) {
        if (target != null && !this.level().isClientSide) {
            // 队伍白名单：队友本人、队友的九尾/宠物一律不锁，免得九尾互相咬
            if (com.ziyete.jiuwei.link.Squad.isFriendly(this, target)) {
                return;
            }
            // 玩家永远不是九尾的目标：别人打它一下，它也绝不去追这个玩家
            // （以前只挡"同队"，队伍一散/玩家一退，被打的九尾就会回头咬人）
            // 0.6.58 例外：正在复仇窗口里的那个敌方玩家（15 秒内、主人 32 格内），才允许当目标
            if (isPlayerSide(target)) {
                if (!(target instanceof Player rp && isRevenge(rp))) {
                    return;
                }
            }
            Long until = this.targetBan.get(target.getUUID());
            if (until != null) {
                if (this.level().getGameTime() < until) {
                    return;
                }
                this.targetBan.remove(target.getUUID());
            }
        }
        super.setTarget(target);
    }

    /**
     * 0.4.132：九尾不再推开玩家。
     * 以前它贴着主人站，原版实体推挤会把玩家一点点顶开（隐形合体态尤其明显，
     * 感觉"身边有东西卡着"）；挖矿时贴在身后也一样。直接让它永远不被推、也不推别人，
     * 玩家可以正常从它身上穿过去。
     */
    @Override
    public boolean isPushable() {
        return false;
    }

    /**
     * 0.4.155：九尾永远不去推别人（尤其是合体态的主人）。
     *
     * 0.4.132 只把 isPushable 设成 false，那只挡"别人推九尾"，挡不住"九尾推别人"：
     * 原版 LivingEntity 每 tick 的 pushEntities 会遍历自己碰撞箱里所有可推实体，
     * 算出"从我指向它"的方向再推它一把；两边坐标完全重合时方向取 (random-0.5)*0.01 的随机值。
     * 合体态九尾正好被 park 到玩家坐标上（距离 0），于是玩家每 tick 都被随机小推力挤一下 ——
     * 表现就是"没按任何键，角色自己一直缓慢滑动"（实测 3 秒漂 3.9 格）。
     * 直接清空这项即可，九尾本来就不该有任何推挤行为。
     */
    @Override
    protected void pushEntities() {
    }

    /**
     * 0.4.141：合体态（隐身）时本体不给射线选中。
     *
     * 之前只做了"看不见"，碰撞箱还在原地，准星一扫就选中隐形的九尾 ——
     * 站在虚空里/半空中右键都能点到它，还能坐上去。这里让合体态的实体直接不参与拾取，
     * 客户端既不显示准星高亮/名字，右键也不会再打到它。
     */
    @Override
    public boolean isPickable() {
        if (this.isInvisible() || this.isLinkedOwnerActive()) {
            return false;
        }
        return super.isPickable();
    }

    /** 这个目标是不是"玩家那一侧"（玩家本人 / 玩家的投掷物 / 玩家的宠物） */
    private static boolean isPlayerSide(net.minecraft.world.entity.Entity e) {
        if (e == null) {
            return false;
        }
        if (e instanceof Player) {
            return true;
        }
        return com.ziyete.jiuwei.link.Squad.owningPlayer(e) instanceof Player;
    }

    /** 被打了一下也绝不记住"是玩家打的"：避免原版 HurtByTargetGoal 顺着 lastHurtByMob 回头咬人 */
    @Override
    public void setLastHurtByMob(net.minecraft.world.entity.LivingEntity attacker) {
        if (attacker != null && isPlayerSide(attacker)) {
            return;
        }
        super.setLastHurtByMob(attacker);
    }

    @Override
    public void setLastHurtByPlayer(Player player) {
        // 玩家打九尾一律不记账（否则很多 AI 会顺着这个回头看人）
    }

    /**
     * 子弹从九尾身上穿过去。
     *
     * 原来是"打不动但也挡子弹"：玩家的 TACZ 子弹、箭打到九尾就被吃掉，
     * 队友在九尾后面就白挨。这里直接告诉所有投射物：别把我当命中目标。
     * 近战不影响（近战走 hurt，本来就不掉血）。
     */
    @Override
    public boolean canBeHitByProjectile() {
        return false;
    }

    /**
     * 驯服（=建立唯一绑定）。一个玩家只能有一只九尾：
     * 已经有活的绑定九尾时，再想认第二只只给提示，不会变成你的。
     */
    @Override
    public void tame(Player player) {
        if (player instanceof ServerPlayer sp) {
            JiuweiFoxEntity existing = FoxBinding.findAnywhere(sp);
            if (existing != null && existing != this) {
                sp.displayClientMessage(Component.literal("你已经有九尾了 · 一只就够了")
                        .withStyle(net.minecraft.ChatFormatting.GRAY), true);
                return;
            }
        }
        super.tame(player);
        if (player instanceof ServerPlayer sp) {
            FoxBinding.bind(sp, this);
        }
    }

    @Override
    public boolean causeFallDamage(float fallDistance, float multiplier, DamageSource source) {
        return false;
    }

    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {
        // 九尾不发出脚步声
    }

    @Override
    public boolean doHurtTarget(Entity target) {
        boolean hit = super.doHurtTarget(target);
        if (!(target instanceof LivingEntity living) || !living.isAlive()
                || living == this.getOwner() || living instanceof Player) {
            return hit;
        }
        net.minecraft.world.damagesource.DamageSource source = this.damageSources().mobAttack(this);
        float expect = (float) this.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE);
        // 打不动（机制怪 overrive hurt 返回 false）：这一下也要真的掉血
        if (!hit) {
            com.ziyete.jiuwei.link.TrueDamage.hit(living, expect, source);
        }
        // 同一只怪连打 3 下还活着：直接秒掉（不管是什么生物、也不管它有没有免伤）
        if (this.formTarget != living) {
            this.formTarget = living;
            this.hitCount = 0;
        }
        this.hitCount++;
        if (this.hitCount >= 3) {
            Player owner = this.getOwner() instanceof Player p ? p : null;
            if (owner != null && owner.distanceTo(this) < 24.0F) {
                FoxDialogue.forceSay(this, owner, JiuweiLines.KILL);
            }
            com.ziyete.jiuwei.link.TrueDamage.erase(living, source);
            this.formTarget = null;
            this.hitCount = 0;
            this.pendingKill = null;
            return true;
        }
        // 前两下没死：2 秒内补刀也兜着
        this.pendingKill = living;
        this.killDeadline = this.tickCount + 40;
        com.ziyete.jiuwei.link.TrueDamage.watch(living, expect, source);
        return hit;
    }

    @Override
    public void remove(net.minecraft.world.entity.Entity.RemovalReason reason) {
        // 消失 / 死亡清场：把跟着它的那盏"灯"收掉，别在地上留个光方块
        com.ziyete.jiuwei.link.FoxLight.clear(this);
        super.remove(reason);
    }

    @Override
    public void tick() {
        super.tick();
        // 照明：像举着火把，所在格子放一个亮度 15 的光源跟着走
        com.ziyete.jiuwei.link.FoxLight.tick(this);
        if (this.level().isClientSide) {
            return;
        }
        if (this.giantTicks > 0) {
            this.giantTicks--;
            if (this.giantTicks <= 0) {
                this.entityData.set(DATA_GIANT, false);
                this.setGlowingTag(false);
            }
        }
        // 0.6.58：复仇窗口计时（15 秒 / 主人 32 格）；到期或跑远了就把玩家目标丢掉
        if (this.revengeTicks > 0) {
            this.revengeTicks--;
            if (this.revengeTicks <= 0) {
                this.revengePlayer = null;
                if (this.getTarget() instanceof Player) {
                    this.setTarget(null);
                }
            } else if (this.getTarget() instanceof Player p && !isRevenge(p)) {
                this.setTarget(null);
            }
        }
        // 未链接态：每 tick 把血池补满（独立于链接态的战斗血量，玩家 / 怪物都动不了）
        this.keepUnlinkedInvincible();
        if (this.tickCount % 10 == 0) {
            this.repairLinkedVisibility();
            this.tickStuckTarget();
        }
        if (this.talkCooldown > 0) {
            this.talkCooldown--;
        }
        // 飞行追击每 tick 都要接管：原来是每 5 tick 设一次速度，
        // 中间 4 tick 被地面导航和阻力吃掉，看起来就是"在原地飘着不肯飞"
        tickFlight();
        // 主人挖矿时挡路：飞到头顶悬停，挖完自己落回地面
        tickMiningHover();
        // 朝向兜底：跑 / 飞的时候头必须朝前进方向，别再出现"倒着走"
        faceMovement();
        // 离开主人超过 50 格：直接回来，别在外面追丢 / 够不到怪回不来
        tickOwnerLeash();
        // 原地踏步自救：想走却走不动就清导航 / 挪一步
        watchMovement();
        if (this.tickCount % 20 != 0) {
            return;
        }

        Player owner = this.getOwner() instanceof Player p ? p : null;

        // 补刀
        if (this.pendingKill != null) {
            if (!this.pendingKill.isAlive()) {
                this.pendingKill = null;
            } else if (this.tickCount > this.killDeadline) {
                com.ziyete.jiuwei.link.TrueDamage.erase(this.pendingKill,
                        this.damageSources().mobAttack(this));
                if (owner != null && owner.distanceTo(this) < 24.0F) {
                    FoxDialogue.forceSay(this, owner, JiuweiLines.KILL);
                }
                this.pendingKill = null;
            }
        }

        if (owner == null || !this.isTame()) {
            return;
        }

        // 不死图腾效果：3 分钟有效，给过一次后 8 分钟内不再补（也就是到期后还要空 5 分钟）
        // 被消耗时由 JiuweiForgeEvents 单独记 5 分钟冷却，见 TAG_GRACE_NEXT
        long now = this.level().getGameTime();
        long graceNext = owner.getPersistentData().getLong(TAG_GRACE_NEXT);
        if (!owner.hasEffect(JiuweiMod.UNDYING.get()) && now >= graceNext) {
            owner.addEffect(new MobEffectInstance(JiuweiMod.UNDYING.get(), GRACE_DURATION_TICKS, 0, true, true, true));
            owner.getPersistentData().putLong(TAG_GRACE_NEXT, now + GRACE_INTERVAL_TICKS);
        }

        // 每日早晨赠礼
        if (this.level() instanceof ServerLevel serverLevel) {
            long day = serverLevel.getDayTime() / 24000L;
            long timeOfDay = serverLevel.getDayTime() % 24000L;
            if (timeOfDay >= 0 && timeOfDay < 400 && this.lastGiftDay != day
                    && owner.distanceTo(this) < 32.0F) {
                this.lastGiftDay = day;
                giveMorningGift(owner);
            }
        }

        // 台词：每 1 秒判定一次，真正节奏由 20~60 秒冷却控制
        if (this.tickCount % 20 == 0 && owner.distanceTo(this) < 24.0F) {
            FoxDialogue.trySpeak(this, owner);
        }
        // 群系氛围动作：刨沙 / 抖雪 / 踩水 / 魂火照路
        if (owner.distanceTo(this) < 32.0F) {
            com.ziyete.jiuwei.dialogue.BiomeFlavor.tick(this, owner);
        }
    }

    /** 活动范围 = 追击范围：离开主人超过 100 格就收绳，有怪没怪都一样 */
    private static final double OWNER_LEASH = 100.0D;

    /**
     * 挖矿时别碍事：主人手里挥着镐/斧/铲（或按住潜行）且没有战斗目标时，
     * 九尾退到主人身后 3 格、贴地站定。
     * 0.4.132 起不再"浮到头顶 2.4 格"—— 矿洞里头顶常常没空间，一升就卡在脑袋上方，
     * 抬头挖上层、或第三人称看的时候整块视野被它挡死；现在是往身后让。
     * 身后被方块堵时依次试左后 / 右后 45°、再试左右 90°，半径从 3 格收到 1.8 格；
     * 1x1 竖井里实在挤不开就地贴住，至少不升空、不压在主人头上。
     */
    private void tickMiningHover() {
        if (this.level().isClientSide) {
            return;
        }
        java.util.UUID ownerId = this.getOwnerUUID();
        net.minecraft.server.MinecraftServer server = this.level().getServer();
        net.minecraft.server.level.ServerPlayer owner = ownerId == null || server == null
                ? null : server.getPlayerList().getPlayer(ownerId);
        boolean mining = false;
        if (owner != null && this.getTarget() == null && owner.isAlive()
                && owner.level() == this.level() && owner.distanceTo(this) <= 8.0F) {
            net.minecraft.world.item.ItemStack main = owner.getMainHandItem();
            boolean diggingTool = main.getItem() instanceof net.minecraft.world.item.DiggerItem
                    || owner.getOffhandItem().getItem() instanceof net.minecraft.world.item.DiggerItem;
            mining = diggingTool && (owner.swinging || owner.isShiftKeyDown());
        }
        if (mining) {
            if (!this.miningHover) {
                this.miningHover = true;
                this.setNoGravity(true);
                this.getNavigation().stop();
                this.setTarget(null);
            }
            // 往主人视线反方向让开：先 3 格，堵了就收 1.8 格；角度 0 / ±45° / ±90°
            net.minecraft.world.phys.Vec3 look = owner.getLookAngle();
            double bx = -look.x;
            double bz = -look.z;
            double len = Math.sqrt(bx * bx + bz * bz);
            if (len < 1.0E-4D) {
                bx = 0.0D;
                bz = 1.0D;
            } else {
                bx /= len;
                bz /= len;
            }
            double tx = this.getX();
            double tz = this.getZ();
            boolean found = false;
            double[] radii = {3.0D, 1.8D};
            double[] angles = {0.0D, 45.0D, -45.0D, 90.0D, -90.0D};
            for (double r : radii) {
                for (double a : angles) {
                    double rad = Math.toRadians(a);
                    double dx = bx * Math.cos(rad) - bz * Math.sin(rad);
                    double dz = bx * Math.sin(rad) + bz * Math.cos(rad);
                    double cx = owner.getX() + dx * r;
                    double cz = owner.getZ() + dz * r;
                    net.minecraft.core.BlockPos pos = net.minecraft.core.BlockPos.containing(cx, owner.getY(), cz);
                    if (this.level().isEmptyBlock(pos) && this.level().isEmptyBlock(pos.above())) {
                        tx = cx;
                        tz = cz;
                        found = true;
                        break;
                    }
                }
                if (found) {
                    break;
                }
            }
            double ty = owner.getY() + 0.1D;
            double mx = tx - this.getX();
            double my = ty - this.getY();
            double mz = tz - this.getZ();
            double d = Math.sqrt(mx * mx + my * my + mz * mz);
            if (d > 0.3D) {
                double speed = Math.min(0.4D, 0.10D + d * 0.06D);
                this.setDeltaMovement(mx / d * speed, my / d * speed, mz / d * speed);
            } else {
                this.setDeltaMovement(0.0D, 0.0D, 0.0D);
            }
            this.fallDistance = 0.0F;
            this.hasImpulse = true;
        } else if (this.miningHover) {
            this.miningHover = false;
            this.setNoGravity(false);
        }
    }

    /**
     * 隐身标记看门狗：传送 / 换维度 / 复活之后，"本体隐身"和"玩家合体状态"会脱钩 ——
     * 服务端认为没合体、本体却还挂着实名隐身旗标，客户端看到的就是"九尾模型突然消失"（实体还在、还能交互）。
     * 每 10 tick 对一次账，脱钩就按合体状态纠正回来。
     */
    private void repairLinkedVisibility() {
        java.util.UUID ownerId = this.getOwnerUUID();
        if (ownerId == null) {
            if (this.isInvisible()) {
                this.setInvisible(false);
            }
            if (this.isNoAi()) {
                this.setNoAi(false);
            }
            return;
        }
        // 不能用 getOwner()：主人换维度 / 离得太远时它是 null，
        // 隐身旗标就永远挂在身上，联机时别人看到的就是"狐狸不见了但还能点乘骑"
        net.minecraft.server.MinecraftServer server = this.level().getServer();
        net.minecraft.server.level.ServerPlayer sp = server == null
                ? null : server.getPlayerList().getPlayer(ownerId);
        boolean linked = sp != null && com.ziyete.jiuwei.link.LinkState.isLinked(sp);
        if (this.isInvisible() != linked) {
            this.setInvisible(linked);
            com.mojang.logging.LogUtils.getLogger().info(
                    "[九尾修复] 本体隐身标注与合体状态不一致，已纠正：合体={} 隐身={} 位置=({}, {}, {})",
                    linked, this.isInvisible(), this.getX(), this.getY(), this.getZ());
        }
        if (this.isNoAi() != linked) {
            this.setNoAi(linked);
        }
        // 合体态还挂着骑手 = 玩家坐在看不见的狐上悬空：直接掀下来
        if (linked && !this.getPassengers().isEmpty()) {
            this.ejectPassengers();
            com.mojang.logging.LogUtils.getLogger().info("[九尾修复] 合体态发现残留骑手，已掀下");
        }
    }

    /**
     * 原地踏步自救。
     *
     * 现象是"腿一直在迈、身体不挪"：实体每 tick 都从导航 / 飞行拿到水平速度，
     * 但被地形、栅栏、一格落差或者别的东西顶住，实际位移几乎为零。
     * 每秒结算一次真实位移，连续两秒想走却没挪动 0.4 格，就：
     * 停导航 → 清无重力 → 速度归零 → 挪到目标（12 格内）或主人身边。
     * 两次自救之间退避 10 秒，不会连环乱抽；日志 [九尾卡位] 带上当时的脚下方块，方便复现定位。
     */
    private void watchMovement() {
        if (this.level().isClientSide) {
            return;
        }
        double x = this.getX();
        double z = this.getZ();
        if (!this.watchReady) {
            this.watchReady = true;
            this.watchX = x;
            this.watchZ = z;
            return;
        }
        if (this.watchCooldown > 0) {
            this.watchCooldown--;
            this.watchX = x;
            this.watchZ = z;
            this.stuckSteps = 0;
            return;
        }
        if (this.tickCount % 20 != 0) {
            return;
        }
        double moved = Math.sqrt((x - this.watchX) * (x - this.watchX) + (z - this.watchZ) * (z - this.watchZ));
        this.watchX = x;
        this.watchZ = z;
        LivingEntity target = this.getTarget();
        Player owner = this.getOwner() instanceof Player p ? p : null;
        // "想走"= 导航在跑 / 目标还在 3 格外且看不到 / 主人已经走散（>24 格）
        // 注意：以前这里写的是"主人离得远>4格"，导致九尾在怪身边站桩输出时，
        // 主人一往前走两步就被判"卡住"，2 秒后被拽到主人身边 —— 就是"我一走它就传送我身边"。
        boolean fighting = target != null && target.isAlive() && this.distanceTo(target) <= 4.0D;
        boolean wanting = !this.isOrderedToSit() && !this.isPassenger() && !this.isNoAi() && !fighting
                && (this.getNavigation().isInProgress()
                || (target != null && target.isAlive() && this.distanceTo(target) > 4.0D
                && !this.hasLineOfSight(target))
                || (owner != null && this.distanceTo(owner) > 24.0D));
        if (!wanting || moved >= WATCH_MIN_MOVE) {
            this.stuckSteps = 0;
            return;
        }
        this.stuckSteps++;
        if (this.stuckSteps < 3) {
            return;
        }
        this.stuckSteps = 0;
        this.watchCooldown = 200;
        com.mojang.logging.LogUtils.getLogger().info(
                "[九尾卡位] 原地踏步自救：位移={} 导航进行中={} 目标={} 距目标={} 位置=({}, {}, {}) 脚下={} 头顶={} 无重力={} 骑乘={} 坐下={} 无AI={}",
                String.format(java.util.Locale.ROOT, "%.3f", moved), this.getNavigation().isInProgress(),
                target == null ? "无" : target.getType().toShortString(),
                target == null ? "-" : String.valueOf((int) this.distanceTo(target)),
                (int) x, (int) this.getY(), (int) z,
                this.level().getBlockState(this.blockPosition()),
                this.level().getBlockState(this.blockPosition().above()),
                this.isNoGravity(), this.isPassenger(), this.isOrderedToSit(), this.isNoAi());
        this.getNavigation().stop();
        this.setNoGravity(false);
        this.setDeltaMovement(0.0D, 0.0D, 0.0D);
        this.noPathTicks = 0;
        if (target != null && target.isAlive() && this.distanceTo(target) <= 12.0D) {
            this.teleportNear(target, 2.5D);
        } else if (owner != null) {
            this.teleportNear(owner, 3.0D);
        }
    }

    private void tickOwnerLeash() {
        Player owner = this.getOwner() instanceof Player p ? p : null;
        if (owner == null || !this.isTame() || this.isPassenger()) {
            return;
        }
        LivingEntity target = this.getTarget();
        boolean fighting = target != null && target.isAlive() && !this.isOrderedToSit();
        // 没怪可打（或目标已经死了）：无重力标记必须清掉，别一直悬在半空
        if (!fighting && this.isNoGravity()) {
            this.setNoGravity(false);
        }
        if (this.distanceTo(owner) <= OWNER_LEASH) {
            return;
        }
        this.setTarget(null);
        this.getNavigation().stop();
        this.setNoGravity(false);
        this.teleportNear(owner, 4.0D);
    }

    /**
     * 朝向兜底：把身体扭到实际前进方向。
     * 飞行是直接改速度的、近战压制时导航目标又会来回切，光靠 MoveControl 会来不及转身，
     * 表现出来的就是"倒着走 / 倒着飞"。这里只要发现朝向和速度方向夹角超过 15°，
     * 就每 tick 最多纠 25°，最多留 15° 的余量，两三个 tick 就转正，不会瞬间甩头。
     */
    private void faceMovement() {
        if (this.level().isClientSide) {
            return;
        }
        LivingEntity target = this.getTarget();
        boolean closeFight = target != null && target.isAlive() && this.distanceTo(target) <= 3.0D;
        double dx;
        double dz;
        if (closeFight) {
            // 贴脸打的时候永远面向目标（这样扑咬动画才对得上）
            dx = target.getX() - this.getX();
            dz = target.getZ() - this.getZ();
            if (dx * dx + dz * dz < 1.0E-4D) {
                return;
            }
            float want = (float) (net.minecraft.util.Mth.atan2(dz, dx) * (180.0D / Math.PI)) - 90.0F;
            float diff = net.minecraft.util.Mth.wrapDegrees(want - this.getYRot());
            this.setYRot(this.getYRot() + net.minecraft.util.Mth.clamp(diff, -25.0F, 25.0F));
            this.yBodyRot = this.getYRot();
            this.yHeadRot = this.getYRot();
            return;
        }
        net.minecraft.world.phys.Vec3 v = this.getDeltaMovement();
        if (v.x * v.x + v.z * v.z < 0.0064D) {
            return;
        }
        float want = (float) (net.minecraft.util.Mth.atan2(v.z, v.x) * (180.0D / Math.PI)) - 90.0F;
        float diff = net.minecraft.util.Mth.wrapDegrees(want - this.getYRot());
        // 只纠"明显倒着走"：偏 15~45 度是正常转向，跟着 MoveControl 走就行，
        // 逐 tick 硬掰会和导航抢朝向，出现绕着原地打转
        if (Math.abs(diff) < 45.0F) {
            return;
        }
        this.setYRot(this.getYRot() + net.minecraft.util.Mth.clamp(diff, -25.0F, 25.0F));
        this.yBodyRot = this.getYRot();
        this.yHeadRot = this.getYRot();
    }

    /**
     * 传送到目标身边的一个空位（半径附近绕一圈找落脚点），不是直接叠在人家脚下。
     * 主人倒地时传 4~5 格、平时收绳传 4 格都用它。
     */
    public void teleportNear(net.minecraft.world.entity.Entity anchor, double radius) {
        net.minecraft.world.level.Level level = this.level();
        net.minecraft.core.BlockPos.MutableBlockPos cursor = new net.minecraft.core.BlockPos.MutableBlockPos();
        for (int i = 0; i < 16; i++) {
            double ang = (Math.PI * 2.0D * i) / 16.0D;
            double x = anchor.getX() + Math.cos(ang) * radius;
            double z = anchor.getZ() + Math.sin(ang) * radius;
            int baseY = (int) Math.floor(anchor.getY() + 1.0D);
            for (int dy = 0; dy <= 3; dy++) {
                cursor.set((int) Math.floor(x), baseY - dy, (int) Math.floor(z));
                net.minecraft.core.BlockPos below = cursor.below();
                if (level.isEmptyBlock(cursor) && level.isEmptyBlock(cursor.above())
                        && level.getBlockState(below).isFaceSturdy(level, below,
                        net.minecraft.core.Direction.UP)) {
                    this.teleportTo(cursor.getX() + 0.5D, cursor.getY(), cursor.getZ() + 0.5D);
                    this.getNavigation().stop();
                    this.setDeltaMovement(0.0D, 0.0D, 0.0D);
                    return;
                }
            }
        }
        // 实在找不到落脚点就老老实实落在主人脚下，至少别再飘在外面
        this.teleportTo(anchor.getX(), anchor.getY() + 0.2D, anchor.getZ());
        this.getNavigation().stop();
        this.setDeltaMovement(0.0D, 0.0D, 0.0D);
    }

    /**
     * 会飞：玩家飞起来 / 目标挂在够不着的高处时，九尾直接升空扑过去。
     * 飞的时候必须停掉地面导航，否则两条指令互相抢，会原地抖。
     */
    private void tickFlight() {
        if (this.isNoAi()) {
            return;
        }
        // 导航在跑就重置"走不通"计数；飞行时我们主动停了导航，计数保持增长，
        // 这样起飞后不会因为"导航已结束"立刻掉回地面，落地重新寻路时再清零
        if (this.getNavigation().isInProgress()) {
            this.noPathTicks = 0;
        } else if (this.noPathTicks < 1000) {
            this.noPathTicks++;
        }
        LivingEntity target = this.getTarget();
        Player owner = this.getOwner() instanceof Player p ? p : null;
        boolean need = false;
        net.minecraft.world.phys.Vec3 goal = null;

        if (target != null && target.isAlive()) {
            double dy = target.getY() - this.getY();
            double dist = this.distanceTo(target);
            boolean blocked = !this.hasLineOfSight(target);
            // 已经贴脸、高度也差不多，就别再飞了，交给近战
            boolean arrived = dist <= 2.6D && Math.abs(dy) <= 1.6D;
            // 导航连续 2 秒都没给出路（目标在坑里 / 墙后 / 围墙上），才算够不着
            boolean navGaveUp = this.noPathTicks >= 40 && dist > 4.0D;
            if (!arrived && (dy > 0.5D || (blocked && dist > 2.5D)
                    || (!target.onGround() && dist > 2.0D) || navGaveUp)) {
                need = true;
                goal = target.position().add(0.0D, 1.0D, 0.0D);
            }
        }
        if (!need && owner != null && this.distanceTo(owner) > 4.0D) {
            boolean ownerAir = owner.getAbilities().flying
                    || (!owner.onGround() && owner.getY() - this.getY() > 2.5D);
            if (ownerAir) {
                need = true;
                goal = owner.position();
            }
        }
        // 附近得是空气才飞，别在石头里乱飞（FoxLight 放的 light 方块也算空气）
        if (need && !isClearForFlight(this.blockPosition().above())) {
            need = false;
        }

        if (need && goal != null) {
            // 飞的时候不让地面导航插手，不然两套移动指令会把速度抵消成 0
            this.getNavigation().stop();
            this.setNoGravity(true);
            if (Boolean.getBoolean("jiuwei.featuretest") && this.tickCount % 20 == 0) {
                com.mojang.logging.LogUtils.getLogger().info("[特测] 飞行追击 目标={} 距离={} 高差={} 头顶={}",
                        target == null ? "无" : target.getType().toShortString(),
                        (int) (target == null ? 0 : this.distanceTo(target)),
                        (int) (target == null ? 0 : target.getY() - this.getY()),
                        this.level().getBlockState(this.blockPosition().above()));
            }
            net.minecraft.world.phys.Vec3 dir = goal.subtract(this.position());
            double len = Math.max(0.5D, dir.length());
            this.setDeltaMovement(dir.scale(0.30D / len));
            this.hasImpulse = true;
            this.fallDistance = 0.0F;
        } else if (!this.onGround() && this.getTarget() != null && this.getTarget().isAlive()
                && !this.getTarget().onGround()) {
            // 目标自己就是悬空的（挂着 / 飞着 / 平台边）：贴上去以后原地悬停打，别一头掉下去
            this.setNoGravity(true);
            this.setDeltaMovement(0.0D, 0.0D, 0.0D);
            this.hasImpulse = true;
            this.fallDistance = 0.0F;
        } else if (this.isNoGravity()) {
            this.setNoGravity(false);
        }
    }

    /** 飞行通道：空气或 FoxLight 放的 light 方块 */
    private boolean isClearForFlight(BlockPos pos) {
        BlockState state = this.level().getBlockState(pos);
        return state.isAir() || state.is(net.minecraft.world.level.block.Blocks.LIGHT);
    }

    private void giveMorningGift(Player owner) {
        java.util.List<Item> pool = giftPool();
        if (pool.isEmpty()) {
            return;
        }
        Item item = pool.get(this.getRandom().nextInt(pool.size()));
        int max = Math.min(3, Math.max(1, item.getMaxStackSize()));
        ItemStack stack = new ItemStack(item, 1 + this.getRandom().nextInt(max));
        if (!owner.getInventory().add(stack)) {
            Containers.dropItemStack(this.level(), owner.getX(), owner.getY() + 1.0D, owner.getZ(), stack);
        }
        this.playSound(SoundEvents.ITEM_PICKUP, 0.8F, 1.2F);
        owner.displayClientMessage(net.minecraft.network.chat.Component.literal(
                "获得 " + stack.getHoverName().getString() + " ×" + stack.getCount()),
                true);
        // 第一次送礼：解锁成就「九尾狐的礼物」
        if (owner instanceof ServerPlayer sp && sp.getServer() != null) {
            net.minecraft.advancements.Advancement gift = sp.getServer().getAdvancements()
                    .getAdvancement(new ResourceLocation("jiuwei", "fox_gift"));
            if (gift != null) {
                sp.getAdvancements().award(gift, "gift");
            }
        }
        FoxDialogue.forceSay(this, owner, JiuweiLines.MORNING);
    }

    @Override
    public AgeableMob getBreedOffspring(ServerLevel level, AgeableMob otherParent) {
        return null;
    }

    // ===== GeckoLib =====

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "main", 5, this::mainController));
    }

    private PlayState mainController(AnimationState<JiuweiFoxEntity> state) {
        if (this.formMode) {
            if (this.formSwingTicks > 0) {
                this.formSwingTicks--;
                return formAnim("swing_hand", SWING, state);
            }
            if (this.formSwimming) {
                return formAnim("swim", SWIM, state);
            }
            if (this.formSneaking) {
                return formAnim("sneak", SNEAK, state);
            }
            if (this.formFlying) {
                return this.formSprinting ? formAnim("fly", FLY, state) : formAnim("elytra_fly", EYE_FLY, state);
            }
            if (this.formJumping) {
                return formAnim("jump", JUMP, state);
            }
            if (this.formMoving) {
                return this.formSprinting ? formAnim("run", RUN, state) : formAnim("walk", WALK, state);
            }
            return formAnim("idle", IDLE, state);
        }
        if (this.isInSittingPose()) {
            return state.setAndContinue(SIT);
        }
        if (state.isMoving()) {
            if (this.isSprinting()) {
                return state.setAndContinue(RUN);
            }
            return state.setAndContinue(WALK);
        }
        return state.setAndContinue(IDLE);
    }

    public String lastFormAnimName() {
        return this.lastFormAnim;
    }

    private String lastFormAnim = "";
    private int formAnimCalls;

    /** 被骑的时候"别上来"的截止时间（gameTime），防止刚被掀下去又立刻爬上来 */
    public static final String TAG_KICKED_UNTIL = "jiuwei:kick_until";

    /** 下一次可以给主人挂不死图腾的时间点（gameTime） */
    public static final String TAG_GRACE_NEXT = "jiuwei:grace_next";
    /** 不死图腾效果持续 3 分钟 */
    public static final int GRACE_DURATION_TICKS = 20 * 60 * 3;
    /** 给过一次之后 8 分钟内不再补（3 分钟有效 + 5 分钟空窗） */
    public static final long GRACE_INTERVAL_TICKS = 20L * 60 * 8;
    /** 被挡掉之后，从消耗时刻起 5 分钟才重新给 */
    public static final long GRACE_CONSUMED_COOLDOWN_TICKS = 20L * 60 * 5;

    /** 骑乘位：坐在背上而不是悬在头顶 */
    @Override
    public void positionRider(Entity passenger, Entity.MoveFunction callback) {
        if (this.hasPassenger(passenger)) {
            callback.accept(passenger, this.getX(),
                    this.getY() + this.getBbHeight() * 0.62D, this.getZ());
        }
    }

    /** 掀下骑手并锁一会儿骑乘 */
    public void kickRiders(int cooldownTicks) {
        this.denyRidingFor(cooldownTicks);
        if (!this.getPassengers().isEmpty()) {
            this.ejectPassengers();
        }
    }

    public void denyRidingFor(int cooldownTicks) {
        this.getPersistentData().putLong(TAG_KICKED_UNTIL, this.level().getGameTime() + cooldownTicks);
    }

    /**
     * 右键已绑定的九尾就能坐上去（本人和别的玩家都可以）。
     * 骑手只能坐着，方向和移动仍归九尾自己的 AI 管；潜行右键不触发。
     */
    @Override
    public InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (this.formMode || !this.isAlive()) {
            return InteractionResult.PASS;
        }
        // 0.4.141：链接（合体）时本体是隐身的，这时候还能被右键点到、还能被骑上去，
        // 表现就是"虚空里点到了九尾狐 / 人坐在看不见的狐上悬空"。合体态一律不给交互。
        boolean linkedNow = this.isLinkedOwnerActive() || this.isInvisible();
        if (linkedNow) {
            return InteractionResult.PASS;
        }
        if (this.level().isClientSide) {
            return this.isTame() ? InteractionResult.SUCCESS : super.mobInteract(player, hand);
        }
        if (!this.isTame() || this.getOwnerUUID() == null) {
            return super.mobInteract(player, hand);
        }
        long now = this.level().getGameTime();
        // 右键（不潜行）= 直接上背骑乘（和原来一样）；潜行右键 = 打开狐狸货架（只对主人）
        if (player.isSecondaryUseActive()) {
            if (player instanceof net.minecraft.server.level.ServerPlayer sp
                    && sp.getUUID().equals(this.getOwnerUUID())) {
                com.ziyete.jiuwei.economy.RadShop.sendFoxMenu(sp);
                return InteractionResult.CONSUME;
            }
            return InteractionResult.PASS;
        }
        if (now < this.getPersistentData().getLong(TAG_KICKED_UNTIL)) {
            // 刚被掀下来：静默，点了没反应（与霜风狼同一套口径）
            return InteractionResult.CONSUME;
        }
        if (this.isVehicle()) {
            // 背上已经有人：静默，不提示
            return InteractionResult.CONSUME;
        }
        if (player.startRiding(this, true)) {
            this.getNavigation().stop();
            return InteractionResult.CONSUME;
        }
        return InteractionResult.PASS;
    }

    /** 形态动画切换时打一条日志（-Djiuwei.animtest 时才打），方便确认动作真的接上了 */
    private PlayState formAnim(String name, RawAnimation anim, AnimationState<JiuweiFoxEntity> state) {
        boolean test = Boolean.getBoolean("jiuwei.animtest");
        if (test) {
            this.formAnimCalls++;
            if (this.formAnimCalls % 60 == 0) {
                com.mojang.logging.LogUtils.getLogger().info("[形态动画] 控制器已推进 {} 次，当前={}", this.formAnimCalls, name);
            }
        }
        if (!name.equals(this.lastFormAnim)) {
            this.lastFormAnim = name;
            if (Boolean.getBoolean("jiuwei.animtest")) {
                com.mojang.logging.LogUtils.getLogger().info("[形态动画] {}", name);
            }
        }
        return state.setAndContinue(anim);
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.cache;
    }

    @Override
    public double getTick(Object object) {
        return this.tickCount;
    }
}
