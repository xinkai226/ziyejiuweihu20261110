package com.ziyete.jiuwei.link;

import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/**
 * 九尾补给（准星对着九尾单击 F）：
 * - 护甲板 6 块直接进背包（只给东西，不动身上已充的护甲点数）
 * - 背包里所有 tacz 枪械：弹匣补满 + 备弹补满
 * - 弓 / 弩：箭补到一组（64）
 * - 投掷物（雪球 / 鸡蛋 / 末影珍珠 / 附魔之瓶）各 +2；一个都没有就补 2 个雪球
 */
public final class Supply {

    /** 补给冷却（tick） */
    public static final int COOLDOWN = 600;
    private static final String TAG_CD = "jiuwei:refill_cd";
    private static final int PLATE_COUNT = 6;

    private Supply() {}

    public static int cooldownLeft(ServerPlayer player) {
        long cd = player.getPersistentData().getLong(TAG_CD);
        long now = player.level().getGameTime();
        return (int) Math.max(0, cd - now);
    }

    /** 执行一次补给，返回给玩家看的总结 */
    public static String run(ServerPlayer player) {
        StringBuilder sb = new StringBuilder("补给完成");
        int plates = give(player, JiuweiMod.ARMOR_PLATE.get(), PLATE_COUNT);
        if (plates > 0) {
            sb.append(" · 护甲板 ×").append(plates);
        }
        // 注意：这里不调 ArmorPlates.refill —— 补给只给东西，不替玩家把护甲点数充回满
        StringBuilder gunNote = new StringBuilder();
        int guns = com.ziyete.jiuwei.item.TaczLink.refillAll(player, gunNote);
        if (guns > 0) {
            sb.append(" · 枪械 ").append(guns).append(" 把");
        }
        sb.append(gunNote);
        int arrows = topUpArrows(player);
        if (arrows > 0) {
            sb.append(" · 箭 ×").append(arrows);
        }
        int thrown = topUpThrowables(player);
        if (thrown > 0) {
            sb.append(" · 投掷物 ").append(thrown);
        }
        return sb.toString();
    }

    public static void markUsed(ServerPlayer player) {
        player.getPersistentData().putLong(TAG_CD, player.level().getGameTime() + COOLDOWN);
    }

    /**
     * 走一次完整补给：冷却检查 -> 发东西 -> 动作栏总结 -> 音效/粒子。
     * 对着九尾、九尾行商（F 键），或者对着"九尾补给兵"右键，都走这里。
     */
    public static boolean refillNow(ServerPlayer player, net.minecraft.core.BlockPos at) {
        int cd = cooldownLeft(player);
        if (cd > 0) {
            player.displayClientMessage(net.minecraft.network.chat.Component
                    .literal("补给冷却中 · 还要 " + (cd / 20 + 1) + " 秒")
                    .withStyle(net.minecraft.ChatFormatting.GRAY), true);
            return false;
        }
        markUsed(player);
        String msg = run(player);
        player.displayClientMessage(net.minecraft.network.chat.Component
                .literal(msg).withStyle(net.minecraft.ChatFormatting.AQUA), true);
        if (player.level() instanceof net.minecraft.server.level.ServerLevel level) {
            level.playSound(null, at, net.minecraft.sounds.SoundEvents.ITEM_PICKUP,
                    net.minecraft.sounds.SoundSource.PLAYERS, 0.8F, 1.3F);
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.HAPPY_VILLAGER,
                    player.getX(), player.getY() + 1.0D, player.getZ(), 12, 0.4D, 0.6D, 0.4D, 0.02D);
        }
        return true;
    }

    /** 往背包塞物品，背包满了掉在脚下；返回实际给出的数量 */
    public static int give(ServerPlayer player, Item item, int count) {
        int left = count;
        while (left > 0) {
            int size = Math.min(left, item.getDefaultInstance().getMaxStackSize());
            ItemStack stack = new ItemStack(item, size);
            if (!player.getInventory().add(stack)) {
                player.drop(stack, false);
            }
            left -= size;
        }
        return count;
    }

    private static int topUpArrows(ServerPlayer player) {
        boolean hasRanged = false;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.getItem() instanceof BowItem || stack.getItem() instanceof CrossbowItem) {
                hasRanged = true;
                break;
            }
        }
        if (!hasRanged) {
            return 0;
        }
        int added = 0;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.is(Items.ARROW) && stack.getCount() < 64) {
                added += 64 - stack.getCount();
                stack.setCount(64);
            }
        }
        if (added == 0) {
            boolean hasAny = false;
            for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
                if (player.getInventory().getItem(i).is(Items.ARROW)) {
                    hasAny = true;
                    break;
                }
            }
            if (!hasAny) {
                give(player, Items.ARROW, 64);
                added = 64;
            }
        }
        return added;
    }

    private static int topUpThrowables(ServerPlayer player) {
        List<Item> pool = new ArrayList<>(List.of(Items.SNOWBALL, Items.EGG,
                Items.ENDER_PEARL, Items.EXPERIENCE_BOTTLE));
        int touched = 0;
        boolean any = false;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.isEmpty() || !pool.contains(stack.getItem())) {
                continue;
            }
            any = true;
            int add = Math.min(2, stack.getMaxStackSize() - stack.getCount());
            if (add > 0) {
                stack.grow(add);
                touched++;
            }
        }
        if (!any) {
            // 手上什么投掷物都没有：随机给 2 个雪球
            give(player, Items.SNOWBALL, 2);
            touched = 1;
        }
        return touched;
    }
}
