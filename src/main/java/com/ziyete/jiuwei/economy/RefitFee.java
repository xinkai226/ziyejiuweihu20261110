package com.ziyete.jiuwei.economy;

import com.ziyete.jiuwei.item.TaczShop;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 改装自动计费：每加一个配件扣 500。
 * 玩家在 tacz 自带改枪界面里装、通过我们商店装，两条路都算钱。
 * <p>
 * 做法：每 10 tick 扫一次背包里的 tacz 枪，和上一轮快照比，多出来的件收费；
 * 钱不够就把新装的件卸下来退回背包（原本那件也一起还回去），不让“先装再欠账”。
 * <p>
 * 注意：tacz 装完配件后 NBT 不是立刻写回的（IGun 内部先缓存，下一次保存才落到物品上），
 * 所以商店直装不能只靠“装完立刻拍快照”，否则下一轮还会被当成新装的重复收费 → 收一次、退一次，
 * 玩家看到的就是“装了又没了”。这里加一个 grace 名单：商店直装的那个槽位，下一轮直接认账、不收费。
 */
public final class RefitFee {

    public static final int TICK_STEP = 10;

    /** 玩家 UUID -> (背包槽位号 -> 该枪 6 个槽的配件 ID 快照) */
    private static final Map<UUID, Map<Integer, String[]>> SNAPSHOT = new HashMap<>();
    /** 商店直装过的槽位：下一轮扫到直接认账，不扣第二次钱 */
    private static final Map<UUID, Set<Integer>> GRACE = new HashMap<>();

    private RefitFee() {}

    public static void tick(ServerPlayer player) {
        if (player.tickCount % TICK_STEP != 0) {
            return;
        }
        if (!TaczShop.available()) {
            return;
        }
        UUID id = player.getUUID();
        Map<Integer, String[]> prev = SNAPSHOT.computeIfAbsent(id, k -> new HashMap<>());
        Set<Integer> grace = GRACE.get(id);

        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (TaczShop.gunIdOf(stack) == null) {
                prev.remove(slot);
                continue;
            }
            String[] now = TaczShop.installedIds(stack);
            String[] old = prev.get(slot);
            if (old == null) {
                prev.put(slot, now);
                continue;
            }
            // 商店刚直装过：认账，不收费
            if (grace != null && grace.remove(slot)) {
                prev.put(slot, now);
                continue;
            }
            int added = 0;
            int replaced = 0;
            for (int i = 0; i < now.length; i++) {
                if (now[i] != null && !now[i].equals(old[i])) {
                    if (old[i] == null) {
                        added++;
                    } else {
                        replaced++;
                    }
                }
            }
            if (added == 0 && replaced == 0) {
                prev.put(slot, now);
                continue;
            }
            int fee = (added + replaced) * Wallet.ATTACHMENT_COST;
            if (Wallet.trySpend(player, fee)) {
                player.displayClientMessage(Component.literal("改装费：+" + (added + replaced) + " 件配件 -$" + fee
                        + "（余额 $" + Wallet.get(player) + "）").withStyle(ChatFormatting.AQUA), false);
                prev.put(slot, now);
            } else {
                revert(player, stack, old, now);
                player.displayClientMessage(Component.literal("经济不足：改装 $" + fee
                        + "，新装的配件已卸下退回背包（原配件也还给你了）").withStyle(ChatFormatting.RED), false);
                prev.put(slot, TaczShop.installedIds(stack));
            }
        }
        if (grace != null && grace.isEmpty()) {
            GRACE.remove(id);
        }
    }

    /**
     * 钱不够：把和旧快照不一样的新配件卸下来，配件物品退回背包；
     * 如果原来是别的配件（被新件顶掉了），把原来那件重新造出来还给玩家。
     */
    private static void revert(ServerPlayer player, ItemStack gun, String[] old, String[] now) {
        for (int i = 0; i < now.length; i++) {
            if (now[i] == null || now[i].equals(old[i])) {
                continue;
            }
            // 先把顶上去的新件卸下来，物品退回背包
            ItemStack removed = TaczShop.uninstall(gun, TaczShop.SLOT_NAMES[i]);
            if (removed != null && !removed.isEmpty()) {
                player.getInventory().placeItemBackInInventory(removed);
            }
            // 原来这一槽有配件：把原件补回来
            if (old[i] != null) {
                ItemStack backStack = TaczShop.buildAttachment(
                        net.minecraft.resources.ResourceLocation.tryParse(old[i]));
                if (backStack != null && !backStack.isEmpty()) {
                    player.getInventory().placeItemBackInInventory(backStack);
                }
            }
        }
    }

    /** 商店直装之后调用：下一轮扫到这个槽位直接认账，避免 NBT 写回延迟导致的重复扣费 */
    public static void markSlot(ServerPlayer player, int slot) {
        if (slot < 0) {
            return;
        }
        GRACE.computeIfAbsent(player.getUUID(), k -> new HashSet<>()).add(slot);
        Map<Integer, String[]> prev = SNAPSHOT.computeIfAbsent(player.getUUID(), k -> new HashMap<>());
        ItemStack stack = player.getInventory().getItem(slot);
        if (TaczShop.gunIdOf(stack) == null) {
            prev.remove(slot);
        } else {
            prev.put(slot, TaczShop.installedIds(stack));
        }
    }

    /** 重进游戏 / 换维度时清一次，避免拿旧快照误判 */
    public static void forget(ServerPlayer player) {
        SNAPSHOT.remove(player.getUUID());
        GRACE.remove(player.getUUID());
    }
}
