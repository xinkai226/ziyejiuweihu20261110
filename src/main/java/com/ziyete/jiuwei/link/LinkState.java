package com.ziyete.jiuwei.link;

import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

import java.util.List;
import java.util.UUID;

/**
 * 玩家与九尾的"链接"状态。
 *
 * 规则（按需求）：
 * - 只有链接（变身）状态下才是 30 颗心（60 HP），解除链接回到原版 20 HP
 * - 链接状态下可飞行
 * - 解除链接后撤销所有增益，不接管玩家模型（与 YSM 共存不冲突）
 */
public final class LinkState {

    /** 链接标记（玩家 NBT，跨死亡/重登保留） */
    public static final String TAG_LINKED = "jiuwei:linked";
    /** 复活锚点 */
    public static final String TAG_REVIVE_X = "jiuwei:revive_x";
    public static final String TAG_REVIVE_Y = "jiuwei:revive_y";
    public static final String TAG_REVIVE_Z = "jiuwei:revive_z";
    public static final String TAG_REVIVE_DIM = "jiuwei:revive_dim";
    /** 吟唱剩余 tick */
    public static final String TAG_CHANT = "jiuwei:chant";
    /** 当前冰弹属性 0..4 */
    public static final String TAG_ELEMENT = "jiuwei:element";
    /** 技能配装掩码（最多 3 个） */
    public static final String TAG_LOADOUT = "jiuwei:loadout";
    /** 链接前的生命值：取消链接时原样还原，不按“满血/上限”重置 */
    public static final String TAG_PRE_HEALTH = "jiuwei:pre_health";

    public static final int BIT_SMITE = 1;
    public static final int BIT_ICE = 2;
    public static final int BIT_WEATHER = 8;
    public static final int BIT_CHANT = 16;
    /** 默认：天罚 / 冰弹 / 吟唱复活 */
    public static final int DEFAULT_LOADOUT = BIT_SMITE | BIT_ICE | BIT_CHANT;

    /** 补给 / 开面板的交互距离：4 格内，远了不给（和客户端保持一致） */
    public static final double INTERACT_RANGE = 4.0D;

    private static final UUID HP_UUID = UUID.fromString("7c1f0a44-1a5b-4c3f-9b40-2f7d9c6f0a11");
    private static final UUID ATK_UUID = UUID.fromString("3b5d9e21-8c47-4a90-b0e6-51c2a7f4d923");
    private static final UUID SPD_UUID = UUID.fromString("9a2e4c31-6b7d-4f18-8c25-3e94b0a5d771");
    /** 移动速度 +40%（速度 II） */
    private static final double SPD_AMOUNT = 0.40D;
    /** 链接形态额外生命：+350 = 基础 100 点 + 350 = 450 点（225 颗心） */
    private static final double LINK_HEALTH_BONUS = 350.0D;
    /** 链接态固定血量（不吃生命上限铭刻的 +50%） */
    public static final double LINK_HEALTH = 450.0D;

    private LinkState() {}

    public static boolean isLinked(ServerPlayer player) {
        return player.getPersistentData().getBoolean(TAG_LINKED);
    }

    /**
     * 按 UUID 在"整个服务端"里判断链接状态，不受维度限制。
     *
     * 为什么要这个：{@code Mob#getOwner()} 是从当前 level 里按 UUID 找玩家，
     * 主人一换维度（下界/末地）立刻返回 null。九尾的免伤判定如果直接用它，
     * 就会在跨维度那一瞬从"已链接、能挨打"翻成"未链接、全无敌"。
     * 玩家 NBT 是全局的，从 PlayerList 按 UUID 取到的永远是同一个玩家，
     * 只有真正下线才取不到。
     */
    public static boolean isLinkedGlobally(net.minecraft.server.MinecraftServer server, UUID playerId) {
        if (server == null || playerId == null) {
            return false;
        }
        ServerPlayer player = server.getPlayerList().getPlayer(playerId);
        return player != null && isLinked(player);
    }

    public static JiuweiFoxEntity findFox(ServerPlayer player) {
        // 优先用唯一绑定的那只
        JiuweiFoxEntity bound = FoxBinding.getBound(player);
        if (bound != null) {
            return bound;
        }
        if (!(player.level() instanceof ServerLevel serverLevel)) {
            return null;
        }
        List<JiuweiFoxEntity> foxes = serverLevel.getEntitiesOfClass(JiuweiFoxEntity.class,
                player.getBoundingBox().inflate(64.0D),
                fox -> fox.isAlive() && fox.isTame() && fox.isOwnedBy(player));
        if (foxes.isEmpty()) {
            return null;
        }
        JiuweiFoxEntity fox = foxes.get(0);
        // 老存档没有绑定记录时，顺手补登记
        FoxBinding.bind(player, fox);
        return fox;
    }

    /** 找绑定的九尾：先按 UUID 全局找（不受 512 格距离限制），找不到再退回附近搜索 */
    public static JiuweiFoxEntity findBoundAnywhere(ServerPlayer player) {
        JiuweiFoxEntity anywhere = FoxBinding.findAnywhere(player);
        if (anywhere != null) {
            return anywhere;
        }
        return FoxBinding.getBound(player);
    }

    /**
     * 0.4.132：合体期间把本体彻底收进玩家身上。
     * 以前是隐身后塞到脚边 1.2 格，隐形实体照样参与原版推挤，玩家会感觉
     * "身边有个看不见的东西卡着"（窄洞里、贴墙时最明显）。
     * 现在：贴玩家坐标、关掉方块碰撞（noPhysics），再配合实体侧 isPushable=false，
     * 既看得见看不见的问题一起解决，也不会再把玩家顶开。
     */
    private static void parkWithPlayer(JiuweiFoxEntity fox, ServerPlayer player) {
        // 0.4.155：如果玩家还骑在这只九尾身上（骑乘功能留下的乘客关系），先下车。
        // 不然每 40 tick 把载具 moveTo(玩家坐标)，玩家又被载具拽回去，表现就是"没按任何键却一直在移动"。
        if (player.getVehicle() == fox || fox.hasPassenger(player)) {
            player.stopRiding();
        }
        // 合体瞬间：背上的外人不能跟着进合体 —— 只请下，不掉血、不锁冷却、不算惩罚；
        // 本队队友留在背上（九尾合体态不再给外人新骑上来，见 JiuweiFoxEntity#mobInteract）。
        if (!fox.getPassengers().isEmpty()) {
            for (net.minecraft.world.entity.Entity passenger
                    : new java.util.ArrayList<>(fox.getPassengers())) {
                if (passenger instanceof ServerPlayer rider) {
                    if (!com.ziyete.jiuwei.dialogue.QuestTeam.sameTeam(rider, player)) {
                        rider.stopRiding();
                        rider.displayClientMessage(Component.literal("合体了 —— 从背上下来吧。")
                                .withStyle(ChatFormatting.GRAY), true);
                    }
                } else {
                    passenger.stopRiding();
                }
            }
        }
        fox.setInvisible(true);
        fox.setNoAi(true);
        fox.noPhysics = true;
        fox.setDeltaMovement(0.0D, 0.0D, 0.0D);
        fox.moveTo(player.getX(), player.getY(), player.getZ(), player.getYRot(), fox.getXRot());
    }

    /** 合体期间把本体拴在玩家身上（每 40 tick 一次），防止飞远或区块卸载后取消链接找不回来 */
    public static void tetherBoundFox(ServerPlayer player) {
        JiuweiFoxEntity fox = findBoundAnywhere(player);
        if (fox == null || !fox.isAlive()) {
            return;
        }
        parkWithPlayer(fox, player);
    }

    /**
     * 切换链接状态。成功返回 true。
     */
    public static boolean toggle(ServerPlayer player) {
        if (isLinked(player)) {
            setLinked(player, false);
            return false;
        }
        JiuweiFoxEntity fox = findFox(player);
        if (fox == null) {
            // 0.6.5：按 J 连不上最常见的原因是"本体就在附近但没进当前维度的实体表"
            // （跨维度搬运、区块没加载、刚被重建）。这里先全维度按 UUID 找一遍，
            // 找到了就拉回来再连；找不到才按快照在脚边补一只，别让 J 直接失效。
            fox = findBoundAnywhere(player);
        }
        if (fox == null) {
            com.ziyete.jiuwei.link.FoxRevive.respawnAt(player);
            fox = findFox(player);
            if (fox == null) {
                fox = findBoundAnywhere(player);
            }
        }
        if (fox == null) {
            player.displayClientMessage(Component.literal("附近没有属于你的九尾，无法建立链接")
                    .withStyle(ChatFormatting.RED), true);
            return false;
        }
        if (fox.level() != player.level()) {
            // 在别的维度：先搬过来，再按"身边那只"重新找一次
            com.ziyete.jiuwei.link.FoxFollow.pull(player, false);
            fox = findFox(player);
            if (fox == null) {
                fox = findBoundAnywhere(player);
            }
            if (fox == null) {
                player.displayClientMessage(Component.literal("九尾搬过来失败，稍后再按一次 J")
                        .withStyle(ChatFormatting.RED), true);
                return false;
            }
        }
        setLinked(player, true);
        return true;
    }

    /**
     * 0.6.65：挡刀专用解合。
     * 完整走一遍解合（上限回 100/150、放出本体、收飞行、推 UI），
     * 但血量不还原"链接前"的值 —— 直接回满到常态上限；
     * 也不在解合当帧补回本体（伙伴刚倒下，补回来就没灰头像和读秒了）。
     */
    private static boolean sacrificeDetach = false;

    public static void detachForSacrifice(ServerPlayer player) {
        sacrificeDetach = true;
        try {
            setLinked(player, false);
        } finally {
            sacrificeDetach = false;
        }
    }

    public static void setLinked(ServerPlayer player, boolean linked) {
        CompoundTag data = player.getPersistentData();
        boolean wasLinked = data.getBoolean(TAG_LINKED);
        // 建立链接的瞬间记下链接前的生命值，解除时原样还原
        if (linked && !wasLinked) {
            data.putFloat(TAG_PRE_HEALTH, player.getHealth());
        }
        data.putBoolean(TAG_LINKED, linked);

        AttributeInstance hp = player.getAttribute(Attributes.MAX_HEALTH);
        AttributeInstance atk = player.getAttribute(Attributes.ATTACK_DAMAGE);
        AttributeInstance spd = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (hp != null) {
            hp.removeModifier(HP_UUID);
        }
        if (atk != null) {
            atk.removeModifier(ATK_UUID);
        }
        if (spd != null) {
            spd.removeModifier(SPD_UUID);
        }
        // 生命上限铭刻的 +50% 在链接态摘掉：链接血池固定 450，不叠
        if (hp != null) {
            hp.removeModifier(com.ziyete.jiuwei.link.ArmorPlates.MAX_HEALTH_UUID);
        }

        if (linked) {
            if (hp != null) {
                hp.addPermanentModifier(new AttributeModifier(HP_UUID, "jiuwei_link_health",
                        LINK_HEALTH_BONUS, AttributeModifier.Operation.ADDITION));
            }
            if (atk != null) {
                atk.addPermanentModifier(new AttributeModifier(ATK_UUID, "jiuwei_link_attack",
                        5.0D, AttributeModifier.Operation.ADDITION));
            }
            if (spd != null) {
                spd.addPermanentModifier(new AttributeModifier(SPD_UUID, "jiuwei_link_speed",
                        SPD_AMOUNT, AttributeModifier.Operation.MULTIPLY_BASE));
            }
            player.setHealth(player.getMaxHealth());
            // 变身后玩家本体隐身：原版模型和 YSM 那张皮都藏起来，别人看到的是九尾形态
            player.setInvisible(true);
            player.getAbilities().mayfly = true;
            player.onUpdateAbilities();
            if (Boolean.getBoolean("jiuwei.autotest")) {
                com.mojang.logging.LogUtils.getLogger().info(
                        "[自测] 服务端属性：生命上限={} 攻击={} mayfly={}",
                        hp == null ? -1 : hp.getValue(),
                        atk == null ? -1 : atk.getValue(),
                        player.getAbilities().mayfly);
            }
            JiuweiFoxEntity boundFox = findBoundAnywhere(player);
            // 变身后世界里那只本体要收起来（玩家自己就是九尾），解除链接再放出来
            if (boundFox != null) {
                // 记下肤色：万一以后本体丢了，能按同一张脸补回来
                player.getPersistentData().putInt(FoxRevive.TAG_VARIANT, boundFox.getVariant());
                // 收到玩家身上：隐形 + 关 AI + 关碰撞，不再塞脚边挤人
                parkWithPlayer(boundFox, player);
            }
            com.ziyete.jiuwei.network.JiuweiNetwork.sendLinkSync(player, true,
                    boundFox == null ? 0 : boundFox.getVariant());
            com.ziyete.jiuwei.network.JiuweiNetwork.sendForm(player);
            // 0.6.23：YSM 挂着自己那套渲染、不认 setInvisible，合体态必须把它的皮藏起来
            YsmBridge.refresh(player);
            player.displayClientMessage(Component.literal("链接已建立 · 九尾形态（450 点链接生命 / 可飞行）")
                    .withStyle(ChatFormatting.AQUA), false);
            if (player.level() instanceof ServerLevel serverLevel) {
                serverLevel.sendParticles(net.minecraft.core.particles.ParticleTypes.END_ROD,
                        player.getX(), player.getY() + 1.0D, player.getZ(), 60, 0.6D, 1.0D, 0.6D, 0.05D);
            }
        } else {
            player.setInvisible(false);
            // 创造/旁观本来就能飞：取消链接只收掉"链接形态送的飞行"，不能顺带把创造飞行锁死
            boolean modeFly = player.isCreative() || player.isSpectator();
            player.getAbilities().mayfly = modeFly;
            if (!modeFly) {
                player.getAbilities().flying = false;
            }
            player.onUpdateAbilities();
            // 先把上限恢复成 100 / 150（链接态摘掉的 +50% 铭刻要挂回来），再还原血量
            com.ziyete.jiuwei.link.ArmorPlates.applyMaxHealthModifier(player);
            // 还原链接前的生命值（不是简单地按新上限截断）
            if (sacrificeDetach) {
                // 0.6.65：挡刀解合 —— 伙伴替你倒下，玩家这一次直接回满到常态上限，
                // 不再还原链接前的血量（否则解合瞬间会停在 20/100 这种半血）
                data.remove(TAG_PRE_HEALTH);
                player.setHealth(player.getMaxHealth());
            } else if (data.contains(TAG_PRE_HEALTH)) {
                float pre = data.getFloat(TAG_PRE_HEALTH);
                data.remove(TAG_PRE_HEALTH);
                player.setHealth(Math.max(1.0F, Math.min(player.getMaxHealth(), pre)));
                if (Boolean.getBoolean("jiuwei.featuretest")) {
                    com.mojang.logging.LogUtils.getLogger().info(
                            "[特测] 还原生命：记录={} 上限={} 实际写入={}", pre, player.getMaxHealth(), player.getHealth());
                }
                player.displayClientMessage(Component.literal("生命已还原至链接前："
                        + String.format(java.util.Locale.ROOT, "%.1f", player.getHealth())
                        + " / " + String.format(java.util.Locale.ROOT, "%.1f", player.getMaxHealth()))
                        .withStyle(ChatFormatting.GRAY), true);
            } else if (player.getHealth() > player.getMaxHealth()) {
                player.setHealth(player.getMaxHealth());
            }
            player.displayClientMessage(Component.literal("链接已断开 · 恢复常态")
                    .withStyle(ChatFormatting.GRAY), false);
            JiuweiFoxEntity releaseFox = findBoundAnywhere(player);
            if (releaseFox != null) {
                releaseFox.setInvisible(false);
                releaseFox.setNoAi(false);
                // 0.4.132：解链时按 3 格半径找一个"上下空、脚下实"的空位落地，
                // 不再按固定 1.2 格硬塞 —— 人在地洞/贴墙时那个点往往是石头里
                releaseFox.noPhysics = false;
                releaseFox.teleportNear(player, 3.0D);
                player.displayClientMessage(Component.literal("九尾已回到你身边")
                        .withStyle(ChatFormatting.GRAY), true);
            } else if (!sacrificeDetach && FoxBinding.getBoundUUID(player) != null) {
                // 本体真的不在了（被 /kill 清掉、区块没加载）：按记下的肤色在脚边补一只
                FoxRevive.respawnAt(player);
            }
            com.ziyete.jiuwei.network.JiuweiNetwork.sendLinkSync(player, false, 0);
            com.ziyete.jiuwei.network.JiuweiNetwork.sendForm(player);
            // 解除链接：把 YSM 皮放回来（之前合体时藏过）
            YsmBridge.refresh(player);
        }
        // 0.6.80：合体、解链两个瞬间都补推一次 Q/E 槽状态。
        // HUD 的两态现在看客户端本地链接标记，但面板、同步包里的 linked 也要跟上，
        // 否则开面板时"能不能装/槽算不算生效"还会按旧值算。
        com.ziyete.jiuwei.network.JiuweiNetwork.sendTacticalSlots(player);
    }

    /**
     * 传送后强制对一次账：玩家隐身 / 本体隐身 / 本体 noai 全部按"是否合体"重设，并把状态再推给客户端。
     *
     * 换维度、/tp、九尾自己收绳这三种传送都会在一瞬间把实体搬走，
     * 客户端那边"隐身旗标"和"合体状态"偶尔会对不上 —— 表现就是九尾模型凭空消失。
     * 所以每次搬完立刻重设一遍，不等下一个看门狗周期。
     */
    public static void reassertVisibility(ServerPlayer player) {
        boolean linked = isLinked(player);
        JiuweiFoxEntity fox = findBoundAnywhere(player);
        if (linked) {
            // 合体时玩家本体必须隐身（原版皮藏起来，靠客户端画九尾人形）
            player.setInvisible(true);
        }
        if (fox != null) {
            fox.setInvisible(linked);
            // 0.4.132：合体期间关方块碰撞（不挤人、不卡墙）；解链必须恢复，
            // 否则会留下"幽灵九尾"一直穿方块
            fox.noPhysics = linked;
            if (!fox.isOrderedToSit() || linked) {
                fox.setNoAi(linked);
            }
        }
        com.ziyete.jiuwei.network.JiuweiNetwork.sendLinkSync(player, linked,
                fox == null ? 0 : fox.getVariant());
    }

    /** 重登 / 复活后把属性补齐（NBT 里可能还留着链接标记） */
    public static void syncModifiers(ServerPlayer player) {
        boolean linked = isLinked(player);
        AttributeInstance hp = player.getAttribute(Attributes.MAX_HEALTH);
        if (hp == null) {
            return;
        }
        hp.removeModifier(HP_UUID);
        AttributeInstance atk = player.getAttribute(Attributes.ATTACK_DAMAGE);
        if (atk != null) {
            atk.removeModifier(ATK_UUID);
        }
        AttributeInstance spd = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (spd != null) {
            spd.removeModifier(SPD_UUID);
        }
        if (linked) {
            hp.addPermanentModifier(new AttributeModifier(HP_UUID, "jiuwei_link_health",
                    LINK_HEALTH_BONUS, AttributeModifier.Operation.ADDITION));
            if (atk != null) {
                atk.addPermanentModifier(new AttributeModifier(ATK_UUID, "jiuwei_link_attack",
                        5.0D, AttributeModifier.Operation.ADDITION));
            }
            if (spd != null) {
                spd.addPermanentModifier(new AttributeModifier(SPD_UUID, "jiuwei_link_speed",
                        SPD_AMOUNT, AttributeModifier.Operation.MULTIPLY_BASE));
            }
            player.getAbilities().mayfly = true;
            player.onUpdateAbilities();
        } else if (player.getPersistentData().contains(TAG_PRE_HEALTH)) {
            // 上次链接状态没正常解除（崩溃/强退）：按记录还原链接前生命值
            float pre = player.getPersistentData().getFloat(TAG_PRE_HEALTH);
            player.getPersistentData().remove(TAG_PRE_HEALTH);
            player.setHealth(Math.max(1.0F, Math.min(player.getMaxHealth(), pre)));
        }
        // 非链接态：飞行能力跟随游戏模式。历史版本取消链接会把创造玩家的 mayfly 锁成 false 并存进
        // playerdata，重登后依然飞不起来，这里每次登录/复活都对一次账
        if (!linked) {
            boolean modeFly = player.isCreative() || player.isSpectator();
            if (player.getAbilities().mayfly != modeFly) {
                player.getAbilities().mayfly = modeFly;
                if (!modeFly) {
                    player.getAbilities().flying = false;
                }
                player.onUpdateAbilities();
            }
        }
        // 重登后隐身状态、以及"本体收起来"的状态都要补回来，不然会看到两张皮
        player.setInvisible(linked);
        JiuweiFoxEntity fox = findBoundAnywhere(player);
        if (fox != null) {
            fox.setInvisible(linked);
            fox.setNoAi(linked);
        }
        com.ziyete.jiuwei.network.JiuweiNetwork.sendLinkSync(player, linked,
                fox == null ? 0 : fox.getVariant());
    }

    public static int getElement(ServerPlayer player) {
        return Math.floorMod(player.getPersistentData().getInt(TAG_ELEMENT), 5);
    }

    public static int cycleElement(ServerPlayer player) {
        int next = (getElement(player) + 1) % 5;
        player.getPersistentData().putInt(TAG_ELEMENT, next);
        player.displayClientMessage(Component.literal("冰弹属性：" + ELEMENT_NAMES[next])
                .withStyle(ChatFormatting.AQUA), true);
        return next;
    }

    public static final String[] ELEMENT_NAMES = {"普通冰弹", "增强爆炸", "燃烧", "电极", "寒冰"};

    public static void setElement(ServerPlayer player, int element) {
        int e = Math.floorMod(element, ELEMENT_NAMES.length);
        player.getPersistentData().putInt(TAG_ELEMENT, e);
        player.displayClientMessage(Component.literal("冰弹属性已设为：" + ELEMENT_NAMES[e])
                .withStyle(ChatFormatting.AQUA), true);
    }

    /** 面板里直接切换形态（同步改绑定狐狸的 NBT 并回推客户端） */
    public static boolean switchVariant(ServerPlayer player, int variant) {
        JiuweiFoxEntity fox = findFox(player);
        if (fox == null) {
            player.displayClientMessage(Component.literal("没有找到属于你的九尾，无法切换形态")
                    .withStyle(ChatFormatting.RED), true);
            return false;
        }
        fox.setVariant(variant);
        fox.setCustomName(null);
        com.ziyete.jiuwei.network.JiuweiNetwork.sendLinkSync(player, isLinked(player), fox.getVariant());
        com.ziyete.jiuwei.network.JiuweiNetwork.sendForm(player);
        player.displayClientMessage(Component.literal("形态已切换为：" + fox.getVariantName())
                .withStyle(ChatFormatting.AQUA), false);
        if (player.level() instanceof ServerLevel serverLevel) {
            serverLevel.sendParticles(net.minecraft.core.particles.ParticleTypes.END_ROD,
                    fox.getX(), fox.getY() + 1.0D, fox.getZ(), 30, 0.4D, 0.6D, 0.4D, 0.05D);
        }
        return true;
    }

    /** 当前配装掩码（没有记录时给默认的三个） */
    public static int getLoadout(ServerPlayer player) {
        CompoundTag data = player.getPersistentData();
        if (!data.contains(TAG_LOADOUT)) {
            return DEFAULT_LOADOUT;
        }
        return data.getInt(TAG_LOADOUT);
    }

    public static void setLoadout(ServerPlayer player, int mask) {
        player.getPersistentData().putInt(TAG_LOADOUT, mask & (BIT_SMITE | BIT_ICE | BIT_WEATHER | BIT_CHANT));
    }

    /**
     * "准星对着的"属于这个玩家的九尾。
     * 不用原版 pick（那玩意要求射线精确命中碰撞箱，狐狸贴脸/蹲下时会判空），
     * 改成锥形判定：4 格内、与视线夹角 ≤ 45°（越近越宽松），取最正中的那只。
     */
    public static JiuweiFoxEntity aimedFox(ServerPlayer player) {
        net.minecraft.world.phys.Vec3 eye = player.getEyePosition();
        net.minecraft.world.phys.Vec3 look = player.getLookAngle().normalize();
        List<JiuweiFoxEntity> candidates = player.level().getEntitiesOfClass(JiuweiFoxEntity.class,
                player.getBoundingBox().inflate(INTERACT_RANGE),
                fox -> fox.isAlive() && fox.isTame() && allyOwnedFox(fox, player)
                        && fox.distanceTo(player) <= INTERACT_RANGE);
        JiuweiFoxEntity best = null;
        double bestScore = Double.MAX_VALUE;
        for (JiuweiFoxEntity fox : candidates) {
            net.minecraft.world.phys.Vec3 dir = fox.getBoundingBox().getCenter().subtract(eye);
            double dist = dir.length();
            if (dist < 0.01D) {
                return fox;
            }
            double cos = dir.normalize().dot(look);
            double allowDeg = Math.min(60.0D, 30.0D + 30.0D / Math.max(0.8D, dist));
            if (cos < Math.cos(Math.toRadians(allowDeg))) {
                continue;
            }
            double score = dist * (1.0D - cos);
            if (score < bestScore) {
                bestScore = score;
                best = fox;
            }
        }
        return best;
    }

    /**
     * 准星对着九尾单击 F：护甲板 6 块进背包 + 枪械弹匣/备弹 + 箭矢 + 投掷物（不碰血/饥饿/氧气/护甲条）。
     * 30 秒冷却。
     *
     * 0.3.31 起九尾不在这里也能用：准星对着"九尾行商"（特殊流浪商人）同样补给，
     * 补给内容完全一致——行商这里卖的就是这些。
     */
    public static void refillFromFox(ServerPlayer player) {
        JiuweiFoxEntity fox = aimedFox(player);
        net.minecraft.world.entity.npc.WanderingTrader trader =
                fox == null ? aimedTrader(player) : null;
        // 0.6.26：上场的是霜风狼时，准星对着（或 4 格内的）自己的霜风狼单击 F 同样补给
        com.ziyete.jiuwei.entity.FrostwolfEntity wolf =
                fox == null && trader == null ? aimedWolf(player) : null;
        if (fox == null && trader == null && wolf == null) {
            player.displayClientMessage(Component.literal(
                    "走到九尾 / 霜风狼（或九尾行商 / 补给兵）4 格内、准星对着它才能补给")
                    .withStyle(ChatFormatting.RED), true);
            return;
        }
        net.minecraft.core.BlockPos at = fox != null ? fox.blockPosition()
                : trader != null ? trader.blockPosition()
                : wolf.blockPosition();
        Supply.refillNow(player, at);
    }

    /**
     * 准星对着的霜风狼：<b>自己的</b>，或者<b>同队队友的</b>（0.6.48）。
     * <p>
     * 宠物态它跟在身边、合体态它隐身在脚下（隐身时 3 格内直接认，跟九尾同一套兜底）。
     * 0.6.48 之前这里只认 {@code findBound(player)} 自己那只 —— 另一个账号（队友）
     * 对着自己的狼按 F 完全没反应，就是因为只筛自己绑定的那只。
     */
    public static com.ziyete.jiuwei.entity.FrostwolfEntity aimedWolf(ServerPlayer player) {
        if (!(player.level() instanceof net.minecraft.server.level.ServerLevel level)) {
            return null;
        }
        net.minecraft.world.phys.Vec3 eye = player.getEyePosition();
        net.minecraft.world.phys.Vec3 look = player.getLookAngle().normalize();
        java.util.List<com.ziyete.jiuwei.entity.FrostwolfEntity> candidates =
                level.getEntitiesOfClass(com.ziyete.jiuwei.entity.FrostwolfEntity.class,
                        player.getBoundingBox().inflate(INTERACT_RANGE),
                        wolf -> wolf.isAlive() && allyOwnedWolf(wolf, player)
                                && wolf.distanceTo(player) <= INTERACT_RANGE);
        com.ziyete.jiuwei.entity.FrostwolfEntity best = null;
        double bestScore = Double.MAX_VALUE;
        for (com.ziyete.jiuwei.entity.FrostwolfEntity wolf : candidates) {
            net.minecraft.world.phys.Vec3 dir = wolf.getBoundingBox().getCenter().subtract(eye);
            double dist = dir.length();
            // 合体态 / 隐身形：3 格内不判角度，直接认
            if (dist < 0.01D || (wolf.isInvisible() && dist <= 3.0D)) {
                return wolf;
            }
            double cos = dir.normalize().dot(look);
            double allowDeg = Math.min(60.0D, 30.0D + 30.0D / Math.max(0.8D, dist));
            if (cos < Math.cos(Math.toRadians(allowDeg))) {
                continue;
            }
            double score = dist * (1.0D - cos);
            if (score < bestScore) {
                bestScore = score;
                best = wolf;
            }
        }
        return best;
    }

    /** 这只狼是玩家自己的，还是同队队友的 */
    private static boolean allyOwnedWolf(com.ziyete.jiuwei.entity.FrostwolfEntity wolf, ServerPlayer player) {
        ServerPlayer owner = wolf.ownerPlayer();
        if (owner == null) {
            return false;
        }
        return owner == player || com.ziyete.jiuwei.dialogue.QuestTeam.sameTeam(owner, player);
    }

    /** 这只九尾是玩家自己的，还是同队队友的（0.6.48 补给放宽到队友） */
    private static boolean allyOwnedFox(JiuweiFoxEntity fox, ServerPlayer player) {
        if (fox.isOwnedBy(player)) {
            return true;
        }
        if (fox.getOwnerUUID() == null || !(player.level() instanceof ServerLevel level)) {
            return false;
        }
        net.minecraft.world.entity.player.Player owner = level.getPlayerByUUID(fox.getOwnerUUID());
        return owner instanceof ServerPlayer sp
                && com.ziyete.jiuwei.dialogue.QuestTeam.sameTeam(sp, player);
    }

    /** 准星对着的九尾行商（特殊流浪商人），锥形判定跟 aimedFox 一致 */
    private static net.minecraft.world.entity.npc.WanderingTrader aimedTrader(ServerPlayer player) {
        net.minecraft.world.phys.Vec3 eye = player.getEyePosition();
        net.minecraft.world.phys.Vec3 look = player.getLookAngle().normalize();
        List<net.minecraft.world.entity.npc.WanderingTrader> candidates = player.level()
                .getEntitiesOfClass(net.minecraft.world.entity.npc.WanderingTrader.class,
                        player.getBoundingBox().inflate(INTERACT_RANGE),
                        t -> (com.ziyete.jiuwei.entity.SpecialTrader.isSpecial(t)
                                || com.ziyete.jiuwei.entity.SupplyTrader.isSupply(t))
                                && t.distanceTo(player) <= INTERACT_RANGE);
        net.minecraft.world.entity.npc.WanderingTrader best = null;
        double bestScore = Double.MAX_VALUE;
        for (net.minecraft.world.entity.npc.WanderingTrader t : candidates) {
            net.minecraft.world.phys.Vec3 dir = t.getBoundingBox().getCenter().subtract(eye);
            double dist = dir.length();
            if (dist < 0.01D) {
                return t;
            }
            double cos = dir.normalize().dot(look);
            double allowDeg = Math.min(60.0D, 30.0D + 30.0D / Math.max(0.8D, dist));
            if (cos < Math.cos(Math.toRadians(allowDeg))) {
                continue;
            }
            double score = dist * (1.0D - cos);
            if (score < bestScore) {
                bestScore = score;
                best = t;
            }
        }
        return best;
    }

    /**
     * 技能按键是否可用：链接形态下 Q/E/X/R 全部直接可用。
     * （旧的“最多带 3 个、未装备无效”配装限制已取消，避免出现按了没反应的死键）
     */
    public static boolean canUse(ServerPlayer player, byte skill) {
        return switch (skill) {
            case com.ziyete.jiuwei.network.JiuweiNetwork.SKILL_SMITE,
                 com.ziyete.jiuwei.network.JiuweiNetwork.SKILL_ICE,
                 com.ziyete.jiuwei.network.JiuweiNetwork.SKILL_CYCLE,
                 com.ziyete.jiuwei.network.JiuweiNetwork.SKILL_WEATHER,
                 com.ziyete.jiuwei.network.JiuweiNetwork.SKILL_CHANT -> true;
            default -> false;
        };
    }

    public static boolean hasReviveAnchor(ServerPlayer player) {
        return player.getPersistentData().contains(TAG_REVIVE_X);
    }

    public static void consumeReviveAnchor(ServerPlayer player) {
        CompoundTag data = player.getPersistentData();
        data.remove(TAG_REVIVE_X);
        data.remove(TAG_REVIVE_Y);
        data.remove(TAG_REVIVE_Z);
        data.remove(TAG_REVIVE_DIM);
    }
}

