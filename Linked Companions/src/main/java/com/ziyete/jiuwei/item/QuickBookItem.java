package com.ziyete.jiuwei.item;

import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.Level;

import java.util.List;

/**
 * 附魔书：右键把附魔写到副手那件装备上（每本 +1 级，最多书对应的上限）。
 * 快捷救援书 → 护甲；快速换弹书 → TACZ 枪 / 弓 / 弩；
 * 快速挖掘书 → 镐 / 锹 / 斧；熔炼书 → 镐。
 */
public final class QuickBookItem extends Item {

    public enum Kind { RESCUE, RELOAD, MINING, SMELT, SALVO, EXPLOSIVE }

    private final Kind kind;

    public QuickBookItem(Kind kind, Properties properties) {
        super(properties);
        this.kind = kind;
    }

    private Enchantment enchantment() {
        return switch (kind) {
            case RESCUE -> JiuweiMod.QUICK_RESCUE.get();
            case RELOAD -> JiuweiMod.QUICK_RELOAD.get();
            case MINING -> JiuweiMod.QUICK_MINING.get();
            case SMELT -> JiuweiMod.SMELT.get();
            case SALVO -> JiuweiMod.SALVO.get();
            case EXPLOSIVE -> JiuweiMod.EXPLOSIVE_AMMO.get();
        };
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack book = player.getItemInHand(hand);
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return InteractionResultHolder.success(book);
        }
        Enchantment ench = enchantment();
        // 右键直接用：副手 → 主手 → 背包 → 护甲槽，自动挑一件能吃这个附魔的装备
        ItemStack target = findTarget(serverPlayer, ench, book);
        if (target.isEmpty()) {
            serverPlayer.displayClientMessage(Component.literal("背包里没有能吃这本附魔书的装备")
                    .withStyle(ChatFormatting.RED), true);
            com.ziyete.jiuwei.network.JiuweiNetwork.sendQuickBookResult(serverPlayer, this.title(),
                    "没有可用装备", "把这件装备拿在手上或放进背包，再右键这本 " + this.title(),
                    false);
            return InteractionResultHolder.fail(book);
        }
        int current = EnchantmentHelper.getItemEnchantmentLevel(ench, target);
        if (current >= ench.getMaxLevel()) {
            serverPlayer.displayClientMessage(Component.literal("已经满级了（最高 "
                    + ench.getMaxLevel() + " 级）").withStyle(ChatFormatting.GRAY), true);
            com.ziyete.jiuwei.network.JiuweiNetwork.sendQuickBookResult(serverPlayer, this.title(),
                    target.getHoverName().getString(),
                    "这件装备已经满级（最高 " + ench.getMaxLevel() + " 级）", false);
            return InteractionResultHolder.fail(book);
        }
        int next = current + 1;
        target.enchant(ench, next);
        if (!serverPlayer.getAbilities().instabuild) {
            book.shrink(1);
        }
        String enchName = ench.getFullname(next).getString();
        serverPlayer.displayClientMessage(Component.literal("附魔成功：" + target.getHoverName().getString()
                + " · " + enchName).withStyle(ChatFormatting.LIGHT_PURPLE), false);
        com.ziyete.jiuwei.network.JiuweiNetwork.sendQuickBookResult(serverPlayer, this.title(),
                "已附魔到：" + target.getHoverName().getString(), enchName, true);
        level.playSound(null, player.blockPosition(), net.minecraft.sounds.SoundEvents.ENCHANTMENT_TABLE_USE,
                net.minecraft.sounds.SoundSource.PLAYERS, 0.8F, 1.2F);
        return InteractionResultHolder.success(book);
    }

    /** 界面标题（每本书一张自己的卡） */
    private String title() {
        return switch (kind) {
            case RESCUE -> "快速救援 · 附魔书";
            case RELOAD -> "快手 · 附魔书（旧版）";
            case MINING -> "快速挖掘 · 附魔书";
            case SMELT -> "熔炼 · 附魔书";
            case SALVO -> "齐射 · 附魔书";
            case EXPLOSIVE -> "爆炸弹药 · 附魔书";
        };
    }

    /** 找一件能吃这个附魔、且还没满级的装备（副手 → 主手 → 背包 → 护甲槽） */
    private static ItemStack findTarget(ServerPlayer player, Enchantment ench, ItemStack book) {
        ItemStack off = player.getOffhandItem();
        if (usable(off, ench, book)) {
            return off;
        }
        ItemStack main = player.getMainHandItem();
        if (usable(main, ench, book)) {
            return main;
        }
        for (ItemStack stack : player.getInventory().items) {
            if (usable(stack, ench, book)) {
                return stack;
            }
        }
        for (ItemStack stack : player.getInventory().armor) {
            if (usable(stack, ench, book)) {
                return stack;
            }
        }
        for (ItemStack stack : player.getInventory().offhand) {
            if (usable(stack, ench, book)) {
                return stack;
            }
        }
        return ItemStack.EMPTY;
    }

    private static boolean usable(ItemStack stack, Enchantment ench, ItemStack book) {
        if (stack.isEmpty() || stack == book) {
            return false;
        }
        if (!ench.canEnchant(stack)) {
            return false;
        }
        return EnchantmentHelper.getItemEnchantmentLevel(ench, stack) < ench.getMaxLevel();
    }

    @Override
    public void appendHoverText(ItemStack stack, Level level, List<Component> tooltip, TooltipFlag flag) {
        switch (kind) {
            case RESCUE -> {
                tooltip.add(Component.translatable("jiuwei.qbook.rescue.l1")
                        .withStyle(ChatFormatting.GRAY));
                tooltip.add(Component.translatable("jiuwei.qbook.rescue.l2")
                        .withStyle(ChatFormatting.GOLD));
            }
            case RELOAD -> {
                tooltip.add(Component.translatable("jiuwei.qbook.reload.l1")
                        .withStyle(ChatFormatting.GRAY));
                tooltip.add(Component.translatable("jiuwei.qbook.reload.l2")
                        .withStyle(ChatFormatting.DARK_GRAY));
            }
            case MINING -> tooltip.add(Component.translatable("jiuwei.qbook.mining.l1")
                    .withStyle(ChatFormatting.GRAY));
            case SMELT -> tooltip.add(Component.translatable("jiuwei.qbook.smelt.l1")
                    .withStyle(ChatFormatting.GRAY));
            case SALVO -> tooltip.add(Component.translatable("jiuwei.qbook.salvo.l1")
                    .withStyle(ChatFormatting.GRAY));
            case EXPLOSIVE -> {
                tooltip.add(Component.translatable("jiuwei.qbook.explosive.l1")
                        .withStyle(ChatFormatting.GRAY));
                tooltip.add(Component.translatable("jiuwei.qbook.explosive.l2")
                        .withStyle(ChatFormatting.DARK_GRAY));
            }
        }
        tooltip.add(Component.translatable("jiuwei.tip.qbook.use")
                .withStyle(ChatFormatting.DARK_GRAY));
        tooltip.add(Component.translatable("jiuwei.tip.qbook.anvil")
                .withStyle(ChatFormatting.DARK_GRAY));
    }
}
