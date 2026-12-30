package com.ziyete.jiuwei.link;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.entity.HorrorMobs;
import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.scores.PlayerTeam;

import java.util.List;

/**
 * 倒地 / 救援（参考 COD 的 downed 状态）：
 * - 致命伤害不直接死，先倒下：血锁 1、趴下（游泳姿态）、缓慢 + 挖掘疲劳 + 虚弱、60 秒流血
 * - 其他玩家站到 3 格内累计 5 秒扶起（带“快速救援”附魔 2 秒）；救起 40% 血
 * - 九尾支援：附近 10 格还有怪就先清，清完立刻传送到主人身边吟唱，几秒后拉起同队倒地玩家
 * - 倒地时 Q 求救、C 放弃、X 用自救包；倒计时走完没人管就真死
 */
public final class Downed {

    public static final String TAG_DOWNED = "jiuwei:downed";
    public static final String TAG_START = "jiuwei:downed_start";
    public static final String TAG_PROGRESS = "jiuwei:downed_rescue";
    public static final String TAG_FOX_CHANT = "jiuwei:downed_fox_chant";

    /** 60 秒流血倒计时 */
    public static final int BLEED_TICKS = 1200;
    /** 救援进度满值：普通每 tick +2（100 tick = 5 秒），快速救援每 tick +5（40 tick = 2 秒） */
    public static final int RESCUE_FULL = 200;
    public static final int RESCUE_STEP = 2;
    public static final int FAST_RESCUE_STEP = 5;
    /** 救援距离 */
    public static final double RESCUE_RANGE = 3.0D;
    /** 九尾支援：清理半径 / 拉起半径 / 吟唱时长 */
    public static final double FOX_CLEAR_RANGE = 10.0D;
    /** 0.4.155：吟唱拉人半径放到 100 格（用户要求：队友在 100 格内都能被拉起来） */
    public static final double FOX_REVIVE_RANGE = 100.0D;
    /** 九尾回到主人身边时保持的距离（5 格范围内，不叠在主人身上） */
    public static final double FOX_GUARD_RANGE = 4.5D;
    public static final int FOX_CHANT_TICKS = 100;
    public static final String TAG_SELF_RESCUE = "jiuwei:downed_self_rescue";
    /** 自救是长按：记一个心跳到期时间，松手 40 tick 内没有新心跳就中断 */
    public static final String TAG_SELF_HOLD = "jiuwei:downed_self_hold";
    /** 这次自救用什么付账：1 = 免费次数，2 = 自救包 */
    public static final String TAG_SELF_PAY = "jiuwei:downed_self_pay";
    /** 免费自救次数（不用自救包的那种）：开局 1 次，死一次清零，铭刻快速救援 / 快速复苏顶掉死亡各补 1 次 */
    public static final String TAG_FREE_RESCUE = "jiuwei:free_rescue";
    public static final int STARTER_FREE_RESCUE = 1;
    public static final int SELF_RESCUE_TICKS = 100;
    /** 自救按住心跳到期：40 tick（2 秒）没有新心跳就当松手了 */
    public static final int SELF_HOLD_TICKS = 40;
    /** 这次死亡是"主动放弃"的：快速复苏不许顶掉它（否则服务端复活、客户端卡在死亡界面） */
    public static final String TAG_GAVE_UP = "jiuwei:gave_up";

    /** 九尾吟唱复活：最多存 5 次；每用一次隔 10 秒才能再用；每 60 秒回充 1 次 */
    public static final String TAG_CHANT_CHARGES = "jiuwei:fox_chant_charges";
    public static final String TAG_CHANT_NEXT = "jiuwei:fox_chant_next";
    public static final String TAG_CHANT_RECHARGE = "jiuwei:fox_chant_recharge";
    /** 死过一次、还没把血补回来（用于第三方模组原地复活） */
    public static final String TAG_PENDING_REVIVE = "jiuwei:pending_revive";
    /** 死亡时刻（gameTime）：复活兜底要等一会儿再动手，避免把"刚死还没结算完"当成"被救回来了" */
    public static final String TAG_PENDING_SINCE = "jiuwei:pending_since";
    public static final int CHANT_MAX = 5;
    public static final long CHANT_GAP = 200L;
    public static final long CHANT_RECHARGE = 1200L;
    private Downed() {}

    public static boolean isDowned(ServerPlayer player) {
        return player.getPersistentData().getBoolean(TAG_DOWNED);
    }

    public static void enter(ServerPlayer player) {
        CompoundTag data = player.getPersistentData();
        if (data.getBoolean(TAG_DOWNED)) {
            return;
        }
        data.putBoolean(TAG_DOWNED, true);
        data.remove(TAG_GAVE_UP);
        data.putLong(TAG_START, clock(player));
        data.putInt(TAG_PROGRESS, 0);
        data.remove(TAG_FOX_CHANT);
        player.setHealth(1.0F);
        player.setPose(Pose.SWIMMING);
        applyDebuff(player);
        player.displayClientMessage(Component.literal("你已倒地 · Q 求救 / C 放弃"
                        + (canSelfRescue(player) ? " / X 自救" : "") + "）")
                .withStyle(ChatFormatting.RED), false);
        // 倒地第一帧就要把状态推给客户端，否则客户端不知道自己倒了，
        // 底部条不画、X 也被当成普通按键吃掉（玩家看到的就是"按 X 没反应"）
        sync(player);
    }

    public static void revive(ServerPlayer player, float healthFraction) {
        if (!isDowned(player)) {
            return;
        }
        CompoundTag data = player.getPersistentData();
        data.remove(TAG_DOWNED);
        data.remove(TAG_START);
        data.remove(TAG_PROGRESS);
        data.remove(TAG_FOX_CHANT);
        data.remove(TAG_GAVE_UP);
        player.removeEffect(MobEffects.MOVEMENT_SLOWDOWN);
        player.removeEffect(MobEffects.DIG_SLOWDOWN);
        player.removeEffect(MobEffects.WEAKNESS);
        player.setPose(Pose.STANDING);
        player.setHealth(Math.max(2.0F, player.getMaxHealth() * healthFraction));
        player.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 100, 2, false, false));
        player.displayClientMessage(Component.literal("已恢复行动 · 生命 "
                + (int) player.getHealth() + "/" + (int) player.getMaxHealth())
                .withStyle(ChatFormatting.GREEN), false);
        sync(player);
    }

    /** 放弃：直接按正常死亡流程走 */
    public static void giveUp(ServerPlayer player) {
        if (!isDowned(player)) {
            return;
        }
        CompoundTag data = player.getPersistentData();
        data.putBoolean(TAG_DOWNED, false);
        data.remove(TAG_START);
        data.remove(TAG_PROGRESS);
        data.remove(TAG_FOX_CHANT);
        data.remove(TAG_SELF_RESCUE);
        data.putBoolean(TAG_GAVE_UP, true);
        player.setPose(Pose.STANDING);
        com.mojang.logging.LogUtils.getLogger().info("[放弃] {} 长按 3 秒完成 -> 放弃救援",
                player.getName().getString());
        player.displayClientMessage(Component.literal("你放弃了这次救援").withStyle(ChatFormatting.DARK_RED), false);
        sync(player);
        // 关键：血必须真的归零再死（详见 killForReal），否则会变成"1 点血的活死人"，
        // 原版重生按钮/第三方死亡界面会把这种半死状态直接唤醒，还不发 PlayerRespawnEvent
        killForReal(player);
    }

    /** 这次死亡是不是玩家主动放弃的（放弃就是真死，不许快速复苏顶掉） */
    public static boolean gaveUp(ServerPlayer player) {
        return player.getPersistentData().getBoolean(TAG_GAVE_UP);
    }

    /** 重生时强制清干净：倒地标记、吟唱进度、游泳姿态全复位（否则会卡在死亡界面/一直游着） */
    public static void resetOnRespawn(ServerPlayer player) {
        CompoundTag data = player.getPersistentData();
        // 吟唱不再发复活锚点；顺手把老版本残留的锚点清掉，免得重生后被拉回上次吟唱的位置
        LinkState.consumeReviveAnchor(player);
        data.putBoolean(TAG_DOWNED, false);
        data.remove(TAG_START);
        data.remove(TAG_PROGRESS);
        data.remove(TAG_FOX_CHANT);
        data.remove(TAG_GAVE_UP);
        data.remove(TAG_SELF_RESCUE);
        // 走正常重生流程的话，兜底标记在这里就消费掉，别让 tickReviveRecovery 再补一遍
        data.remove(TAG_PENDING_REVIVE);
        data.remove(TAG_PENDING_SINCE);
        if (player.getPose() != Pose.STANDING) {
            player.setPose(Pose.STANDING);
        }
        if (player.isAlive() && player.getHealth() < 2.0F) {
            player.setHealth(2.0F);
        }
        sync(player);
    }

    /**
     * 真死：必须先把血归零再 die()。
     * 直接 die() 不改血量，尸体会带着 1 点血"死"掉 —— 原版重生按钮 / 第三方死亡界面
     * 会把这种"半死"的玩家唤醒成站着但只剩 1 点血的活人，且不发 PlayerRespawnEvent。
     */
    public static void killForReal(ServerPlayer player) {
        // 真死这一下把复活锚点清干净：不然后面重生回来还留着旧坐标
        LinkState.consumeReviveAnchor(player);
        if (player.isAlive() || player.getHealth() > 0.0F) {
            player.setHealth(0.0F);
        }
        player.die(player.damageSources().generic());
    }

    /** 玩家真死了：记一笔，等他活过来补血 */
    public static void markDeath(ServerPlayer player) {
        player.getPersistentData().putBoolean(TAG_PENDING_REVIVE, true);
        player.getPersistentData().putLong(TAG_PENDING_SINCE, clock(player));
    }

    /**
     * 复活兜底（每 tick 由服务端调用，不依赖 PlayerRespawnEvent）。
     * 《虚假的治疗》(Desiderio) 这类模组是把玩家"原地救回来"，不会发重生事件，
     * 结果九尾这边的复活兜底永远不执行 —— 玩家点完重生，血条就停在倒地时的 1 滴。
     */
    public static void tickReviveRecovery(ServerPlayer player) {
        CompoundTag data = player.getPersistentData();
        if (!data.getBoolean(TAG_PENDING_REVIVE)) {
            return;
        }
        // 守卫只认一个硬事实：血量 > 0 就是被救回来了。
        // 之前这里还判 isAlive() / isDeadOrDying()，而第三方模组原地复活时这两个
        // 会一直说"还在死着"（deathTime 不清 / pose 还是 DEAD），结果兜底永远不执行，
        // 玩家点完重生血条停在 1 点、生命上限加成也丢了。
        float hp = player.getHealth();
        if (hp <= 0.0F) {
            if (player.tickCount % 40 == 0) {
                com.mojang.logging.LogUtils.getLogger().info(
                        "[复活] 等待中：{} 血量 {}/{} · alive={} · dying={} · deathTime={} · pose={}",
                        player.getName().getString(), (int) hp, (int) player.getMaxHealth(),
                        player.isAlive(), player.isDeadOrDying(), player.deathTime, player.getPose());
            }
            return;
        }
        // 刚死的那 1 秒别动手：等死亡结算稳定（我们自己的死是血归零，不会走到这里；
        // 只有第三方模组把人"原地救回来"才会出现"有血"的状态）
        long passed = clock(player) - data.getLong(TAG_PENDING_SINCE);
        if (passed < 20) {
            return;
        }
        data.remove(TAG_PENDING_REVIVE);
        data.remove(TAG_PENDING_SINCE);
        // 先把属性补齐：不走 PlayerRespawnEvent 的复活（Desiderio / 原地救回）不会触发 onRespawn，
        // 链接的生命上限加成（20 -> 100）就丢了，HUD 上会看到"1/86"这种怪数
        try {
            LinkState.syncModifiers(player);
        } catch (Throwable t) {
            com.mojang.logging.LogUtils.getLogger().warn("[复活] 属性补齐失败：{}", t.toString());
        }
        try {
            ArmorPlates.applyMaxHealthModifier(player);
        } catch (Throwable t) {
            com.mojang.logging.LogUtils.getLogger().warn("[复活] 护甲板上限失败：{}", t.toString());
        }
        try {
            LowHpGuard.reset(player);
        } catch (Throwable ignored) {
        }
        if (isDowned(player)) {
            // 又被打倒了：交给倒地流程，别在这里回血
            return;
        }
        float before = player.getHealth();
        float want = player.getMaxHealth() * 0.5F;
        if (before < want) {
            player.setHealth(want);
        }
        // 每条命至少 1 次免费自救（以前死后清零又不补，重生后按 X 永远"没反应"）
        setFreeRescue(player, Math.max(1, freeRescueLeft(player)));
        resetOnRespawn(player);
        sync(player);
        com.mojang.logging.LogUtils.getLogger().info(
                "[复活] 血量 {} -> {}/{} · 免费自救 {} 次 · 位置 {}",
                (int) before, (int) player.getHealth(), (int) player.getMaxHealth(),
                freeRescueLeft(player), player.blockPosition());
    }

    /** 求救：只喊自己队的人（计分板队伍 / config/jiuwei-squad.txt 白名单），字幕 + 聊天各一条 */
    public static void callForHelp(ServerPlayer player) {
        if (!isDowned(player)) {
            return;
        }
        String name = player.getName().getString();
        String pos = "(" + (int) player.getX() + ", " + (int) player.getY() + ", " + (int) player.getZ() + ")";
        int told = 0;
        for (ServerPlayer other : player.level().getServer().getPlayerList().getPlayers()) {
            if (other == player || isDowned(other) || !Squad.sameSquad(player, other)) {
                continue;
            }
            told++;
            // 屏幕中间的大字幕（COD 那种"监视者"播报）
            other.displayClientMessage(Component.literal(
                    "监视者：" + name + " 需要你的救援位置在" + pos).withStyle(ChatFormatting.AQUA), true);
            // 同时留一条在聊天栏，翻记录还能找到坐标
            other.sendSystemMessage(Component.literal(
                    "监视者：" + name + " 需要你的救援位置在" + pos).withStyle(ChatFormatting.AQUA));
        }
        player.displayClientMessage(Component.literal("已发出求救：" + pos
                + (told == 0 ? " · 你还没有队友在线" : " · 已通知 " + told + " 名队友"))
                .withStyle(ChatFormatting.YELLOW), false);
        player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.VILLAGER_CELEBRATE,
                SoundSource.PLAYERS, 1.0F, 0.6F);
    }

    /** 自救：从背包里找一个自救包，用完回 50% 血 */
    /** 免费自救还剩几次（从没写过 = 开局送的那 1 次） */
    public static int freeRescueLeft(ServerPlayer player) {
        CompoundTag data = player.getPersistentData();
        return data.contains(TAG_FREE_RESCUE)
                ? Math.max(0, data.getInt(TAG_FREE_RESCUE)) : STARTER_FREE_RESCUE;
    }

    public static void setFreeRescue(ServerPlayer player, int value) {
        player.getPersistentData().putInt(TAG_FREE_RESCUE, Math.max(0, value));
        sync(player);
    }

    /** 能不能自救：有免费次数，或者背包里有自救包 */
    public static boolean canSelfRescue(ServerPlayer player) {
        return freeRescueLeft(player) > 0
                || com.ziyete.jiuwei.item.SelfRescueKitItem.hasKit(player);
    }

    /** 自救：长按 X（按住不放），读条 5 秒，松手立刻中断 */
    public static void selfRescue(ServerPlayer player) {
        if (!isDowned(player)) {
            player.displayClientMessage(Component.literal("你还没倒地，不用自救").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        CompoundTag data = player.getPersistentData();
        // 已经在读条：这次当作按住心跳，续上到期时间（松手 2 秒没有心跳就中断）
        if (data.getInt(TAG_SELF_RESCUE) > 0) {
            data.putLong(TAG_SELF_HOLD, clock(player) + SELF_HOLD_TICKS);
            return;
        }
        int free = freeRescueLeft(player);
        int kits = com.ziyete.jiuwei.item.SelfRescueKitItem.countKit(player);
        if (free <= 0 && kits <= 0) {
            player.displayClientMessage(Component.literal("没有自救了：免费次数 0，背包里也没有自救包")
                    .withStyle(ChatFormatting.RED), true);
            return;
        }
        data.putInt(TAG_SELF_RESCUE, SELF_RESCUE_TICKS);
        // 先把这次用哪个记下来，读条期间数量变化也不会导致白读完
        data.putInt(TAG_SELF_PAY, free > 0 ? 1 : 2);
        data.putLong(TAG_SELF_HOLD, clock(player) + SELF_HOLD_TICKS);
        player.displayClientMessage(Component.literal("按住 X 自救（5 秒）· "
                + (free > 0 ? "使用免费次数，还剩 " + (free - 1) + " 次" : "消耗自救包 ×1，还剩 " + (kits - 1) + " 个")
                + " · 松手就停")
                .withStyle(ChatFormatting.BLUE), true);
        sync(player);
    }

    /** 松手：立刻中断自救读条，消耗的东西不扣 */
    public static void releaseSelfRescue(ServerPlayer player) {
        CompoundTag data = player.getPersistentData();
        data.remove(TAG_SELF_HOLD);
        if (data.getInt(TAG_SELF_RESCUE) > 0) {
            data.remove(TAG_SELF_RESCUE);
            data.remove(TAG_SELF_PAY);
            player.displayClientMessage(Component.literal("松手了，自救中断").withStyle(ChatFormatting.GRAY), true);
            sync(player);
        }
    }
    public static int secondsLeft(ServerPlayer player) {
        CompoundTag data = player.getPersistentData();
        return (int) Math.max(0, (BLEED_TICKS - (clock(player) - data.getLong(TAG_START))) / 20);
    }

    /**
     * 0.6.16：倒地期间被「敌方玩家阵营」命中 → 不掉血，只扣可救援窗口。
     *
     * @param ticks  要扣掉的 tick 数（由武器类别决定，见 WeaponClass）
     * @param byName 打你的人名字（提示用）
     * @return 扣完还剩几秒；已经扣空返回 0
     */
    public static int shortenWindow(ServerPlayer player, int ticks, String byName) {
        if (!isDowned(player)) {
            return secondsLeft(player);
        }
        CompoundTag data = player.getPersistentData();
        int cut = Math.max(20, ticks);
        // 窗口 = BLEED_TICKS - (now - TAG_START)，把起点往前挪就是扣秒
        data.putLong(TAG_START, data.getLong(TAG_START) - cut);
        int left = secondsLeft(player);
        if (left <= 0) {
            // 扣到 0 立即真死，不留 1 秒保底
            data.putBoolean(TAG_DOWNED, false);
            data.remove(TAG_FOX_CHANT);
            player.setPose(Pose.STANDING);
            player.displayClientMessage(Component.literal("救援窗口被 " + byName + " 打空")
                    .withStyle(ChatFormatting.DARK_RED), false);
            sync(player);
            killForReal(player);
            return 0;
        }
        player.displayClientMessage(Component.literal("被 " + byName + " 打中 · 救援窗口 -"
                        + (cut / 20) + " 秒，剩 " + left + " 秒")
                .withStyle(ChatFormatting.DARK_RED), true);
        sync(player);
        com.mojang.logging.LogUtils.getLogger().info("[倒地] {} 被 {} 扣掉 {} 秒救援窗口，剩 {} 秒",
                player.getName().getString(), byName, cut / 20, left);
        return left;
    }

    public static float rescueProgress(ServerPlayer player) {
        return Math.min(1.0F, player.getPersistentData().getInt(TAG_PROGRESS) / (float) RESCUE_FULL);
    }

    public static void sync(ServerPlayer player) {
        boolean downed = isDowned(player);
        CompoundTag data = player.getPersistentData();
        com.ziyete.jiuwei.network.JiuweiNetwork.sendDowned(player, downed,
                downed ? secondsLeft(player) : 0,
                canSelfRescue(player),
                downed ? data.getInt(TAG_SELF_RESCUE) : 0,
                freeRescueLeft(player),
                com.ziyete.jiuwei.item.SelfRescueKitItem.countKit(player));
    }

    /** 每 tick 由服务端调用 */
    public static void tick(ServerPlayer player) {
        if (!isDowned(player)) {
            return;
        }
        // 已经死透：倒地逻辑立刻停手，绝不能再给他回血（回血会让服务端认为没死、重生卡界面）
        if (!player.isAlive() || player.isDeadOrDying() || player.getHealth() <= 0.0F) {
            return;
        }
        CompoundTag data = player.getPersistentData();
        if (player.getHealth() > 1.0F) {
            player.setHealth(1.0F);
        }
        if (player.getPose() != Pose.SWIMMING) {
            player.setPose(Pose.SWIMMING);
        }
        if (player.tickCount % 40 == 0) {
            applyDebuff(player);
        }
        long start = data.getLong(TAG_START);
        // 统一走主世界时间轴：换维度时各 level 的 gameTime 不一样，
        // 直接相减会瞬间算出"已经流了几十分钟血"→ 当场诈死
        long nowGame = clock(player);
        if (start > nowGame) {
            data.putLong(TAG_START, nowGame);
            start = nowGame;
        }
        long passed = nowGame - start;

        // 自救读条：长按 X 5 秒，松手就中断（服务端靠 40 tick 心跳判定还在不在按）
        int selfRescue = data.getInt(TAG_SELF_RESCUE);
        if (selfRescue > 0) {
            if (nowGame > data.getLong(TAG_SELF_HOLD)) {
                data.remove(TAG_SELF_RESCUE);
                data.remove(TAG_SELF_PAY);
                data.remove(TAG_SELF_HOLD);
                player.displayClientMessage(Component.literal("松手了，自救中断").withStyle(ChatFormatting.GRAY), true);
                sync(player);
                return;
            }
            selfRescue--;
            data.putInt(TAG_SELF_RESCUE, selfRescue);
            if (player.tickCount % 10 == 0) {
                sync(player);
            }
            if (selfRescue <= 0) {
                data.remove(TAG_SELF_RESCUE);
                data.remove(TAG_SELF_HOLD);
                int pay = data.contains(TAG_SELF_PAY) ? data.getInt(TAG_SELF_PAY) : 1;
                data.remove(TAG_SELF_PAY);
                boolean canFree = freeRescueLeft(player) > 0;
                boolean canKit = com.ziyete.jiuwei.item.SelfRescueKitItem.hasKit(player);
                boolean paid = (pay == 1 ? (canFree || canKit) : (canKit || canFree))
                        || canFree || canKit;
                if (paid) {
                    if (pay == 1 && canFree) {
                        setFreeRescue(player, freeRescueLeft(player) - 1);
                        player.displayClientMessage(Component.literal("已使用免费自救机会（剩余 "
                                + freeRescueLeft(player) + " 次）").withStyle(ChatFormatting.AQUA), true);
                    } else if (pay == 2 && canKit) {
                        com.ziyete.jiuwei.item.SelfRescueKitItem.consumeKit(player);
                        player.displayClientMessage(Component.literal("已用掉 1 个自救包（还剩 "
                                + com.ziyete.jiuwei.item.SelfRescueKitItem.countKit(player) + " 个）")
                                .withStyle(ChatFormatting.AQUA), true);
                    } else if (canFree) {
                        setFreeRescue(player, freeRescueLeft(player) - 1);
                    } else {
                        com.ziyete.jiuwei.item.SelfRescueKitItem.consumeKit(player);
                    }
                    revive(player, 0.5F);
                    player.serverLevel().playSound(null, player.blockPosition(),
                            SoundEvents.ARMOR_EQUIP_LEATHER, SoundSource.PLAYERS, 0.9F, 1.2F);
                } else {
                    player.displayClientMessage(Component.literal("自救失败：没有自救包了")
                            .withStyle(ChatFormatting.RED), true);
                }
            }
            return;
        }

        // 九尾支援
        tickFoxSupport(player, data);

        // 其他玩家救援：必须准星对着他 + 3 格内 + 一直按 F（见 RescueHold）
        ServerPlayer rescuer = findRescuer(player);
        boolean wolfRescuing = rescuer == null && wolfCanRescue(player);
        int progress = data.getInt(TAG_PROGRESS);
        if (rescuer != null) {
            boolean fast = hasFastRescue(rescuer);
            progress += fast ? FAST_RESCUE_STEP : RESCUE_STEP;
            data.putInt(TAG_PROGRESS, progress);
            // 读条 UI：服务端把真实进度发给"正在救人的那位"，屏幕中央画绿条（客户端 0.6 秒没新包就自动收条）
            if (rescuer.tickCount % 5 == 0) {
                com.ziyete.jiuwei.network.JiuweiNetwork.sendRescueBar(rescuer,
                        Math.min(1.0F, progress / (float) RESCUE_FULL),
                        player.getName().getString(), fast);
            }
        } else if (wolfRescuing) {
            // 霜风狼救援：不走吟唱，走到身边按玩家同一套读秒（RESCUE_STEP / RESCUE_FULL）
            progress += RESCUE_STEP;
            data.putInt(TAG_PROGRESS, progress);
            // 倒地的人自己也要看见读条：进度条复用救人那条 UI，名字写"霜风狼"
            if (player.tickCount % 5 == 0) {
                com.ziyete.jiuwei.network.JiuweiNetwork.sendRescueBar(player,
                        Math.min(1.0F, progress / (float) RESCUE_FULL), "霜风狼", false);
            }
            if (player.tickCount % 10 == 0 && player.level() instanceof net.minecraft.server.level.ServerLevel level) {
                level.playSound(null, player.blockPosition(), SoundEvents.WOLF_AMBIENT,
                        net.minecraft.sounds.SoundSource.PLAYERS, 0.7F, 1.4F);
                level.sendParticles(net.minecraft.core.particles.ParticleTypes.SNOWFLAKE,
                        player.getX(), player.getY() + 0.4D, player.getZ(), 10, 0.3D, 0.2D, 0.3D, 0.02D);
            }
        } else if (progress > 0) {
            data.putInt(TAG_PROGRESS, Math.max(0, progress - 4));
        }
        if (progress >= RESCUE_FULL) {
            revive(player, 0.4F);
            return;
        }

        if (passed >= BLEED_TICKS) {
            data.putBoolean(TAG_DOWNED, false);
            data.remove(TAG_FOX_CHANT);
            player.setPose(Pose.STANDING);
            player.displayClientMessage(Component.literal("没有人来救你").withStyle(ChatFormatting.DARK_RED), false);
            sync(player);
            killForReal(player);
            return;
        }

        if (player.tickCount % 20 == 0) {
            String hint = "倒地 " + secondsLeft(player) + "s · "
                    + (progress > 0 ? "救援中 " + (int) (rescueProgress(player) * 100) + "%" : "等待救援");
            player.displayClientMessage(Component.literal(hint).withStyle(
                    progress > 0 ? ChatFormatting.GREEN : ChatFormatting.RED), true);
            sync(player);
        }
    }

    /**
     * 霜风狼能不能开始救：狼在身边 3 格内，且它手上没有还没打死的目标。
     * 击杀完当前目标就立刻转入救援（不再要求 16 格内清空，否则永远等不到"开始救"）。
     */
    private static boolean wolfCanRescue(ServerPlayer player) {
        com.ziyete.jiuwei.entity.FrostwolfEntity wolf = FrostwolfLink.findBound(player);
        if (wolf == null || !wolf.isAlive() || wolf.isInvisible()) {
            return false;   // 合体态（收进身上）不救
        }
        if (wolf.distanceTo(player) > 3.0D) {
            return false;
        }
        LivingEntity chasing = wolf.getTarget();
        return chasing == null || !chasing.isAlive() || chasing == player;
    }

    /** 统一走主世界时间轴：换维度时 gameTime 不跳变 */
    private static long clock(ServerPlayer player) {        return player.getServer() == null ? player.level().getGameTime()
                : player.getServer().overworld().getGameTime();
    }

    /** 每 tick 调用（不倒地也要跑）：60 秒回 1 次吟唱储备，最多 5 次 */
    public static void tickChantCharges(ServerPlayer player) {
        CompoundTag data = player.getPersistentData();
        if (!data.contains(TAG_CHANT_CHARGES)) {
            data.putInt(TAG_CHANT_CHARGES, CHANT_MAX);
            return;
        }
        int charges = data.getInt(TAG_CHANT_CHARGES);
        if (charges >= CHANT_MAX) {
            data.remove(TAG_CHANT_RECHARGE);
            return;
        }
        long now = clock(player);
        if (!data.contains(TAG_CHANT_RECHARGE)) {
            data.putLong(TAG_CHANT_RECHARGE, now + CHANT_RECHARGE);
            return;
        }
        if (now >= data.getLong(TAG_CHANT_RECHARGE)) {
            data.putInt(TAG_CHANT_CHARGES, charges + 1);
            data.remove(TAG_CHANT_RECHARGE);
        }
    }

    /** 还剩几次吟唱储备 */
    public static int chantCharges(ServerPlayer player) {
        CompoundTag data = player.getPersistentData();
        return data.contains(TAG_CHANT_CHARGES) ? data.getInt(TAG_CHANT_CHARGES) : CHANT_MAX;
    }

    /** 现在能不能吟唱：-1 = 没储备了，0 = 可以，>0 = 还要等几秒 */
    public static int chantWaitSeconds(ServerPlayer player) {
        if (chantCharges(player) <= 0) {
            return -1;
        }
        long now = clock(player);
        long next = player.getPersistentData().getLong(TAG_CHANT_NEXT);
        return next > now ? (int) Math.ceil((next - now) / 20.0D) : 0;
    }

    /** 吟唱真正生效才扣储备，并记下 10 秒间隔 */
    private static void consumeChant(ServerPlayer player) {
        CompoundTag data = player.getPersistentData();
        data.putInt(TAG_CHANT_CHARGES, Math.max(0, chantCharges(player) - 1));
        long now = clock(player);
        data.putLong(TAG_CHANT_NEXT, now + CHANT_GAP);
        if (!data.contains(TAG_CHANT_RECHARGE)) {
            data.putLong(TAG_CHANT_RECHARGE, now + CHANT_RECHARGE);
        }
    }

    /** 九尾支援：先清 10 格内怪，清完传送到主人身边吟唱，结束后拉起周围所有倒地玩家 */
    /** 九尾支援：先把怪清干净，清完立刻飞到主人身边吟唱，吟唱结束拉起周围所有倒地玩家 */
    private static void tickFoxSupport(ServerPlayer player, CompoundTag data) {
        JiuweiFoxEntity fox = findFox(player);
        if (fox == null) {
            data.remove(TAG_FOX_CHANT);
            return;
        }
        if (!fox.isOwnedBy(player)) {
            data.remove(TAG_FOX_CHANT);
            return;
        }
        // 1) 正在咬的那只不算完：九尾会先把当前目标 A 打死，期间不被旁边 B/C/D 拉走目标，
        //    也不开唱。A 一倒（target 变空），下一 tick 立刻进入传送+吟唱流程。
        //    兜底：倒地超过 12 秒还在追人（目标跑了/卡住），强制放掉目标开唱，别让玩家干等。
        if (data.getInt(TAG_FOX_CHANT) <= 0) {
            long downFor = clock(player) - data.getLong(TAG_START);
            LivingEntity busy = fox.getTarget();
            boolean stillFighting = busy != null && busy.isAlive() && busy != player;
            if (stillFighting && downFor >= 240L) {
                fox.setTarget(null);
                stillFighting = false;
            }
            if (stillFighting) {
                // 目标离主人太远（追出去老远）：先回到主人 10 格附近继续打，别丢下倒地的玩家
                if (fox.distanceTo(player) > 24.0D) {
                    fox.teleportNear(player, 10.0D);
                }
                return;
            }
        }
        // 2) 怪清完了：立刻落到主人身边（保持 4.5 格，不叠在主人身上）
        if (fox.distanceTo(player) > FOX_GUARD_RANGE) {
            fox.teleportNear(player, FOX_GUARD_RANGE);
            if (player.level() instanceof ServerLevel level) {
                level.sendParticles(net.minecraft.core.particles.ParticleTypes.PORTAL,
                        player.getX(), player.getY() + 0.8D, player.getZ(), 30, 0.3D, 0.5D, 0.3D, 0.12D);
            }
        }
        int chant = data.getInt(TAG_FOX_CHANT);
        if (chant <= 0) {
            int wait = chantWaitSeconds(player);
            if (wait < 0) {
                if (player.tickCount % 40 == 0) {
                    player.displayClientMessage(Component.literal(
                            "九尾的吟唱储备用完了（每 60 秒回 1 次，最多 5 次）")
                            .withStyle(ChatFormatting.GRAY), true);
                }
                return;
            }
            if (wait > 0) {
                if (player.tickCount % 40 == 0) {
                    player.displayClientMessage(Component.literal("九尾吟唱冷却中 · 还要 " + wait + " 秒")
                            .withStyle(ChatFormatting.GRAY), true);
                }
                return;
            }
            data.putInt(TAG_FOX_CHANT, FOX_CHANT_TICKS);
            com.mojang.logging.LogUtils.getLogger().info("[九尾吟唱] 开始吟唱 · 主人={} · 储备={}",
                    player.getName().getString(), chantCharges(player));
            if (player.level() instanceof ServerLevel level) {
                level.sendParticles(net.minecraft.core.particles.ParticleTypes.TOTEM_OF_UNDYING,
                        player.getX(), player.getY() + 0.6D, player.getZ(), 20, 0.4D, 0.4D, 0.4D, 0.05D);
            }
            player.displayClientMessage(Component.literal("九尾吟唱复活中……（储备 "
                            + chantCharges(player) + " 次）")
                    .withStyle(ChatFormatting.LIGHT_PURPLE), true);
            return;
        }
        chant--;
        data.putInt(TAG_FOX_CHANT, chant);
        // 吟唱读条：每 10 tick 一次音效 + 法术粒子，玩家能听见看见"九尾在唱"
        if (chant % 10 == 0 && player.level() instanceof ServerLevel level) {
            double cx = fox != null ? fox.getX() : player.getX();
            double cy = fox != null ? fox.getY() + 0.9D : player.getY() + 0.9D;
            double cz = fox != null ? fox.getZ() : player.getZ();
            level.playSound(null, net.minecraft.core.BlockPos.containing(cx, cy, cz),
                    net.minecraft.sounds.SoundEvents.ENCHANTMENT_TABLE_USE,
                    SoundSource.PLAYERS, 0.7F, 0.75F + 0.1F * ((FOX_CHANT_TICKS - chant) / 20 % 3));
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.ENCHANT,
                    cx, cy, cz, 18, 0.45D, 0.6D, 0.45D, 0.35D);
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.END_ROD,
                    cx, cy, cz, 6, 0.3D, 0.4D, 0.3D, 0.02D);
        }
        if (chant > 0) {
            return;
        }
        // 3) 吟唱完成：扣一次储备，拉起范围内所有倒地玩家
        consumeChant(player);
        com.mojang.logging.LogUtils.getLogger().info("[九尾吟唱] 吟唱完成，拉起范围内倒地玩家 · 主人={} · 储备={}",
                player.getName().getString(), chantCharges(player));
        // 先把自己拉起来（吟唱是主人自己触发的，别因为距离判定漏掉自己）
        if (isDowned(player)) {
            revive(player, 0.5F);
        }
        List<ServerPlayer> players = player.level().getServer().getPlayerList().getPlayers();
        PlayerTeam myTeam = SquadTeams.teamOf(player);
        for (ServerPlayer other : players) {
            if (other != player && isDowned(other) && other.level() == player.level()
                    && other.distanceTo(player) <= FOX_REVIVE_RANGE
                    && myTeam != null && SquadTeams.teamOf(other) == myTeam) {
                revive(other, 0.5F);
            }
        }
        if (player.level() instanceof ServerLevel level) {
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.TOTEM_OF_UNDYING,
                    player.getX(), player.getY() + 1.0D, player.getZ(), 80, 1.0D, 1.0D, 1.0D, 0.3D);
            level.playSound(null, player.blockPosition(), SoundEvents.BEACON_ACTIVATE,
                    SoundSource.PLAYERS, 1.2F, 1.4F);
        }
        player.displayClientMessage(Component.literal("九尾把你拉了起来 · 剩余储备 " + chantCharges(player) + " 次")
                .withStyle(ChatFormatting.GOLD), false);
    }

    /** 九尾刚放倒最后一只怪：立刻飞到主人 5 格范围内，开始守尸吟唱 */
    public static void recallFoxToOwner(JiuweiFoxEntity fox, ServerPlayer owner) {
        if (fox == null || !fox.isAlive() || owner == null) {
            return;
        }
        fox.setTarget(null);
        if (fox.distanceTo(owner) > FOX_GUARD_RANGE) {
            fox.teleportNear(owner, FOX_GUARD_RANGE);
        } else {
            fox.getNavigation().stop();
        }
    }

    private static JiuweiFoxEntity findFox(ServerPlayer player) {
        if (!(player.level() instanceof ServerLevel level)) {
        JiuweiFoxEntity bound = com.ziyete.jiuwei.link.FoxFollow.peek(player);
        if (bound != null && bound.isAlive()) {
            return bound;
        }
            return null;
        }
        List<JiuweiFoxEntity> foxes = level.getEntitiesOfClass(JiuweiFoxEntity.class,
                player.getBoundingBox().inflate(256.0D),
                fox -> fox.isAlive() && fox.isTame() && fox.isOwnedBy(player));
        return foxes.isEmpty() ? null : foxes.get(0);
    }

    private static LivingEntity nearestEnemy(ServerPlayer player, double range) {
        LivingEntity best = null;
        double bestDist = range * range;
        for (LivingEntity candidate : player.level().getEntitiesOfClass(LivingEntity.class,
                player.getBoundingBox().inflate(range))) {
            if (candidate == player || candidate instanceof ServerPlayer) {
                continue;
            }
            if (!(candidate instanceof Monster) && !HorrorMobs.isHostileish(candidate)) {
                continue;
            }
            if (!candidate.isAlive()) {
                continue;
            }
            double d = candidate.distanceToSqr(player);
            if (d < bestDist) {
                bestDist = d;
                best = candidate;
            }
        }
        return best;
    }

    /** 九尾周围还有没有没清掉的怪（主人 10 格之外、它自己正在打的也算） */
    private static LivingEntity nearestEnemyNear(JiuweiFoxEntity fox, double range, ServerPlayer owner) {
        LivingEntity best = null;
        double bestDist = range * range;
        for (LivingEntity candidate : fox.level().getEntitiesOfClass(LivingEntity.class,
                fox.getBoundingBox().inflate(range))) {
            if (candidate == fox || candidate == owner || candidate instanceof ServerPlayer) {
                continue;
            }
            if (!(candidate instanceof Monster) && !HorrorMobs.isHostileish(candidate)) {
                continue;
            }
            if (!candidate.isAlive()) {
                continue;
            }
            // 只认"正在咬人或咬九尾"的怪：远处晃荡的怪不再打断吟唱，不然这包里的怪永远清不完
            LivingEntity tgt = (candidate instanceof net.minecraft.world.entity.Mob m) ? m.getTarget() : null;
            if (tgt != null && tgt != owner && tgt != fox) {
                continue;
            }
            if (tgt == null && candidate.distanceToSqr(fox) > 9.0D) {
                continue;
            }
            double d = candidate.distanceToSqr(fox);
            if (d < bestDist) {
                bestDist = d;
                best = candidate;
            }
        }
        return best;
    }

    private static boolean hasFastRescue(ServerPlayer rescuer) {
        return com.ziyete.jiuwei.item.QuickBooks.hasQuickRescue(rescuer);
    }

    /**
     * 正在救他的人：站旁边不算，必须准星对着 + 3 格内 + 按住 F（RescueHold 里判定）。
     * 有快速救援附魔的优先算他（2 秒 vs 5 秒）。
     */
    private static ServerPlayer findRescuer(ServerPlayer downed) {
        if (downed.level().getServer() == null) {
            return null;
        }
        ServerPlayer fallback = null;
        for (ServerPlayer other : downed.level().getServer().getPlayerList().getPlayers()) {
            if (other == downed || isDowned(other) || !other.isAlive()) {
                continue;
            }
            if (!RescueHold.isRescuing(other, downed)) {
                continue;
            }
            if (hasFastRescue(other)) {
                return other;
            }
            if (fallback == null) {
                fallback = other;
            }
        }
        return fallback;
    }

    private static void applyDebuff(ServerPlayer player) {
        player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 200, 3, false, false));
        player.addEffect(new MobEffectInstance(MobEffects.DIG_SLOWDOWN, 200, 2, false, false));
        player.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 200, 1, false, false));
    }
}
