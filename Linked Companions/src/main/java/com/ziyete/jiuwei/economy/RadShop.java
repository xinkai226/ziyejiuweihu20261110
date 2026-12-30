package com.ziyete.jiuwei.economy;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.worldgen.RadiationProtection;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;

/**
 * 辐射区补给兵身上的货（服务端直接结算，不弹交易界面）。
 *
 * <p>现在上架的是「高级防毒头盔」：钻石头盔 + 防毒 IV（240 秒）+ 保护 IV + 耐久 III，8000 经济。
 * <p>触发方式：在辐射维度里潜行（Shift）单击九尾补给兵。
 * <p>普通防毒头盔 4500、抗辐射药 4000 / 3000 这些要走商店面板的货架，留到面板那轮一起加。
 */
public final class RadShop {

    public static final int ADV_HELMET_PRICE = 8000;
    public static final int BASIC_HELMET_PRICE = 4500;
    public static final int RAD_PILL_PRICE = 4000;

    /** 九尾狐身上的价目（比补给兵贵，但不用跑去找商人） */
    public static final int FOX_BASIC_HELMET_PRICE = 5000;
    public static final int FOX_ADV_HELMET_PRICE = 15000;
    public static final int FOX_PILL_PRICE = 3000;

    private RadShop() {}

    /**
     * 九尾狐货架：潜行右键狐狸时弹出来的四个可点按钮。
     * 全部走 /jiuwei foxshop ... 命令，客户端点一下就等于买。
     */
    public static void sendFoxMenu(ServerPlayer player) {
        player.sendSystemMessage(Component.literal("§5🦊 九尾：要买点什么？（点下面按钮）"));
        player.sendSystemMessage(Component.literal("[普通防毒头盔 $5000]")
                .withStyle(style -> style.withColor(ChatFormatting.AQUA)
                        .withClickEvent(new net.minecraft.network.chat.ClickEvent(
                                net.minecraft.network.chat.ClickEvent.Action.RUN_COMMAND,
                                "/jiuwei foxshop helmet"))));
        player.sendSystemMessage(Component.literal("[高级防毒头盔 $15000 · 防毒 IV]")
                .withStyle(style -> style.withColor(ChatFormatting.LIGHT_PURPLE)
                        .withClickEvent(new net.minecraft.network.chat.ClickEvent(
                                net.minecraft.network.chat.ClickEvent.Action.RUN_COMMAND,
                                "/jiuwei foxshop adv"))));
        player.sendSystemMessage(Component.literal("[抗辐射药 ×3 $3000]")
                .withStyle(style -> style.withColor(ChatFormatting.GREEN)
                        .withClickEvent(new net.minecraft.network.chat.ClickEvent(
                                net.minecraft.network.chat.ClickEvent.Action.RUN_COMMAND,
                                "/jiuwei foxshop pill"))));
        player.sendSystemMessage(Component.literal("[补满防辐射 $1500 · 40 秒一次]")
                .withStyle(style -> style.withColor(ChatFormatting.YELLOW)
                        .withClickEvent(new net.minecraft.network.chat.ClickEvent(
                                net.minecraft.network.chat.ClickEvent.Action.RUN_COMMAND,
                                "/jiuwei foxshop refill"))));
    }

    /** 九尾狐价目分发：helmet / adv / pill / refill */
    public static boolean buyFromFox(ServerPlayer player, String kind) {
        return switch (kind) {
            case "helmet" -> buyFoxHelmet(player);
            case "adv" -> buyFoxAdvHelmet(player);
            case "pill" -> buyFoxPill(player);
            case "refill" -> com.ziyete.jiuwei.worldgen.RadSupply.refillByFox(player);
            default -> false;
        };
    }

    private static boolean buyFoxHelmet(ServerPlayer player) {
        if (!Wallet.spend(player, FOX_BASIC_HELMET_PRICE)) {
            player.displayClientMessage(Component.literal(
                    "§c九尾：钱不够，普通防毒头盔要 §e" + FOX_BASIC_HELMET_PRICE + "§c 经济")
                    .withStyle(ChatFormatting.RED), false);
            return false;
        }
        ItemStack helmet = new ItemStack(Items.IRON_HELMET);
        helmet.enchant(JiuweiMod.RAD_GUARD.get(), 2);
        helmet.enchant(Enchantments.ALL_DAMAGE_PROTECTION, 2);
        RadiationProtection.primeHelmet(helmet);
        if (!player.getInventory().add(helmet)) {
            player.drop(helmet, false);
        }
        player.displayClientMessage(Component.literal(
                "§5🦊 九尾：普通防毒头盔给你 §7（防毒 II · 120 秒 · 5000 经济）")
                .withStyle(ChatFormatting.LIGHT_PURPLE), false);
        return true;
    }

    private static boolean buyFoxAdvHelmet(ServerPlayer player) {
        if (!Wallet.spend(player, FOX_ADV_HELMET_PRICE)) {
            player.displayClientMessage(Component.literal(
                    "§c九尾：钱不够，高级防毒头盔要 §e" + FOX_ADV_HELMET_PRICE + "§c 经济")
                    .withStyle(ChatFormatting.RED), false);
            return false;
        }
        ItemStack helmet = new ItemStack(Items.DIAMOND_HELMET);
        helmet.enchant(JiuweiMod.RAD_GUARD.get(), 4);
        helmet.enchant(Enchantments.ALL_DAMAGE_PROTECTION, 4);
        helmet.enchant(Enchantments.UNBREAKING, 3);
        RadiationProtection.primeHelmet(helmet);
        if (!player.getInventory().add(helmet)) {
            player.drop(helmet, false);
        }
        player.displayClientMessage(Component.literal(
                "§5🦊 九尾：高级防毒头盔给你 §7（防毒 IV · 240 秒 · 保护 IV · 15000 经济）")
                .withStyle(ChatFormatting.LIGHT_PURPLE), false);
        return true;
    }

    private static boolean buyFoxPill(ServerPlayer player) {
        if (!Wallet.spend(player, FOX_PILL_PRICE)) {
            player.displayClientMessage(Component.literal(
                    "§c九尾：钱不够，抗辐射药要 §e" + FOX_PILL_PRICE + "§c 经济")
                    .withStyle(ChatFormatting.RED), false);
            return false;
        }
        ItemStack pills = new ItemStack(JiuweiMod.RAD_PILL.get(), 3);
        if (!player.getInventory().add(pills)) {
            player.drop(pills, false);
        }
        player.displayClientMessage(Component.literal(
                "§5🦊 九尾：抗辐射药 ×3 给你 §7（3000 经济）")
                .withStyle(ChatFormatting.LIGHT_PURPLE), false);
        return true;
    }

    /** 普通防毒头盔：铁头盔 + 防毒 II（120 秒）+ 保护 II，4500 经济 */
    public static boolean buyBasicHelmet(ServerPlayer player) {
        if (!Wallet.spend(player, BASIC_HELMET_PRICE)) {
            player.displayClientMessage(Component.literal(
                    "§c补给兵：钱不够，普通防毒头盔要 §e" + BASIC_HELMET_PRICE + "§c 经济")
                    .withStyle(ChatFormatting.RED), false);
            return false;
        }
        ItemStack helmet = new ItemStack(Items.IRON_HELMET);
        helmet.enchant(JiuweiMod.RAD_GUARD.get(), 2);
        helmet.enchant(Enchantments.ALL_DAMAGE_PROTECTION, 2);
        RadiationProtection.primeHelmet(helmet);
        if (!player.getInventory().add(helmet)) {
            player.drop(helmet, false);
        }
        player.displayClientMessage(Component.literal(
                "§b☢ 补给兵：普通防毒头盔到手 §7（防毒 II · 120 秒 · 保护 II）")
                .withStyle(ChatFormatting.AQUA), false);
        return true;
    }

    /** 抗辐射药：4000 经济买 4 粒（每粒吃下 +60 秒防护，可堆叠 64） */
    public static boolean buyRadPill(ServerPlayer player) {
        if (!Wallet.spend(player, RAD_PILL_PRICE)) {
            player.displayClientMessage(Component.literal(
                    "§c补给兵：钱不够，抗辐射药要 §e" + RAD_PILL_PRICE + "§c 经济")
                    .withStyle(ChatFormatting.RED), false);
            return false;
        }
        ItemStack pills = new ItemStack(JiuweiMod.RAD_PILL.get(), 4);
        if (!player.getInventory().add(pills)) {
            player.drop(pills, false);
        }
        player.displayClientMessage(Component.literal(
                "§b☢ 补给兵：抗辐射药 ×4 到手 §7（每粒 +60 秒，4000 经济）")
                .withStyle(ChatFormatting.AQUA), false);
        return true;
    }

    /** 返回 true 表示成交 */
    public static boolean buyAdvancedHelmet(ServerPlayer player) {
        if (!Wallet.spend(player, ADV_HELMET_PRICE)) {
            player.displayClientMessage(Component.literal(
                    "§c补给兵：钱不够，高级防毒头盔要 §e" + ADV_HELMET_PRICE + "§c 经济")
                    .withStyle(ChatFormatting.RED), false);
            return false;
        }
        ItemStack helmet = new ItemStack(Items.DIAMOND_HELMET);
        helmet.enchant(JiuweiMod.RAD_GUARD.get(), 4);
        helmet.enchant(Enchantments.ALL_DAMAGE_PROTECTION, 4);
        helmet.enchant(Enchantments.UNBREAKING, 3);
        RadiationProtection.primeHelmet(helmet);
        if (!player.getInventory().add(helmet)) {
            player.drop(helmet, false);
        }
        player.displayClientMessage(Component.literal(
                "§b☢ 补给兵：高级防毒头盔到手 §7（防毒 IV · 240 秒 · 保护 IV · 耐久 III）")
                .withStyle(ChatFormatting.AQUA), false);
        return true;
    }
}
