package com.ziyete.jiuwei.link;

import com.ziyete.jiuwei.network.JiuweiNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;

/**
 * 护甲板机制：
 * - 每块护甲板 150 点，默认 3 块（重型护甲每级 +1 块，最多 6 块）
 * - 受伤先由护甲板吸收，扣完才开始掉血
 * - 脱离战斗后缓慢回充
 * - 附魔书：呼吸护甲 / 重型护甲 / 氧气瓶 / 豚游
 */
public final class ArmorPlates {

    public static final int PER_PLATE = 150;
    public static final int BASE_PLATES = 3;
    public static final int MAX_PLATES = 6;
    /** 呼吸回甲：0.4.132 起脱战 5 秒后每 1 秒回满一格（20 tick） */
    public static final int REGEN_INTERVAL = 20;

    private static final String TAG_CUR = "jiuwei:plate_cur";
    private static final String TAG_MAX = "jiuwei:plate_max";
    private static final String TAG_REGEN_NEXT = "jiuwei:plate_regen_next";
    private static final String TAG_BREATH = "jiuwei:book_breath";
    private static final String TAG_HEAVY = "jiuwei:book_heavy";
    private static final String TAG_OXYGEN = "jiuwei:book_oxygen";
    private static final String TAG_SWIM = "jiuwei:book_swim";
    private static final String TAG_BREAKFREE = "jiuwei:book_breakfree";
    private static final String TAG_HUNGER = "jiuwei:book_hunger";
    private static final String TAG_LASTSTAND = "jiuwei:book_laststand";
    private static final String TAG_LASTSTAND_CD = "jiuwei:laststand_cd";
    private static final String TAG_QUICKEXIT = "jiuwei:book_quickexit";

    /**
     * 同一 tick 只让护甲板吃一次：
     * LivingHurtEvent（正常路径）先吃，LivingDamageEvent 兜底再吃时会被这条挡掉，
     * 免得一块板被扣两遍。有些模组只发 Damage 不发 Hurt，那就由兜底那条吸收。
     */
    private static final java.util.Map<java.util.UUID, Long> LAST_ABSORB_TICK = new java.util.HashMap<>();

    /** 这个玩家的护甲板在这一 tick 是否已经吃过伤害（兜底路径用来防重复） */
    public static boolean absorbedThisTick(net.minecraft.server.level.ServerPlayer player) {
        Long t = LAST_ABSORB_TICK.get(player.getUUID());
        return t != null && t == player.level().getGameTime();
    }
    private static final String TAG_QUICK_RESCUE = "jiuwei:book_quick_rescue";
    private static final String TAG_QUICK_MINING = "jiuwei:book_quick_mining";
    private static final String TAG_QUICK_HAND = "jiuwei:book_quick_hand";
    private static final String TAG_MAX_HEALTH = "jiuwei:book_max_health";
    /** 生命上限 +50% 的固定属性修饰符（重复加法必须用同一个 UUID，否则会叠） */
    public static final java.util.UUID MAX_HEALTH_UUID =
            java.util.UUID.fromString("1a2b3c4d-0000-4000-8000-00000000abcd");
    /** 玩家基础生命抬到 100 点的修饰符 */
    public static final java.util.UUID BASE_HEALTH_UUID =
            java.util.UUID.fromString("5f7a1c2e-3b64-4d90-8c11-7e2d4a6b9f03");
    /** 玩家基础生命目标：100 点（50 颗心），铭刻生命上限后 150 点 */
    public static final double BASE_HEALTH_VALUE = 100.0D;

    /** 客户端同步用的铭刻位（MarkSyncPacket） */
    public static final int BIT_BREATH = 1 << 0;
    public static final int BIT_QUICK_RESCUE = 1 << 1;
    public static final int BIT_QUICK_MINING = 1 << 2;
    public static final int BIT_QUICK_HAND = 1 << 3;
    public static final int BIT_HEAVY = 1 << 4;
    public static final int BIT_OXYGEN = 1 << 5;
    public static final int BIT_SWIM = 1 << 6;
    public static final int BIT_BREAKFREE = 1 << 7;
    public static final int BIT_HUNGER = 1 << 8;
    public static final int BIT_LASTSTAND = 1 << 9;
    public static final int BIT_QUICKEXIT = 1 << 10;
    public static final int BIT_FERVOR = 1 << 11;
    public static final int BIT_MAX_HEALTH = 1 << 12;
    // 0.6.76 战术四件：战术扩展 / 额外投掷 / 循环利用 / 精确瞄准
    public static final int BIT_TACTICAL_EXPAND = 1 << 13;
    public static final int BIT_EXTRA_THROW = 1 << 14;
    public static final int BIT_RECYCLE = 1 << 15;
    public static final int BIT_PRECISE_AIM = 1 << 16;

    private ArmorPlates() {}

    public static int getMax(ServerPlayer player) {
        CompoundTag data = player.getPersistentData();
        int stored = data.getInt(TAG_MAX);
        int plates = stored <= 0 ? BASE_PLATES : stored;
        return Math.min(MAX_PLATES, plates);
    }

    /** 当前护甲点数；只有“从来没初始化过”才补满，被打碎到 0 不会自己满血复活 */
    public static int getCurrent(ServerPlayer player) {
        CompoundTag data = player.getPersistentData();
        int max = getMax(player) * PER_PLATE;
        if (!data.contains(TAG_CUR)) {
            data.putInt(TAG_CUR, max);
            return max;
        }
        return Math.min(Math.max(0, data.getInt(TAG_CUR)), max);
    }

    public static void setCurrent(ServerPlayer player, int value) {
        player.getPersistentData().putInt(TAG_CUR, Math.max(0, value));
        JiuweiNetwork.sendPlates(player);
    }

    public static void refill(ServerPlayer player) {
        setCurrent(player, getMax(player) * PER_PLATE);
    }

    /**
     * 吸收伤害，返回剩余需要继续结算的伤害。
     */
    public static float absorb(ServerPlayer player, float damage) {
        if (damage <= 0) {
            return damage;
        }
        int cur = getCurrent(player);
        if (cur <= 0) {
            return damage;
        }
        LAST_ABSORB_TICK.put(player.getUUID(), player.level().getGameTime());
        // 护甲板按“点数”吸收，1 点伤害 = 1 点护甲
        int absorbed = (int) Math.min(cur, Math.ceil(damage));
        setCurrent(player, cur - absorbed);
        float left = Math.max(0.0F, damage - absorbed);
        if (player.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.ITEM_SNOWBALL,
                    player.getX(), player.getY() + 1.0D, player.getZ(), 8, 0.3D, 0.5D, 0.3D, 0.02D);
            if (cur - absorbed <= 0) {
                // 碎甲：金属碎片 + 冰雾 + 冲击波，一次给足画面
                level.sendParticles(ParticleTypes.CRIT,
                        player.getX(), player.getY() + 1.0D, player.getZ(),
                        40, 0.55D, 0.75D, 0.55D, 0.35D);
                level.sendParticles(ParticleTypes.EXPLOSION,
                        player.getX(), player.getY() + 1.0D, player.getZ(), 1, 0.0D, 0.0D, 0.0D, 0.0D);
                level.sendParticles(ParticleTypes.SNOWFLAKE,
                        player.getX(), player.getY() + 1.0D, player.getZ(),
                        30, 0.8D, 0.9D, 0.8D, 0.12D);
                level.playSound(null, player.blockPosition(), SoundEvents.SHIELD_BREAK,
                        SoundSource.PLAYERS, 1.2F, 0.7F);
                // 护甲归零：放用户给的碎裂声（护甲破碎022）
                level.playSound(null, player.getX(), player.getY() + 1.0D, player.getZ(),
                        com.ziyete.jiuwei.JiuweiSounds.PLATE_BREAK.get(), SoundSource.PLAYERS, 1.0F, 1.0F);
                player.displayClientMessage(Component.literal("护甲板破碎！")
                        .withStyle(ChatFormatting.RED), true);
            } else {
                level.playSound(null, player.blockPosition(), SoundEvents.SHIELD_BLOCK,
                        SoundSource.PLAYERS, 0.5F, 1.3F);
            }
        }
        return left;
    }

    /** 背包里最多带 32 块护甲板，多出来的直接掉在脚边 */
    public static final int MAX_CARRY = 32;

    /** 背包总量压到 32 块：溢出的部分以掉落物形式落在脚边 */
    public static void trimOverflow(ServerPlayer player) {
        int remaining = MAX_CARRY;
        int dropped = 0;
        for (net.minecraft.world.item.ItemStack stack : player.getInventory().items) {
            if (stack.isEmpty() || stack.getItem() != com.ziyete.jiuwei.JiuweiMod.ARMOR_PLATE.get()) {
                continue;
            }
            int count = stack.getCount();
            if (remaining >= count) {
                remaining -= count;
                continue;
            }
            int dropCount = count - remaining;
            remaining = 0;
            net.minecraft.world.item.ItemStack drop = stack.copy();
            drop.setCount(dropCount);
            stack.setCount(count - dropCount);
            net.minecraft.world.entity.item.ItemEntity entity = new net.minecraft.world.entity.item.ItemEntity(
                    player.level(), player.getX(), player.getY() + 0.6D, player.getZ(), drop);
            // 10 秒内不被自动吸回去，避免掉了又捡、捡了又掉的抖动
            entity.setPickUpDelay(200);
            player.level().addFreshEntity(entity);
            dropped += dropCount;
        }
        if (dropped > 0) {
            player.displayClientMessage(Component.literal("护甲板已满 " + MAX_CARRY + " 块，溢出的 " + dropped + " 块掉在脚边")
                    .withStyle(ChatFormatting.GRAY), true);
        }
    }

    /**
     * 自动回充：整格回，脱战后每 1 秒回满一格（150 点），一格接一格往上补，
     * 不消耗背包里的护甲片，也跟饥饿值没关系。
     * （0.4.132：脱战门槛由 6 秒改 5 秒，回充间隔由 5 秒改 1 秒 —— 3 块满额 450 点，
     *   从空到满约 3 秒。）
     * 只有铭刻了「呼吸回甲」的人才会自动回充；没铭刻的只能拿护甲片手动装填（一块 150 点，立刻装一格）。
     */
    public static void tick(ServerPlayer player) {
        CompoundTag data = player.getPersistentData();
        int max = getMax(player) * PER_PLATE;
        int cur = getCurrent(player);
        boolean canRegen = Combat.outOfCombat(player) && hasBreath(player);
        long now = player.level().getGameTime();
        if (cur < max && canRegen) {
            // 计时存在玩家身上：脱战那一刻起算 1 秒，回一格后重新起算，所以永远是一格一格往上跳
            if (!data.contains(TAG_REGEN_NEXT)) {
                data.putLong(TAG_REGEN_NEXT, now + REGEN_INTERVAL);
            } else if (now >= data.getLong(TAG_REGEN_NEXT)) {
                data.putInt(TAG_CUR, Math.min(max, cur + PER_PLATE));
                data.putLong(TAG_REGEN_NEXT, now + REGEN_INTERVAL);
                JiuweiNetwork.sendPlates(player);
            }
        } else {
            // 打起来 / 没铭刻 / 已经满了：计时清掉，下次脱战重新数 5 秒
            data.remove(TAG_REGEN_NEXT);
        }
        // 快速挖掘：直接用原版「急迫」效果（IV 级 = +80%），客户端天然就该按这个速度挖，
        // 不依赖客户端自己算 BreakSpeed，也就不会再出现"铭刻了但挖速没变"
        boolean quickMining = hasQuickMining(player)
                || net.minecraft.world.item.enchantment.EnchantmentHelper.getItemEnchantmentLevel(
                        com.ziyete.jiuwei.JiuweiMod.QUICK_MINING.get(), player.getMainHandItem()) > 0;
        if (quickMining && player.tickCount % 20 == 0) {
            player.addEffect(new MobEffectInstance(net.minecraft.world.effect.MobEffects.DIG_SPEED,
                    260, 3, false, false, false));
        }
        // 氧气瓶：水下不消耗氧气（按 75% 减速实现为缓慢回复）
        if (hasOxygen(player) && player.isEyeInFluid(net.minecraft.tags.FluidTags.WATER)) {
            if (player.tickCount % 4 == 0 && player.getAirSupply() < player.getMaxAirSupply()) {
                player.setAirSupply(Math.min(player.getMaxAirSupply(), player.getAirSupply() + 3));
            }
        }
    }

    // ===== 附魔书等级 =====

    public static int getBreath(ServerPlayer p) {
        return p.getPersistentData().getInt(TAG_BREATH) > 0 ? 1 : 0;
    }

    /** 呼吸回甲：铭刻后脱战才会自动回充护甲板 */
    public static boolean hasBreath(ServerPlayer p) {
        return getBreath(p) > 0;
    }

    public static int getHeavy(ServerPlayer p) {
        return Math.min(3, p.getPersistentData().getInt(TAG_HEAVY));
    }

    public static boolean hasOxygen(ServerPlayer p) {
        return p.getPersistentData().getInt(TAG_OXYGEN) > 0;
    }

    public static boolean hasSwim(ServerPlayer p) {
        return p.getPersistentData().getInt(TAG_SWIM) > 0;
    }

    /** 破甲疾：打护甲板 / 换弹 / 进食不减速 */
    public static boolean hasBreakFree(ServerPlayer p) {
        return p.getPersistentData().getInt(TAG_BREAKFREE) > 0;
    }

    /** 耐饥腹：饥饿消耗 -60% */
    public static boolean hasHungerSave(ServerPlayer p) {
        return p.getPersistentData().getInt(TAG_HUNGER) > 0;
    }

    /** 免死符：免疫一次必死伤害，保留 10 点生命 */
    public static boolean hasLastStand(ServerPlayer p) {
        return p.getPersistentData().getInt(TAG_LASTSTAND) > 0;
    }

    /** 速离战：脱战 2.5 秒即开始回复 */
    public static boolean hasQuickExit(ServerPlayer p) {
        return p.getPersistentData().getInt(TAG_QUICKEXIT) > 0;
    }

    /** 快速救援：铭刻后倒地救援 / 自救进度 ×2 */
    public static boolean hasQuickRescue(ServerPlayer p) {
        return p.getPersistentData().getInt(TAG_QUICK_RESCUE) > 0;
    }

    /** 快速挖掘：铭刻后挖掘速度 +70%（客户端看同步掩码，见 JiuweiClientState） */
    public static boolean hasQuickMining(ServerPlayer p) {
        return p.getPersistentData().getInt(TAG_QUICK_MINING) > 0;
    }

    /** 快手：换弹 / 拉栓 / 拉弓 / 装护甲板 / 进食都快 20% */
    public static boolean hasQuickHand(ServerPlayer p) {
        return p.getPersistentData().getInt(TAG_QUICK_HAND) > 0;
    }

    /** 生命上限：铭刻后生命上限 +50% */
    public static boolean hasMaxHealth(ServerPlayer p) {
        return p.getPersistentData().getInt(TAG_MAX_HEALTH) > 0;
    }

    /** 按铭刻状态挂上 / 摘掉 生命上限 +50%（登录、重生、铭刻、死亡后都要调）
     *  同时负责把玩家基础生命顶到 100 点；链接态固定 450 点，不叠生命上限 */
    public static void applyMaxHealthModifier(ServerPlayer p) {
        net.minecraft.world.entity.ai.attributes.AttributeInstance hp =
                p.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH);
        if (hp == null) {
            return;
        }
        // 基础生命 100：直接补差额，别的模组加过的部分不重复叠加
        hp.removeModifier(BASE_HEALTH_UUID);
        double baseNeed = BASE_HEALTH_VALUE - hp.getBaseValue();
        if (baseNeed > 0.001D) {
            hp.addPermanentModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                    BASE_HEALTH_UUID, "jiuwei.base_health", baseNeed,
                    net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADDITION));
        }
        hp.removeModifier(MAX_HEALTH_UUID);
        // 第一次把基础生命抬到 100 的那一刻补满血：老存档进游戏不会停在 20/100
        if (!p.getPersistentData().getBoolean("jiuwei:basehp_init")) {
            p.getPersistentData().putBoolean("jiuwei:basehp_init", true);
            if (p.getHealth() < hp.getValue()) {
                p.setHealth((float) hp.getValue());
            }
        }
        // 链接态的血量是固定 450 的独立血池：这时候不吃"生命上限 +50%"
        if (com.ziyete.jiuwei.link.LinkState.isLinked(p)) {
            if (p.getHealth() > hp.getValue()) {
                p.setHealth((float) hp.getValue());
            }
            return;
        }
        if (!hasMaxHealth(p)) {
            return;
        }
        hp.addPermanentModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                MAX_HEALTH_UUID, "jiuwei.max_health", 0.5D,
                net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.MULTIPLY_TOTAL));
        // 只抬上限，不顺手回血（回血交给本来就有的护甲板 / 回血系统）
        if (p.getHealth() > hp.getValue()) {
            p.setHealth((float) hp.getValue());
        }
    }

    /** 当前所有铭刻的位掩码，发给客户端 */
    public static int markMask(ServerPlayer p) {
        int mask = 0;
        if (hasBreath(p)) mask |= BIT_BREATH;
        if (hasQuickRescue(p)) mask |= BIT_QUICK_RESCUE;
        if (hasQuickMining(p)) mask |= BIT_QUICK_MINING;
        if (hasQuickHand(p)) mask |= BIT_QUICK_HAND;
        if (getHeavy(p) > 0) mask |= BIT_HEAVY;
        if (hasOxygen(p)) mask |= BIT_OXYGEN;
        if (hasSwim(p)) mask |= BIT_SWIM;
        if (hasBreakFree(p)) mask |= BIT_BREAKFREE;
        if (hasHungerSave(p)) mask |= BIT_HUNGER;
        if (hasLastStand(p)) mask |= BIT_LASTSTAND;
        if (hasQuickExit(p)) mask |= BIT_QUICKEXIT;
        if (p.getPersistentData().getInt("jiuwei:book_fervor") > 0) mask |= BIT_FERVOR;
        if (hasMaxHealth(p)) mask |= BIT_MAX_HEALTH;
        if (TacticalSlots.expandLevel(p) > 0) mask |= BIT_TACTICAL_EXPAND;
        if (TacticalSlots.extraThrowLevel(p) > 0) mask |= BIT_EXTRA_THROW;
        if (TacticalSlots.recycleLevel(p) > 0) mask |= BIT_RECYCLE;
        if (TacticalSlots.aimLevel(p) > 0) mask |= BIT_PRECISE_AIM;
        return mask;
    }

    /**
     * 每个铭刻的等级（下标 = 位序，值 = 等级，0 = 未铭刻）。
     * 面板 / HUD 要显示 Lv1~Lv3，光有 mask 只能画"有没有"，所以等级单独发。
     * 目前只有重型护甲是 1~3 级，其余是 0/1。
     */
    public static int[] markLevels(ServerPlayer p) {
        CompoundTag data = p.getPersistentData();
        int[] out = new int[17];
        out[0] = hasBreath(p) ? Math.max(1, data.getInt(TAG_BREATH)) : 0;
        out[1] = hasQuickRescue(p) ? 1 : 0;
        out[2] = hasQuickMining(p) ? 1 : 0;
        out[3] = hasQuickHand(p) ? 1 : 0;
        out[4] = getHeavy(p);
        out[5] = hasOxygen(p) ? 1 : 0;
        out[6] = hasSwim(p) ? 1 : 0;
        out[7] = hasBreakFree(p) ? 1 : 0;
        out[8] = hasHungerSave(p) ? 1 : 0;
        out[9] = hasLastStand(p) ? 1 : 0;
        out[10] = hasQuickExit(p) ? 1 : 0;
        out[11] = data.getInt("jiuwei:book_fervor") > 0 ? Math.max(1, data.getInt("jiuwei:book_fervor")) : 0;
        out[12] = hasMaxHealth(p) ? 1 : 0;
        // 0.6.76 战术四件
        out[13] = TacticalSlots.expandLevel(p);
        out[14] = TacticalSlots.extraThrowLevel(p);
        out[15] = TacticalSlots.recycleLevel(p);
        out[16] = TacticalSlots.aimLevel(p);
        return out;
    }

    /** 把铭刻状态推给客户端（登录 / 重生 / 铭刻 / 死亡之后都要发） */
    public static void sendMarks(ServerPlayer p) {
        com.ziyete.jiuwei.network.JiuweiNetwork.sendMarks(p, markMask(p), markLevels(p));
    }

    /**
     * 死亡结算铭刻：
     * - 快速救援 / 呼吸回甲死亡必清；
     * - 其他铭刻随机保留 3 个（快速复苏顶掉死亡那一下不清，只清上面两个）。
     */
    public static void onDeathMarks(ServerPlayer p, boolean hardcoreRevived) {
        CompoundTag data = p.getPersistentData();
        // 死亡必清除：快速救援 / 呼吸回甲 / 重型护甲 / 生命上限
        data.remove(TAG_BREATH);
        data.remove(TAG_QUICK_RESCUE);
        data.remove(TAG_HEAVY);
        data.remove(TAG_MAX_HEALTH);
        applyMaxHealthModifier(p);
        data.remove(TAG_LASTSTAND_CD);
        data.remove(TAG_REGEN_NEXT);
        if (!hardcoreRevived) {
            String[] others = {TAG_OXYGEN, TAG_SWIM, TAG_BREAKFREE, TAG_HUNGER,
                    TAG_LASTSTAND, TAG_QUICKEXIT, TAG_QUICK_MINING, TAG_QUICK_HAND,
                    "jiuwei:book_fervor"};
            java.util.List<String> held = new java.util.ArrayList<>();
            for (String tag : others) {
                if (data.getInt(tag) > 0) {
                    held.add(tag);
                }
            }
            java.util.Random random = new java.util.Random();
            while (held.size() > 3) {
                held.remove(random.nextInt(held.size()));
            }
            for (String tag : others) {
                if (!held.contains(tag)) {
                    data.remove(tag);
                }
            }
        }
        sendMarks(p);
    }

    /** 免死符是否还在冷却（90 秒） */
    public static boolean lastStandReady(ServerPlayer p) {
        return p.level().getGameTime() >= p.getPersistentData().getLong(TAG_LASTSTAND_CD);
    }

    public static void triggerLastStand(ServerPlayer p) {
        p.getPersistentData().putLong(TAG_LASTSTAND_CD, p.level().getGameTime() + 1800L);
    }

    /** 应用一本附魔书，返回是否成功 */
    public static boolean applyBook(ServerPlayer player, com.ziyete.jiuwei.item.UpgradeBookItem.Kind kind) {
        CompoundTag data = player.getPersistentData();
        switch (kind) {
            case BREATH -> {
                if (getBreath(player) >= 1) {
                    player.displayClientMessage(Component.literal("呼吸回甲已是满级（上限 I）")
                            .withStyle(ChatFormatting.GRAY), true);
                    return false;
                }
                data.putInt(TAG_BREATH, 1);
            }
            case FERVOR -> {
                if (com.ziyete.jiuwei.link.Fervor.hasBook(player)) {
                    player.displayClientMessage(Component.literal("越战越勇已经铭刻过了")
                            .withStyle(ChatFormatting.GRAY), true);
                    return false;
                }
                com.ziyete.jiuwei.link.Fervor.mark(player);
            }
            case HEAVY -> {
                int lv = getHeavy(player);
                if (lv >= 3) {
                    player.displayClientMessage(Component.literal("重型护甲已是满级（上限 III）")
                            .withStyle(ChatFormatting.GRAY), true);
                    return false;
                }
                int plates = Math.min(MAX_PLATES, getMax(player) + 1);
                data.putInt(TAG_HEAVY, lv + 1);
                data.putInt(TAG_MAX, plates);
                data.putInt(TAG_CUR, plates * PER_PLATE);
                JiuweiNetwork.sendPlates(player);
            }
            case OXYGEN -> {
                if (hasOxygen(player)) {
                    player.displayClientMessage(Component.literal("氧气瓶已经装上了")
                            .withStyle(ChatFormatting.GRAY), true);
                    return false;
                }
                data.putInt(TAG_OXYGEN, 1);
            }
            case SWIM -> {
                if (hasSwim(player)) {
                    player.displayClientMessage(Component.literal("豚游已经学会了")
                            .withStyle(ChatFormatting.GRAY), true);
                    return false;
                }
                data.putInt(TAG_SWIM, 1);
            }
            case BREAKFREE -> {
                if (hasBreakFree(player)) {
                    player.displayClientMessage(Component.literal("破甲疾已经铭刻过了")
                            .withStyle(ChatFormatting.GRAY), true);
                    return false;
                }
                data.putInt(TAG_BREAKFREE, 1);
            }
            case HUNGER -> {
                if (hasHungerSave(player)) {
                    player.displayClientMessage(Component.literal("耐饥腹已经铭刻过了")
                            .withStyle(ChatFormatting.GRAY), true);
                    return false;
                }
                data.putInt(TAG_HUNGER, 1);
            }
            case LASTSTAND -> {
                if (hasLastStand(player)) {
                    player.displayClientMessage(Component.literal("免死符已经铭刻过了")
                            .withStyle(ChatFormatting.GRAY), true);
                    return false;
                }
                data.putInt(TAG_LASTSTAND, 1);
            }
            case QUICKEXIT -> {
                if (hasQuickExit(player)) {
                    player.displayClientMessage(Component.literal("速离战已经铭刻过了")
                            .withStyle(ChatFormatting.GRAY), true);
                    return false;
                }
                data.putInt(TAG_QUICKEXIT, 1);
            }
            case QUICKRESCUE -> {
                if (hasQuickRescue(player)) {
                    player.displayClientMessage(Component.literal("快速救援已经铭刻过了")
                            .withStyle(ChatFormatting.GRAY), true);
                    return false;
                }
                data.putInt(TAG_QUICK_RESCUE, 1);
                // 铭刻就给一次免费自救（不用自救包），死一次清零、再铭刻再给
                com.ziyete.jiuwei.link.Downed.setFreeRescue(player, 1);
                player.displayClientMessage(Component.literal("快速救援 · 另送 1 次免费自救（不用自救包）")
                        .withStyle(ChatFormatting.AQUA), true);
            }
            case QUICKHAND -> {
                if (hasQuickHand(player)) {
                    player.displayClientMessage(Component.literal("快手已经铭刻过了")
                            .withStyle(ChatFormatting.GRAY), true);
                    return false;
                }
                data.putInt(TAG_QUICK_HAND, 1);
            }
            case MAXHEALTH -> {
                if (hasMaxHealth(player)) {
                    player.displayClientMessage(Component.literal("生命上限已经铭刻过了")
                            .withStyle(ChatFormatting.GRAY), true);
                    return false;
                }
                data.putInt(TAG_MAX_HEALTH, 1);
                applyMaxHealthModifier(player);
            }
            case QUICKMINING -> {
                if (hasQuickMining(player)) {
                    player.displayClientMessage(Component.literal("快速挖掘已经铭刻过了")
                            .withStyle(ChatFormatting.GRAY), true);
                    return false;
                }
                data.putInt(TAG_QUICK_MINING, 1);
            }
            // ---------------- 0.6.76 战术四件（都是可升级，不是一次性） ----------------
            case TACTICAL -> {
                int lv = TacticalSlots.expandLevel(player);
                if (lv >= 2) {
                    player.displayClientMessage(Component.literal("战术扩展已是满级（上限 II）")
                            .withStyle(ChatFormatting.GRAY), true);
                    return false;
                }
                TacticalSlots.setLevelTag(player, TacticalSlots.tagExpand(), lv + 1);
            }
            case EXTRA_THROW -> {
                int lv = TacticalSlots.extraThrowLevel(player);
                if (lv >= TacticalSlots.EXTRA_THROW_MAX_LEVEL) {
                    player.displayClientMessage(Component.literal("额外投掷已是满级（上限 32 级）")
                            .withStyle(ChatFormatting.GRAY), true);
                    return false;
                }
                // 旧存档里停在 16 级的一律抬到 32 级，不留 16 这个中间档
                int next = lv == 16 ? 32 : lv + 1;
                TacticalSlots.setLevelTag(player, TacticalSlots.tagExtra(),
                        Math.min(TacticalSlots.EXTRA_THROW_MAX_LEVEL, next));
            }
            case RECYCLE -> {
                int lv = TacticalSlots.recycleLevel(player);
                if (lv >= 3) {
                    player.displayClientMessage(Component.literal("循环利用已是满级（上限 III）")
                            .withStyle(ChatFormatting.GRAY), true);
                    return false;
                }
                TacticalSlots.setLevelTag(player, TacticalSlots.tagRecycle(), lv + 1);
            }
            case PRECISE_AIM -> {
                int lv = TacticalSlots.aimLevel(player);
                if (lv >= 4) {
                    player.displayClientMessage(Component.literal("精确瞄准已是满级（上限 IV）")
                            .withStyle(ChatFormatting.GRAY), true);
                    return false;
                }
                TacticalSlots.setLevelTag(player, TacticalSlots.tagAim(), lv + 1);
            }
            default -> { }
        }
        if (player.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.ENCHANT,
                    player.getX(), player.getY() + 1.0D, player.getZ(), 30, 0.4D, 0.8D, 0.4D, 0.4D);
            level.playSound(null, player.blockPosition(), SoundEvents.ENCHANTMENT_TABLE_USE,
                    SoundSource.PLAYERS, 0.8F, 1.2F);
        }
        player.displayClientMessage(Component.translatable("jiuwei.msg.marked",
                        Component.translatable(kind.nameKey()))
                .withStyle(ChatFormatting.AQUA), false);
        sendMarks(player);
        // 上限 / TACZ 解锁变了，槽状态也要重发一次（HUD 上的数量角标才有新上限）
        TacticalSlots.sync(player);
        return true;
    }
}
