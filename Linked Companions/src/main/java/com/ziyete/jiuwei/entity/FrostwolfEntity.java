package com.ziyete.jiuwei.entity;

import com.ziyete.jiuwei.link.Downed;
import com.ziyete.jiuwei.link.FrostwolfLink;
import com.ziyete.jiuwei.link.TrueDamage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.FollowOwnerGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.OwnerHurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.OwnerHurtTargetGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import org.jetbrains.annotations.Nullable;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimationController;
import software.bernie.geckolib.core.animation.AnimationState;
import software.bernie.geckolib.core.animation.RawAnimation;
import software.bernie.geckolib.core.object.PlayState;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.EnumSet;

/**
 * 霜风狼（虹光 044）。第六个伙伴，独立角色，自有技能池（Q 冰刃 / E 尾击 / X 冰封龙卷）。
 *
 * 模型与动画走 GeckoLib（0.6.30 换成作者给的 bedrock 立方体资源 prism044，
 * client/FrostwolfGeoModel + FrostwolfGeoRenderer）。旧的 bbmodel 三角面自研渲染
 * （client/FrostwolfRenderer）没有 poly_mesh 烘焙能力，已停用留档。
 *
 * 战斗口径（用户已锁定）：
 * - 普攻对"非本模组生物"三下必死：第一二下各扣 1/3 最大生命，第三下直接收掉；
 *   连续命中超过 5 秒重新数
 * - 对"本模组生物 / 敌方玩家 / 敌方玩家的驯服宠物"：固定 200
 * - 自身 300 血、200 攻、64 跟随、跳跃 3 格（setMaxUpStep + 跳跃属性）
 * - 免疫冰伤 / 冷冻；咬到目标会给目标加冷冻值
 */
public class FrostwolfEntity extends TamableAnimal implements GeoEntity {

    /** 动画状态：0 = 自动（走/跑/idle），1 = 甩头（冰刃/龙卷），2 = 蹲伏（尾击） */
    public static final int ANIM_AUTO = 0;
    public static final int ANIM_FLICK = 1;
    public static final int ANIM_CROUCH = 2;

    // 资源包（虹光 044）里的动作名，已经去掉 animation.prism044. 前缀
    private static final RawAnimation A_IDLE = RawAnimation.begin().thenLoop("idle");
    private static final RawAnimation A_WALK = RawAnimation.begin().thenLoop("walk");
    private static final RawAnimation A_RUN = RawAnimation.begin().thenLoop("run");
    private static final RawAnimation A_FLY = RawAnimation.begin().thenLoop("fly");
    private static final RawAnimation A_CROUCH = RawAnimation.begin().thenLoop("crouch");
    private static final RawAnimation A_JUMP = RawAnimation.begin().thenPlay("jump");
    /** 甩头：冰刃出手 / 咬人，用带冰刃的那套完整出手（prism_attack 1.65s） */
    private static final RawAnimation A_FLICK = RawAnimation.begin().thenPlay("prism_attack");
    /** 冰封龙卷的整体演出 */
    private static final RawAnimation A_FROST = RawAnimation.begin().thenPlay("frost_wind");

    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

    private static final EntityDataAccessor<Integer> DATA_ANIM =
            SynchedEntityData.defineId(FrostwolfEntity.class, EntityDataSerializers.INT);

    /**
     * 合体态（收在玩家身上 / 停放）：同步给客户端，决定三件事——
     * 不画本体、不参与碰撞与人被推挤、嘴里常衔冰刃。不能再只看 isInvisible：
     * 隐身药水也会让 isInvisible 为真，会把碰撞和冰刃一起判错。
     */
    private static final EntityDataAccessor<Boolean> DATA_PARKED =
            SynchedEntityData.defineId(FrostwolfEntity.class, EntityDataSerializers.BOOLEAN);

    /**
     * 渲染倍率：只改"画多大"，不改碰撞箱、不改属性。
     * 究极态天降的那只临时巨狼设 2.6，正常狼是 1.0。
     */
    private static final EntityDataAccessor<Float> DATA_RENDER_SCALE =
            SynchedEntityData.defineId(FrostwolfEntity.class, EntityDataSerializers.FLOAT);

    /** 究极态天降用的临时巨狼：不绑定、不认主、不参与"没了就复活"的判定，落地演完就 discard */
    private static final EntityDataAccessor<Boolean> DATA_ULT =
            SynchedEntityData.defineId(FrostwolfEntity.class, EntityDataSerializers.BOOLEAN);

    /**
     * 俯冲倾角（度）：0 = 正常四脚着地；-85 = 头朝下、后腿与髋部朝上。
     * 只在天降巨狼落体期间改，落地回 0。
     */
    private static final EntityDataAccessor<Float> DATA_TILT =
            SynchedEntityData.defineId(FrostwolfEntity.class, EntityDataSerializers.FLOAT);

    /** 三击计数：目标身上记 jiuwei:wolf_hits（第几下）和 jiuwei:wolf_hits_at（最后一次的时间） */
    public static final String TAG_HITS = "jiuwei:wolf_hits";
    public static final String TAG_HITS_AT = "jiuwei:wolf_hits_at";
    private static final int HIT_RESET_TICKS = 100;
    private int animUntil;

    public FrostwolfEntity(EntityType<? extends FrostwolfEntity> type, Level level) {
        super(type, level);
        this.setMaxUpStep(1.05F);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 300.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.34D)
                .add(Attributes.ATTACK_DAMAGE, 200.0D)
                .add(Attributes.FOLLOW_RANGE, 64.0D)
                .add(Attributes.ARMOR, 4.0D)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.4D)
                .add(Attributes.JUMP_STRENGTH, 0.62D);
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.getEntityData().define(DATA_ANIM, ANIM_AUTO);
        this.getEntityData().define(DATA_PARKED, false);
        this.getEntityData().define(DATA_RENDER_SCALE, 1.0F);
        this.getEntityData().define(DATA_ULT, false);
        this.getEntityData().define(DATA_TILT, 0.0F);
    }

    /** 渲染倍率（1.0 = 正常；天降巨狼 2.6）。只影响画多大，不动碰撞与属性 */
    public float getRenderScale() {
        float s = this.getEntityData().get(DATA_RENDER_SCALE);
        return s <= 0.0F ? 1.0F : s;
    }

    public void setRenderScale(float scale) {
        this.getEntityData().set(DATA_RENDER_SCALE, scale <= 0.0F ? 1.0F : scale);
    }

    /** 究极态天降的临时巨狼 */
    public boolean isUltWolf() {
        return this.getEntityData().get(DATA_ULT);
    }

    public void setUltWolf(boolean ult) {
        this.getEntityData().set(DATA_ULT, ult);
    }

    /** 俯冲倾角（度，负数 = 头朝下）。只在天降巨狼落体期间非 0 */
    public float getTilt() {
        return this.getEntityData().get(DATA_TILT);
    }

    public void setTilt(float degrees) {
        this.getEntityData().set(DATA_TILT, degrees);
    }

    /** 合体态：收在玩家身上（不画、不撞人、嘴里衔刃） */
    public boolean isParked() {
        return this.getEntityData().get(DATA_PARKED);
    }

    public void setParked(boolean parked) {
        // 只切"停放"标记，不动 isInvisible：隐形是 park()/解除那边单独管的。
        // 合体态画在玩家身上的影子狼只认这个标记（要衔刃、要跟主人动作），但它不能被设成隐形，
        // 一设隐形 GeckoLib 就不画了 —— 表现就是"合体后什么都没有"。
        this.getEntityData().set(DATA_PARKED, parked);
        // 碰撞盒跟着缩放：合体态缩到几乎没有，玩家走位不会再被它顶（用户口径："屏蔽碰撞箱"）
        this.refreshDimensions();
    }

    /**
     * 合体态用的"零碰撞盒"。
     * <p>
     * 霜风狼实体是 0.9×1.2，玩家是 0.6×1.8：合体时两者位置完全重合，狼的盒比玩家宽，
     * 原版 {@code Entity.pushEntities} 每 tick 都会拿这两个盒做重叠判定互相顶 —— 这就是
     * "合体后角色还在自己移动"的根源。isPushable / canBeCollidedWith / noPhysics 都只是
     * 让"别人推它"失效，挡不住它推玩家，所以这里直接把盒缩到 0.02，从尺寸上消除重叠。
     */
    private static final EntityDimensions PARKED_DIMENSIONS =
            EntityDimensions.scalable(0.02F, 0.02F);

    @Override
    public EntityDimensions getDimensions(net.minecraft.world.entity.Pose pose) {
        boolean parked;
        try {
            parked = this.getEntityData().get(DATA_PARKED);
        } catch (RuntimeException notDefinedYet) {
            // 实体构造阶段 refreshDimensions() 会先调到这里，那时 DATA_PARKED 还没 define
            parked = false;
        }
        return parked ? PARKED_DIMENSIONS : super.getDimensions(pose);
    }

    /**
     * 合体态玩家和狼在同一个位置：狼要是还能被推挤，玩家会莫名被顶开、卡在半空，
     * 表现就是"碰撞没关"。停放时三件一起关：不参与推挤、不可被碰撞、准星也选不中隐形本体。
     */
    @Override
    public boolean isPushable() {
        if (this.isParked()) {
            return false;
        }
        // 0.6.48：背上坐着人时整体不参与推挤。
        // 宠物态狼是 0.9×1.2、玩家是 0.6×1.8，座位在 1.02 时两个盒子整段重叠，
        // 原版 pushEntities 每 tick 互相顶一遍 —— 表现就是"骑着不动，人和狼一起慢慢漂"。
        // 合体态早有 EntityPushMixin + 零碰撞盒，宠物态骑乘这条路一直漏着。
        if (!this.getPassengers().isEmpty()) {
            return false;
        }
        return super.isPushable();
    }

    @Override
    public boolean canBeCollidedWith() {
        return !this.isParked();
    }

    @Override
    public boolean isPickable() {
        // 合体态也要能被准星选中：骑乘入口走的就是 mobInteract，选不中就永远骑不上。
        // 隐形本体不渲染，选中只是"能右键"，和九尾那套口径一致。
        return true;
    }

    // ------------------------------------------------------------ 骑乘（右键上背）

    /** 被掀下来后"暂时别上来"的截止时间（gameTime），挂在狼身上，谁来点都不行 */
    public static final String TAG_KICKED_UNTIL = "jiuwei:wolf_kick_until";
    /** 被踢下车的玩家自己也记一份，防止换一只狼继续骑 */
    public static final String TAG_RIDE_BAN_UNTIL = "jiuwei:ride_ban_until";
    /** 打己方单位被掀下来的惩罚时长：30 秒 */
    public static final int KICK_COOLDOWN_TICKS = 600;
    /** 惩罚伤害：自身生命上限的 35% */
    public static final float KICK_DAMAGE_FRACTION = 0.35F;

    /** 只有一个人能坐 */
    @Override
    protected boolean canAddPassenger(Entity passenger) {
        return this.getPassengers().isEmpty();
    }

    /**
     * 骑手坐哪。
     * <p>
     * 宠物态（0.6.47 用户截图修正）：原来 x/z 直接等于狼的原点、高度 1.2*0.62=0.744，
     * 人正好落在狼的肩颈上，狼头和耳朵从玩家小腿、腰里穿出来（截图"骑脖子里"）。
     * 现在两处一起改：高度抬到 1.2*0.85=1.02（与狼头齐平以上），
     * 再沿狼的朝向后挪 0.35 格，坐到背脊中后段，狼头整个在前面空出来。
     * <p>
     * 合体态这只狼被缩到 0.02、隐形贴在主人身上，乘客按"主人身位"抬到腰以上，
     * 不做前后偏移（狼和主人同点，挪了就对不上主人）。
     */
    @Override
    public void positionRider(Entity passenger, Entity.MoveFunction callback) {
        if (!this.hasPassenger(passenger)) {
            return;
        }
        if (this.isParked()) {
            callback.accept(passenger, this.getX(), this.getY() + 0.95D, this.getZ());
            return;
        }
        double lift = this.getBbHeight() * 0.85D;
        double back = 0.35D;
        double yaw = Math.toRadians(this.getYRot());
        // MC 朝向：yaw=0 面向 +Z；前向量 = (-sin, 0, cos)，"向后"取反
        double fx = -Math.sin(yaw);
        double fz = Math.cos(yaw);
        callback.accept(passenger,
                this.getX() - fx * back,
                this.getY() + lift,
                this.getZ() - fz * back);
    }

    /** 掀下所有乘客并锁定一段时间不能再骑 */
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
     * 右键上背。
     * <p>
     * 宠物态不设权限：主人、队友、外人、敌方玩家都能骑 —— 骑乘本身不是敌我问题。
     * 合体态例外：合体时骑的是主人身上那只隐形狼，只给本队的人骑；外人右键静默无反应，
     * 本队队友可以留在背上（合体发生的瞬间，背上的外人会被自动请下，无惩罚）。
     * 主人自己不给骑（他就在狼里）。
     * 已经有人在背上、或还在禁骑冷却里：静默无反应，不弹提示。
     */
    @Override
    public net.minecraft.world.InteractionResult mobInteract(Player player,
            net.minecraft.world.InteractionHand hand) {
        boolean client = this.level().isClientSide;
        ServerPlayer owner = this.ownerPlayer();
        // 主人自己正处于合体态：他右键的是自己身上那只狼，不给骑
        boolean ownerLinked = owner != null && owner == player
                && com.ziyete.jiuwei.link.FrostwolfLink.isLinked(owner);
        if (this.isParked() && owner == null) {
            return net.minecraft.world.InteractionResult.PASS;
        }
        if (ownerLinked || !this.isAlive()) {
            return net.minecraft.world.InteractionResult.PASS;
        }
        if (!this.getPassengers().isEmpty()) {
            // 背上有人：没反应，不提示
            return client ? net.minecraft.world.InteractionResult.SUCCESS
                    : net.minecraft.world.InteractionResult.CONSUME;
        }
        long now = this.level().getGameTime();
        if (now < this.getPersistentData().getLong(TAG_KICKED_UNTIL)
                || now < player.getPersistentData().getLong(TAG_RIDE_BAN_UNTIL)) {
            return client ? net.minecraft.world.InteractionResult.SUCCESS
                    : net.minecraft.world.InteractionResult.CONSUME;
        }
        if (owner == null) {
            return super.mobInteract(player, hand);
        }
        if (player instanceof ServerPlayer sp && Downed.isDowned(sp)) {
            // 倒地的人爬不上来
            return net.minecraft.world.InteractionResult.PASS;
        }
        // 合体态：只有本队的人能骑那只隐形狼，外人右键静默无反应
        if (this.isParked()
                && (!(player instanceof ServerPlayer sp) || !com.ziyete.jiuwei.dialogue.QuestTeam.sameTeam(sp, owner))) {
            return client ? net.minecraft.world.InteractionResult.SUCCESS
                    : net.minecraft.world.InteractionResult.CONSUME;
        }
        if (client) {
            return net.minecraft.world.InteractionResult.SUCCESS;
        }
        if (player.startRiding(this, true)) {
            this.getNavigation().stop();
            return net.minecraft.world.InteractionResult.CONSUME;
        }
        return net.minecraft.world.InteractionResult.PASS;
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        // 主人倒地：先走位到身边（16 格内有怪就不走，让下面的追击先解决）
        this.goalSelector.addGoal(1, new RescueOwnerGoal(this));
        this.goalSelector.addGoal(2, new MeleeAttackGoal(this, 1.35D, true));
        this.goalSelector.addGoal(3, new FollowOwnerGoal(this, 1.3D, 8.0F, 3.0F, false));
        this.goalSelector.addGoal(4, new WaterAvoidingRandomStrollGoal(this, 1.0D));
        this.goalSelector.addGoal(5, new LookAtPlayerGoal(this, Player.class, 12.0F));
        this.goalSelector.addGoal(6, new RandomLookAroundGoal(this));
        this.targetSelector.addGoal(1, new OwnerHurtByTargetGoal(this));
        this.targetSelector.addGoal(2, new OwnerHurtTargetGoal(this));
        this.targetSelector.addGoal(3, new HurtByTargetGoal(this));
        this.targetSelector.addGoal(4, new net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal<>(
                this, net.minecraft.world.entity.monster.Monster.class, true));
    }

    // ------------------------------------------------------------ 动画状态

    public int getAnimState() {
        if (this.animUntil > this.tickCount) {
            return this.getEntityData().get(DATA_ANIM);
        }
        return ANIM_AUTO;
    }

    /** 播一次动作动画（服务端调用，客户端按状态切 keyframe） */
    public void setAnimState(int state, int ticks) {
        this.getEntityData().set(DATA_ANIM, state);
        this.animUntil = this.tickCount + ticks;
    }

    /**
     * 冰刃（prism 骨骼）是"六尾衔刃"的招牌形象，宠物态和合体态都常驻衔在嘴里
     * （0.6.32 用户要求：非链接时候嘴巴也要有那个武器）。
     * 出手时靠 prism_attack 动画让刀甩出去再飞回，刀本体不靠隐藏切换。
     */
    public boolean isBladeOut() {
        return true;
    }

    // ------------------------------------------------------------ GeckoLib 控制器

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.geoCache;
    }

    @Override
    public void registerControllers(software.bernie.geckolib.core.animation.AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "main", 3, this::mainAnim));
    }

    /**
     * 动作优先级：甩头（冰刃 / 龙卷起手）> 蹲伏 > 空中跳 > 走 / 跑 > 待机。
     * 甩头和蹲伏是"播一次 / 持续到状态结束"，其余按速度挑循环动画。
     */
    private PlayState mainAnim(AnimationState<FrostwolfEntity> state) {
        int anim = this.getAnimState();
        if (anim == ANIM_FLICK) {
            // 龙卷用 frost_wind 的整套演出，其它（冰刃出手）只甩一下头
            boolean tornado = this.getPersistentData().getLong("jiuwei:wolf_tornado_until") > this.level().getGameTime();
            state.setControllerSpeed(1.0F);
            return state.setAndContinue(tornado ? A_FROST : A_FLICK);
        }
        if (anim == ANIM_CROUCH) {
            return state.setAndContinue(A_CROUCH);
        }
        if (this.isParked()) {
            // 合体态：狼本体被拴在玩家身上、自己不走也不跳，只看自己速度永远是待机
            // （这就是"链接合体后没有动作"）。所以动作整条改成跟主人走；
            // 合体态画在玩家身上的是影子狼（没有 owner、由形态渲染器按主人速度喂 delta），
            // 拿不到 owner 就退回来按自己的速度分档，两条路都能出 walk / run。
            Entity owner = this.getOwner();
            double speed;
            boolean sprint;
            double dy = 0.0D;
            if (owner != null) {
                speed = owner.getDeltaMovement().horizontalDistanceSqr();
                sprint = owner.isSprinting();
                dy = owner.getDeltaMovement().y;
            } else {
                speed = this.getDeltaMovement().horizontalDistanceSqr();
                sprint = speed > 0.02D || this.isSprinting();
                dy = this.getDeltaMovement().y;
            }
            if (owner != null && !owner.onGround() && dy > 0.08D) {
                return state.setAndContinue(A_JUMP);
            }
            if (speed > 0.0035D) {
                return state.setAndContinue(sprint ? A_RUN : A_WALK);
            }
            return state.setAndContinue(A_IDLE);
        }
        if (!this.onGround() && this.getDeltaMovement().y > 0.12D) {
            return state.setAndContinue(A_JUMP);
        }
        double speed = this.getDeltaMovement().horizontalDistanceSqr();
        if (speed > 0.045D || state.isMoving()) {
            return state.setAndContinue(this.isSprinting() ? A_RUN : A_WALK);
        }
        return state.setAndContinue(A_IDLE);
    }

    // ------------------------------------------------------------ 互相绑定

    /** 认主（召唤 / 驯服入口都走这里） */
    public void tameTo(Player owner, boolean silent) {
        this.setTame(true);
        this.setOwnerUUID(owner.getUUID());
        this.setPersistenceRequired();
        if (!silent && owner.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.SNOWFLAKE, this.getX(), this.getY() + 1.0D, this.getZ(),
                    40, 0.5D, 0.6D, 0.5D, 0.06D);
            level.playSound(null, this.blockPosition(), SoundEvents.WOLF_HOWL,
                    SoundSource.NEUTRAL, 1.0F, 1.0F);
        }
    }

    /** 主人（用于伤害分档与友军判定） */
    @Nullable
    public ServerPlayer ownerPlayer() {
        Entity owner = this.getOwner();
        return owner instanceof ServerPlayer sp ? sp : null;
    }

    /**
     * 目标兜底（0.6.54）：除了"友好判定里认的敌人"和"主人刚刚亲手打过的那一只"，
     * 别的目标一律不接 —— 免得某条目标逻辑绕过 isFriendly，把牛羊猪、村民塞进来。
     */
    @Override
    public void setTarget(@Nullable LivingEntity target) {
        if (target != null && !canFightTarget(target)) {
            return;
        }
        super.setTarget(target);
    }

    private boolean canFightTarget(LivingEntity target) {
        ServerPlayer owner = ownerPlayer();
        if (owner == null) {
            return true;
        }
        // 主人亲手打了它（打羊取毛、打牛取肉）→ 跟着咬，保留"主人打谁我打谁"
        if (owner.getLastHurtMob() == target) {
            return true;
        }
        return !com.ziyete.jiuwei.skill.FrostwolfSkills.isFriendly(owner, target);
    }

    // ------------------------------------------------------------ 护主（0.6.59）

    /** 护主时效：主人挨打后 10 秒内有效 */
    private static final int DEFEND_WINDOW = 200;
    /** 护主范围：按"攻击者离主人多近"算，超出就放弃 */
    private static final double DEFEND_RANGE = 32.0D;

    /**
     * 主人被谁打了就咬谁。
     *
     * <p>不依赖原版 goal：原版 {@code OwnerHurtByTargetGoal} 的 {@code shouldAttackEntity}
     * 里写死了"目标是玩家 &amp;&amp; 主人也是玩家 → 不还手"，所以敌方玩家打主人时狼永远不动；
     * 敌方伙伴（九尾/霜风狼）打的场合，原版那条链也常被友伤判定拦掉。
     *
     * <p>限制：只接"敌人"（{@code isFriendly} 为假，PVP 关时连敌方玩家也打不了）；
     * 攻击者必须在主人 32 格内；只在自己没目标时接管；已经追着玩家打的，一旦超出 32 格立刻放弃。
     */
    private void checkOwnerDefend() {
        ServerPlayer owner = this.ownerPlayer();
        if (owner == null || !owner.isAlive() || owner.level() != this.level()) {
            return;
        }
        LivingEntity current = this.getTarget();
        if (current != null && current.isAlive()) {
            // 已经在咬了：玩家目标跑出 32 格就收手，绝不追着满地图跑
            if (current instanceof net.minecraft.world.entity.player.Player
                    && current.distanceToSqr(owner) > DEFEND_RANGE * DEFEND_RANGE) {
                this.setTarget(null);
            }
            return;
        }
        LivingEntity attacker = owner.getLastHurtByMob();
        if (attacker == null || attacker == this || attacker == owner) {
            return;
        }
        if (!attacker.isAlive() || attacker.level() != this.level()) {
            return;
        }
        if (owner.tickCount - owner.getLastHurtByMobTimestamp() > DEFEND_WINDOW) {
            return;
        }
        if (attacker.distanceToSqr(owner) > DEFEND_RANGE * DEFEND_RANGE) {
            return;
        }
        if (com.ziyete.jiuwei.skill.FrostwolfSkills.isFriendly(owner, attacker)) {
            return;
        }
        this.setTarget(attacker);
    }

    // ------------------------------------------------------------ 普攻（三击必死 / 固定 200）

    @Override
    public boolean doHurtTarget(Entity target) {
        if (!(target instanceof LivingEntity living)) {
            return false;
        }
        ServerPlayer owner = ownerPlayer();
        Level level = this.level();
        DamageSource src = level.damageSources().mobAttack(this);
        boolean modOwned = (owner != null && owner.getUUID().equals(
                living instanceof OwnableEntity o ? o.getOwnerUUID() : null));
        // 友军不打
        if (owner != null && com.ziyete.jiuwei.skill.FrostwolfSkills.isFriendly(owner, living)) {
            return false;
        }
        float damage;
        boolean kill = false;
        boolean specialTarget = living instanceof JiuweiFoxEntity
                || living instanceof FrostwolfEntity
                || living instanceof ServerPlayer
                || (living instanceof OwnableEntity ownable && ownable.getOwnerUUID() != null && !modOwned);
        if (specialTarget) {
            // 本模组生物 / 玩家 / 敌方玩家的驯服宠物：固定 200，不走三下必死
            damage = 200.0F;
        } else {
            CompoundTag data = living.getPersistentData();
            long now = level.getGameTime();
            long last = data.getLong(TAG_HITS_AT);
            int hits = (now - last > HIT_RESET_TICKS) ? 0 : data.getInt(TAG_HITS);
            hits++;
            if (hits >= 3) {
                kill = true;
                damage = living.getMaxHealth() * 3.0F + 10.0F;
                data.remove(TAG_HITS);
                data.remove(TAG_HITS_AT);
            } else {
                damage = living.getMaxHealth() / 3.0F + 0.5F;
                data.putInt(TAG_HITS, hits);
                data.putLong(TAG_HITS_AT, now);
            }
        }
        boolean hurt;
        if (kill) {
            TrueDamage.erase(living, src);
            hurt = true;
        } else if (living instanceof ServerPlayer other) {
            float left = com.ziyete.jiuwei.link.ArmorPlates.absorb(other, damage);
            hurt = left <= 0.5F || other.hurt(src, left);
        } else {
            hurt = living.hurt(src, damage);
            if (!hurt) {
                TrueDamage.hit(living, damage, src);
            }
        }
        // 冰系：咬谁就给谁加冷冻值
        living.setTicksFrozen(Math.min(300, living.getTicksFrozen() + 60));
        if (level instanceof ServerLevel serverLevel) {
            serverLevel.sendParticles(ParticleTypes.SNOWFLAKE,
                    living.getX(), living.getY() + living.getBbHeight() * 0.6D, living.getZ(),
                    10, 0.3D, 0.3D, 0.3D, 0.05D);
            serverLevel.playSound(null, living.blockPosition(), SoundEvents.PLAYER_ATTACK_SWEEP,
                    SoundSource.NEUTRAL, 0.8F, 1.3F);
        }
        this.setAnimState(ANIM_FLICK, 20);
        // 咬死了就说一句（击杀台词走字幕条，跟合体/分离同一套）
        if (hurt && !living.isAlive() && owner != null) {
            com.ziyete.jiuwei.link.WolfLines.say(owner, com.ziyete.jiuwei.link.WolfLines.KILL);
        }
        return hurt;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        // 免疫冰伤与冷冻
        if (source.is(DamageTypes.FREEZE) || source.is(DamageTypes.IN_FIRE) && this.isInPowderSnow) {
            return false;
        }
        boolean hurt = super.hurt(source, amount);
        if (hurt && source.getEntity() instanceof ServerPlayer attacker && !this.level().isClientSide) {
            // 被咬的一方加冷冻值（"受到攻击增加冰冻值"给攻击者）
            attacker.setTicksFrozen(Math.min(300, attacker.getTicksFrozen() + 40));
        }
        // 被打就还手（狼群也会跟着咬）
        if (hurt && source.getEntity() instanceof LivingEntity living && this.getTarget() == null
                && !(living instanceof ServerPlayer p && p.getUUID().equals(this.getOwnerUUID()))) {
            this.setTarget(living);
        }
        if (hurt) {
            ServerPlayer owner = ownerPlayer();
            if (owner != null && this.level() instanceof ServerLevel level) {
                for (var wolf : FrostwolfLink.pack(level, owner)) {
                    if (wolf.getTarget() == null && source.getEntity() instanceof LivingEntity living) {
                        wolf.setTarget(living);
                    }
                }
            }
        }
        return hurt;
    }

    /** 宠物态自主甩冰刃的冷却（tick）：> 0 表示还没好 */
    private int bladeCd = 0;
    /** 自主甩刃间隔：8 秒一次，跟玩家按 Q 的冷却口径一致 */
    public static final int WOLF_BLADE_CD = 160;

    @Override
    public void tick() {
        super.tick();
        if (this.level().isClientSide) {
            return;
        }
        // 合体态狼收在玩家身上，技能由玩家按键驱动，这里不自主出手
        if (this.isParked()) {
            return;
        }
        // 冰霜行者（宠物态）：自己在水面/河边走时也把水面冻成霜冰
        // 0.6.61：去掉"必须正在移动"的条件 —— 狼站在水面上一动不动时
        // deltaMovement 约等于 0，原来那条把"站着也结冰"整段挡掉了
        if (this.tickCount % 5 == 0 && this.level() instanceof ServerLevel frostLevel) {
            com.ziyete.jiuwei.link.FrostwolfLink.frostWalkAround(frostLevel, this.blockPosition(), 2);
        }
        // 护主（0.6.59）：主人被敌方玩家 / 敌方伙伴打 → 自己顶上去。
        // 原版 OwnerHurtByTargetGoal 在"玩家打玩家"这一档被原版规则写死成"宠物不咬人"，
        // 所以敌方玩家或其伙伴打主人时，狼以前完全没反应。
        if (this.tickCount % 10 == 0) {
            this.checkOwnerDefend();
        }
        // 狼自己也要能跳 3 格（宠物态跟着自己跑、翻台子）：3 级跳跃提升 = 0.42+0.4 = 0.82，
        // 约 4.2 格；每 40 tick 续一次，不显示粒子与图标
        if (this.tickCount % 40 == 0) {
            this.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                    net.minecraft.world.effect.MobEffects.JUMP, 300, 3, true, false, false));
        }
        if (this.bladeCd > 0) {
            this.bladeCd--;
            return;
        }
        if (this.tickCount < 40) {
            return;
        }
        ServerPlayer owner = this.ownerPlayer();
        if (owner == null) {
            return;
        }
        LivingEntity target = this.pickBladeTarget(owner);
        if (target == null) {
            return;
        }
        if (com.ziyete.jiuwei.skill.FrostwolfSkills.wolfBlade(owner, this, target)) {
            this.bladeCd = WOLF_BLADE_CD;
            this.setAnimState(ANIM_FLICK, 25);
        }
    }

    /**
     * 宠物态"自己看着办"要甩谁：优先自己盯的目标 / 主人刚打过的，其次扫一圈最近的敌对生物。
     * 4 格内先咬、BLADE_RANGE 外够不着、没视线都不甩。
     */
    @Nullable
    private LivingEntity pickBladeTarget(ServerPlayer owner) {
        LivingEntity target = this.getTarget();
        if (target == null) {
            target = owner.getLastHurtMob();
        }
        if ((target == null || !target.isAlive()) && this.level() instanceof ServerLevel level) {
            double best = Double.MAX_VALUE;
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class,
                    this.getBoundingBox().inflate(com.ziyete.jiuwei.skill.FrostwolfSkills.BLADE_RANGE),
                    e -> e.isAlive() && e != this && e != owner
                            && !com.ziyete.jiuwei.skill.FrostwolfSkills.isFriendly(owner, e))) {
                double d = e.distanceToSqr(this);
                if (d < best) {
                    best = d;
                    target = e;
                }
            }
        }
        if (target == null || !target.isAlive()) {
            return null;
        }
        double dist = Math.sqrt(target.distanceToSqr(this));
        // 只有真贴到嘴前（2.2 格内）才改为直接咬；其余距离冷却一到就甩冰刃
        // （0.6.41 从 1.6 放宽到 2.2：原来 1.6 以内一律改成咬，玩家看到的就是"冷却好了也不甩"）
        if (dist < 2.2D || dist > com.ziyete.jiuwei.skill.FrostwolfSkills.BLADE_RANGE) {
            return null;
        }
        if (!this.hasLineOfSight(target)) {
            return null;
        }
        return target;
    }

    /**
     * 停放（合体态）时不要推任何人：狼的碰撞盒正压在玩家身上，
     * 它每 tick 推一下玩家，走位就会"发飘 / 被顶开"（0.6.32 用户报的移动碰撞异常）。
     */
    @Override
    public void push(Entity entity) {
        if (this.isParked()) {
            return;
        }
        // 宠物态也别把主人顶走：狼贴着主人走的时候同样每 tick 推人，走位会发飘
        if (entity != null && entity == this.getOwner()) {
            return;
        }
        super.push(entity);
    }

    @Override
    public boolean canFreeze() {
        return false;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("AnimUntil", this.animUntil);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        this.animUntil = tag.getInt("AnimUntil");
    }

    @Override
    public boolean isFood(ItemStack stack) {
        return false;
    }

    @Nullable
    @Override
    public AgeableMob getBreedOffspring(ServerLevel level, AgeableMob other) {
        return null;
    }

    public static boolean checkSpawnRules(EntityType<FrostwolfEntity> type, ServerLevelAccessor level,
                                          MobSpawnType spawnType, BlockPos pos, RandomSource random) {
        return false;
    }

    // ------------------------------------------------------------ 救援走位

    /** 主人倒地且身边没有敌人时才过去扶（16 格内还有怪就先交给追击） */
    static class RescueOwnerGoal extends Goal {
        private final FrostwolfEntity wolf;
        private int stuck;

        RescueOwnerGoal(FrostwolfEntity wolf) {
            this.wolf = wolf;
            this.setFlags(EnumSet.of(Flag.MOVE));
        }

        @Override
        public boolean canUse() {
            ServerPlayer owner = wolf.ownerPlayer();
            if (owner == null || !Downed.isDowned(owner)) {
                return false;
            }
            if (wolf.distanceTo(owner) < 2.6D) {
                return false;
            }
            // 自己手上还有活目标（没打死）→ 先打完；打死了就立刻回身扶人，
            // 不再看周围还剩多少怪（那些怪它不去管，救人优先，否则永远等不到"清空"）
            LivingEntity target = wolf.getTarget();
            return target == null || !target.isAlive();
        }

        @Override
        public void start() {
            this.stuck = 0;
        }

        @Override
        public void tick() {
            ServerPlayer owner = wolf.ownerPlayer();
            if (owner == null) {
                return;
            }
            wolf.getNavigation().moveTo(owner, 1.35D);
            if (wolf.distanceTo(owner) < 3.0D) {
                // 到主人身边开始守着：说一句 SAVE（WolfLines 内部有间隔，不会缠着喊）
                com.ziyete.jiuwei.link.WolfLines.say(owner, com.ziyete.jiuwei.link.WolfLines.SAVE);
            }
            if (wolf.getNavigation().isDone()) {
                stuck++;
                if (stuck > 40 && wolf.distanceTo(owner) > 3.0D) {
                    // 卡住了（地形挡路）：直接挪过去，别让玩家干等
                    wolf.moveTo(owner.getX(), owner.getY(), owner.getZ(), wolf.getYRot(), wolf.getXRot());
                }
            } else {
                stuck = 0;
            }
        }

        @Override
        public boolean canContinueToUse() {
            ServerPlayer owner = wolf.ownerPlayer();
            return owner != null && Downed.isDowned(owner);
        }
    }
}
