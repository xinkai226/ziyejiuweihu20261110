package com.ziyete.jiuwei.link;

import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;

/**
 * 「越战越勇」附魔书：
 * - 30 秒内连杀 3 只敌对生物 -> 立刻回一部分血（上限的 25%）
 * - 接着开 10 秒持续回血窗口，这段时间的回血不消耗饥饿值（普通回血照旧要吃饭）
 * - 同时给 3 秒速度提升
 */
public final class Fervor {

    private static final String TAG_MARK = "jiuwei:book_fervor";
    private static final String TAG_KILLS = "jiuwei:fervor_kills";
    private static final String TAG_LAST_KILL = "jiuwei:fervor_last_kill";
    private static final String TAG_BUFF_UNTIL = "jiuwei:fervor_until";
    /** 窗口期间冻结的饱食度 / 饥饿值（原版自然回血会偷吃饱和，这里补回来） */
    private static final String TAG_SAT_HOLD = "jiuwei:fervor_sat_hold";
    private static final String TAG_FOOD_HOLD = "jiuwei:fervor_food_hold";

    /** 连杀几只触发 */
    public static final int NEEDED_KILLS = 3;
    /** 两次击杀间隔超过 30 秒，计数清零（算重新开打） */
    public static final long KILL_WINDOW_TICKS = 600L;
    /** 持续回血窗口 10 秒 */
    public static final long BUFF_TICKS = 200L;
    /** 速度提升 3 秒 */
    public static final int SPEED_TICKS = 60;
    /** 立刻回复的血量比例（上限的 25%） */
    public static final float BURST_HEAL_RATIO = 0.25F;

    private Fervor() {}

    public static boolean hasBook(ServerPlayer player) {
        return player.getPersistentData().getInt(TAG_MARK) > 0;
    }

    public static void mark(ServerPlayer player) {
        player.getPersistentData().putInt(TAG_MARK, 1);
    }

    public static int killsSinceLast(ServerPlayer player) {
        return player.getPersistentData().getInt(TAG_KILLS);
    }

    public static boolean isBuffActive(ServerPlayer player) {
        CompoundTag data = player.getPersistentData();
        return data.getLong(TAG_BUFF_UNTIL) > player.level().getGameTime();
    }

    /** 打死一只敌对生物时调用（只算玩家自己动手的） */
    public static void onHostileKill(ServerPlayer player) {
        if (!hasBook(player)) {
            return;
        }
        CompoundTag data = player.getPersistentData();
        long now = player.level().getGameTime();
        long last = data.getLong(TAG_LAST_KILL);
        int kills = (last > 0 && now - last <= KILL_WINDOW_TICKS) ? data.getInt(TAG_KILLS) : 0;
        kills++;
        data.putLong(TAG_LAST_KILL, now);
        if (kills >= NEEDED_KILLS) {
            data.putInt(TAG_KILLS, 0);
            trigger(player);
        } else {
            data.putInt(TAG_KILLS, kills);
        }
    }

    private static void trigger(ServerPlayer player) {
        CompoundTag data = player.getPersistentData();
        data.putLong(TAG_BUFF_UNTIL, player.level().getGameTime() + BUFF_TICKS);
        // 窗口期间把饥饿值/饱食度冻住，原版自然回血偷吃的饱和也补回来
        data.putFloat(TAG_SAT_HOLD, player.getFoodData().getSaturationLevel());
        data.putInt(TAG_FOOD_HOLD, player.getFoodData().getFoodLevel());
        // 立刻回一块血（上限的 25%，最少 4 点）
        float burst = Math.max(4.0F, player.getMaxHealth() * BURST_HEAL_RATIO);
        player.setHealth(Math.min(player.getMaxHealth(), player.getHealth() + burst));
        // 3 秒速度提升（速度 II）
        player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, SPEED_TICKS, 1, true, false, false));
        player.displayClientMessage(Component.literal(
                "越战越勇 · 连杀 " + NEEDED_KILLS + " 只：立刻回 " + String.format(java.util.Locale.ROOT, "%.0f", burst)
                        + " 点 + 10 秒持续回血（不吃饥饿）+ 3 秒加速")
                .withStyle(ChatFormatting.GOLD), true);
        if (player.level() instanceof net.minecraft.server.level.ServerLevel level) {
            level.playSound(null, player.blockPosition(), net.minecraft.sounds.SoundEvents.PLAYER_LEVELUP,
                    net.minecraft.sounds.SoundSource.PLAYERS, 0.7F, 1.6F);
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.TOTEM_OF_UNDYING,
                    player.getX(), player.getY() + 1.0D, player.getZ(), 25, 0.4D, 0.6D, 0.4D, 0.15D);
        }
    }

    /** 持续回血窗口：每 5 tick 回 1 点，不扣饥饿值，也不要求脱战 */
    public static void tick(ServerPlayer player) {
        if (player.tickCount % 5 != 0) {
            return;
        }
        CompoundTag data = player.getPersistentData();
        long until = data.getLong(TAG_BUFF_UNTIL);
        if (until <= 0L) {
            return;
        }
        long now = player.level().getGameTime();
        if (now >= until) {
            data.remove(TAG_BUFF_UNTIL);
            data.remove(TAG_SAT_HOLD);
            data.remove(TAG_FOOD_HOLD);
            return;
        }
        // 窗口内不动饥饿值：低于开窗时的水平就补回去
        float satHold = data.getFloat(TAG_SAT_HOLD);
        int foodHold = data.getInt(TAG_FOOD_HOLD);
        net.minecraft.world.food.FoodData food = player.getFoodData();
        if (food.getSaturationLevel() < satHold) {
            food.setSaturation(satHold);
        }
        if (food.getFoodLevel() < foodHold && foodHold > 0) {
            food.setFoodLevel(foodHold);
        }
        if (player.getHealth() >= player.getMaxHealth()) {
            return;
        }
        player.setHealth(Math.min(player.getMaxHealth(), player.getHealth() + 1.0F));
    }
}
