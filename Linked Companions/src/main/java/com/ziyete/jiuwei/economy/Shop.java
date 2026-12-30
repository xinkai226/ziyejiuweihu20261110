package com.ziyete.jiuwei.economy;

import com.ziyete.jiuwei.item.TaczShop;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/**
 * 九尾面板商店（0.3.6 起直接读 tacz 枪包）：
 * 0 = 700 随机一把枪（自带 1~10 级强化 + 1~3 个随机附魔）；
 * 1 = 5000 按枪包 ID 买一把白板枪（不带任何配件）；
 * 2 = 500 给主手那把枪装一个配件（每装一个都算一件）。
 */
public final class Shop {

    public static final byte ACTION_RANDOM_GUN = 0;
    public static final byte ACTION_BUY_GUN = 1;
    public static final byte ACTION_INSTALL_ATTACHMENT = 2;
    /** 指定买一本附魔书：id 传 Kind 的枚举名，Q: 前缀是工具附魔书 */
    public static final byte ACTION_BUY_BOOK = 3;
    /** 找回九尾蛋：蛋被弄丢/被清掉后在行商这里买回来 */
    public static final byte ACTION_BUY_EGG = 4;
    /** 立即撤离：扣费后直接传回复活点，余额折经验 */
    public static final byte ACTION_EVAC_IMMEDIATE = 5;


    /** 紧急撤离：扣费后在 100 格内立据点，倒计时结束圈内一起走 */
    public static final byte ACTION_EVAC_BEACON = 6;
    /** 辐射补给页：普通防毒头盔（4500） */
    public static final byte ACTION_BUY_RAD_HELMET = 7;
    /** 辐射补给页：高级防毒头盔（8000，防毒 IV） */
    public static final byte ACTION_BUY_RAD_ADV = 8;
    /** 辐射补给页：抗辐射药 ×4（4000） */
    public static final byte ACTION_BUY_RAD_PILL = 9;
    /**
     * 绿色信号枪：$11000 / 支，只行商卖、九尾面板不卖、不限量。
     * 用途是右键长按 2 秒把己方全员复活。
     */
    public static final byte ACTION_BUY_FLARE = 10;
    /** 一支信号枪的价钱 */
    public static final int FLARE_COST = 11000;
    /** 全员复活：$11000 / 次，队里其他人倒地才卖（不能给自己买） */
    public static final byte ACTION_REVIVE_SQUAD = 11;
    public static final int REVIVE_SQUAD_COST = 11000;
    /** 点方头像单独拉一个队友：九尾行商 $15000 / 普通商人 $3000（id 带玩家名） */
    public static final byte ACTION_REVIVE_MATE_JIUWEI = 12;
    public static final byte ACTION_REVIVE_MATE_MERCHANT = 13;
    public static final int REVIVE_MATE_JIUWEI_COST = 15000;
    public static final int REVIVE_MATE_MERCHANT_COST = 3000;
    /** 九尾蛋补办价 */
    public static final int EGG_COST = 1000;
    /** 工具附魔书价格：快速挖掘 / 熔炼 */
    private static final int MINING_COST = 2500;
    private static final int SMELT_COST = 1500;
    private static final int SALVO_COST = 3000;

    private Shop() {}

    public static void purchase(ServerPlayer player, byte action) {
        purchase(player, action, "");
    }

    public static void purchase(ServerPlayer player, byte action, String id) {
        switch (action) {
            case ACTION_RANDOM_GUN -> buyRandom(player);
            case ACTION_BUY_GUN -> buyGun(player, id);
            case ACTION_INSTALL_ATTACHMENT -> installAttachment(player, id);
            case ACTION_BUY_BOOK -> buyBook(player, id);
            case ACTION_BUY_EGG -> buyEgg(player);
            case ACTION_EVAC_IMMEDIATE -> Evac.immediate(player);
            case ACTION_EVAC_BEACON -> Evac.beacon(player);
            case ACTION_BUY_RAD_HELMET -> RadShop.buyBasicHelmet(player);
            case ACTION_BUY_RAD_ADV -> RadShop.buyAdvancedHelmet(player);
            case ACTION_BUY_RAD_PILL -> RadShop.buyRadPill(player);
            case ACTION_BUY_FLARE -> buySignalFlare(player);
            case ACTION_REVIVE_SQUAD -> reviveSquad(player);
            case ACTION_REVIVE_MATE_JIUWEI -> reviveMate(player, id, REVIVE_MATE_JIUWEI_COST);
            case ACTION_REVIVE_MATE_MERCHANT -> reviveMate(player, id, REVIVE_MATE_MERCHANT_COST);
            default -> {
            }
        }
    }

    /** 绿色信号枪：$11000 一支、不限量，只行商这里卖（九尾面板不卖） */
    private static void buySignalFlare(ServerPlayer player) {
        if (!Wallet.spend(player, FLARE_COST)) {
            return;
        }
        net.minecraft.world.item.ItemStack flare =
                new net.minecraft.world.item.ItemStack(com.ziyete.jiuwei.JiuweiMod.GREEN_FLARE.get());
        if (!player.getInventory().add(flare)) {
            player.drop(flare, false);       // 背包满了掉脚下，不吞钱
        }
        player.displayClientMessage(Component.literal(
                        "九尾行商：绿色信号枪 ×1（右键长按 2 秒 · 己方全员复活）")
                .withStyle(ChatFormatting.GREEN), false);
    }

    /**
     * 全员复活：$11000 / 次。
     *
     * <ul>
     *   <li>只拉**队里除自己以外**正在倒地的人——"不能买自己"，自己倒了要走求救/自救；</li>
     *   <li>先确认有目标再扣钱，避免白扣；</li>
     *   <li>落点和绿色信号枪同一条链路：存活队友正上方 450 格空投 + 自动开伞。</li>
     * </ul>
     */
    private static void reviveSquad(ServerPlayer player) {
        java.util.List<ServerPlayer> targets = new java.util.ArrayList<>();
        net.minecraft.world.scores.PlayerTeam team = com.ziyete.jiuwei.link.SquadTeams.teamOf(player);
        net.minecraft.server.MinecraftServer server = player.getServer();
        if (server != null) {
            for (ServerPlayer other : server.getPlayerList().getPlayers()) {
                if (other == player) {
                    continue;                      // 不能给自己买单
                }
                if (team == null || com.ziyete.jiuwei.link.SquadTeams.teamOf(other) != team) {
                    continue;
                }
                if (com.ziyete.jiuwei.link.Downed.isDowned(other)) {
                    targets.add(other);
                }
            }
        }
        if (targets.isEmpty()) {
            player.displayClientMessage(Component.literal(
                            "九尾行商：队里没有倒地的队友（自己倒了要走求救或自救）")
                    .withStyle(ChatFormatting.GRAY), false);
            return;
        }
        if (!Wallet.spend(player, REVIVE_SQUAD_COST)) {
            return;
        }
        ServerPlayer anchor = com.ziyete.jiuwei.item.GreenFlareItem.pickAnchor(player);
        for (ServerPlayer target : targets) {
            com.ziyete.jiuwei.link.Downed.revive(target, 0.5F);
            com.ziyete.jiuwei.item.GreenFlareItem.liftToSky(target, anchor);
            target.displayClientMessage(Component.literal("被队长买了回来 · 正在空投落地").withStyle(ChatFormatting.GREEN),
                    false);
        }
        player.displayClientMessage(Component.literal("全员复活：" + targets.size() + " 人已空投").withStyle(ChatFormatting.GREEN),
                false);
    }

    /**
     * 点方头像拉一个队友（id 是玩家名）。
     *
     * <p>服务端一律重校验：同队 / 确实在倒地 / 不是自己 / 钱够，才扣钱复活；
     * 复活后走和信号枪一样的空投落点（存活队友正上方 450 格 + 自动开伞）。
     */
    private static void reviveMate(ServerPlayer player, String name, int cost) {
        if (name == null || name.isEmpty()) {
            return;
        }
        net.minecraft.server.MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        ServerPlayer target = server.getPlayerList().getPlayerByName(name);
        if (target == null) {
            player.displayClientMessage(Component.literal("这个人不在线了").withStyle(ChatFormatting.GRAY), false);
            return;
        }
        if (target == player) {
            player.displayClientMessage(Component.literal("不能买自己，自己倒了先喊人").withStyle(ChatFormatting.GRAY), false);
            return;
        }
        net.minecraft.world.scores.PlayerTeam team = com.ziyete.jiuwei.link.SquadTeams.teamOf(player);
        if (team == null || com.ziyete.jiuwei.link.SquadTeams.teamOf(target) != team) {
            player.displayClientMessage(Component.literal("只能拉同一个队伍的人").withStyle(ChatFormatting.GRAY), false);
            return;
        }
        if (!com.ziyete.jiuwei.link.Downed.isDowned(target)) {
            player.displayClientMessage(Component.literal("这个人没在倒地，不用花这个钱").withStyle(ChatFormatting.GRAY),
                    false);
            return;
        }
        if (!Wallet.spend(player, cost)) {
            return;
        }
        com.ziyete.jiuwei.link.Downed.revive(target, 0.5F);
        com.ziyete.jiuwei.item.GreenFlareItem.liftToSky(target,
                com.ziyete.jiuwei.item.GreenFlareItem.pickAnchor(player));
        target.displayClientMessage(Component.literal("队友买了单 · 正在空投落地").withStyle(ChatFormatting.GREEN), false);
        player.displayClientMessage(Component.literal("已拉起 " + name + "（$" + cost + "）")
                .withStyle(ChatFormatting.GREEN), false);
    }

    /** 九尾蛋补办：只有真的没了（没绑九尾 / 背包没有 / 地上也没有）才卖 */
    private static void buyEgg(ServerPlayer player) {
        // 被紫夜拒绝过的玩家：行商这里不会再有蛋给他
        if (player.getPersistentData().getBoolean(com.ziyete.jiuwei.link.EggEvent.TAG_EGG_BANNED)) {
            player.displayClientMessage(Component.literal("九尾行商：这颗蛋我不会再给你了")
                    .withStyle(ChatFormatting.RED), false);
            return;
        }
        if (!com.ziyete.jiuwei.link.EggRestock.canRestock(player)) {
            player.displayClientMessage(Component.literal("九尾行商："
                    + com.ziyete.jiuwei.link.EggRestock.denyReason(player))
                    .withStyle(ChatFormatting.GRAY), false);
            return;
        }
        if (!Wallet.spend(player, EGG_COST)) {
            return;
        }
        ItemStack egg = new ItemStack(com.ziyete.jiuwei.JiuweiMod.JIUWEI_FOX_SPAWN_EGG.get(), 1);
        player.getInventory().placeItemBackInInventory(egg);
        player.displayClientMessage(Component.literal("找回一枚九尾蛋（-$" + EGG_COST + "），右键地面放出来")
                .withStyle(ChatFormatting.AQUA), false);
    }

    /** 面板 2500 点买指定一本铭刻书（Q: 开头的是工具附魔书，熔炼 1500） */
    private static void buyBook(ServerPlayer player, String kindName) {
        if (kindName != null && kindName.startsWith("Q:")) {
            buyQuickBook(player, kindName.substring(2));
            return;
        }
        // V: 开头的是「精确等级」原版附魔书：V:EFFICIENCY:2 / V:FORTUNE:7 / V:AREA
        if (kindName != null && kindName.startsWith("V:")) {
            buyExactBook(player, kindName.substring(2));
            return;
        }
        com.ziyete.jiuwei.item.UpgradeBookItem.Kind kind =
                com.ziyete.jiuwei.item.UpgradeBookItem.byName(kindName);
        if (kind == null) {
            player.displayClientMessage(Component.literal("没有这本书：" + kindName)
                    .withStyle(ChatFormatting.RED), true);
            return;
        }
        if (!Wallet.spend(player, Wallet.BOOK_COST)) {
            return;
        }
        ItemStack book = new ItemStack(com.ziyete.jiuwei.item.UpgradeBookItem.itemFor(kind), 1);
        player.getInventory().placeItemBackInInventory(book);
        player.displayClientMessage(Component.literal("购买：")
                .append(book.getHoverName())
                .append(Component.literal("（-$" + Wallet.BOOK_COST + "，右键铭刻）"))
                .withStyle(ChatFormatting.AQUA), false);
        if (player.level() instanceof net.minecraft.server.level.ServerLevel level) {
            level.playSound(null, player.blockPosition(), net.minecraft.sounds.SoundEvents.BOOK_PAGE_TURN,
                    net.minecraft.sounds.SoundSource.PLAYERS, 0.9F, 1.4F);
        }
    }

    /** 工具附魔书：快速挖掘 2500 / 熔炼 1500 */
    private static void buyQuickBook(ServerPlayer player, String kindName) {
        com.ziyete.jiuwei.item.QuickBookItem.Kind kind;
        try {
            kind = com.ziyete.jiuwei.item.QuickBookItem.Kind.valueOf(kindName);
        } catch (IllegalArgumentException e) {
            player.displayClientMessage(Component.literal("没有这本附魔书：" + kindName)
                    .withStyle(ChatFormatting.RED), true);
            return;
        }
        int cost = switch (kind) {
            case SMELT -> SMELT_COST;
            case SALVO, EXPLOSIVE -> SALVO_COST;
            default -> MINING_COST;
        };
        if (!Wallet.spend(player, cost)) {
            return;
        }
        ItemStack book = quickBookStack(kind);
        player.getInventory().placeItemBackInInventory(book);
        String hint = switch (kind) {
            case RESCUE, MINING -> "，右键铭刻到自己身上）";
            default -> "，原版附魔书：附到装备上 / 放原版铁砧贴过去）";
        };
        player.displayClientMessage(Component.literal("购买：")
                .append(book.getHoverName())
                .append(Component.literal("（-$" + cost + hint))
                .withStyle(ChatFormatting.AQUA), false);
        if (player.level() instanceof net.minecraft.server.level.ServerLevel level) {
            level.playSound(null, player.blockPosition(), net.minecraft.sounds.SoundEvents.BOOK_PAGE_TURN,
                    net.minecraft.sounds.SoundSource.PLAYERS, 0.9F, 1.4F);
        }
    }

    /**
     * 精确等级原版附魔书：
     * - EFFICIENCY 1~3 级：1000 / 1750 / 2500
     * - FORTUNE 1~10 级：1000 起步，每级 +1000（10 级 10000）
     * - AREA（范围破坏，镐/斧/铲 3×3）：3000
     * 书带 jiuwei:exact 标记，铁砧上按书上写死的等级贴，不会被原版 3 级封顶砍成 III。
     */
    private static void buyExactBook(ServerPlayer player, String spec) {
        String key = spec;
        int level = 1;
        int sep = spec.indexOf(':');
        if (sep > 0) {
            key = spec.substring(0, sep);
            try {
                level = Integer.parseInt(spec.substring(sep + 1));
            } catch (NumberFormatException e) {
                level = 1;
            }
        }
        net.minecraft.world.item.enchantment.Enchantment enchantment;
        int cost;
        switch (key) {
            case "EFFICIENCY" -> {
                enchantment = net.minecraft.world.item.enchantment.Enchantments.BLOCK_EFFICIENCY;
                level = Math.max(1, Math.min(3, level));
                cost = 1000 + (level - 1) * 750;
            }
            case "FORTUNE" -> {
                enchantment = net.minecraft.world.item.enchantment.Enchantments.BLOCK_FORTUNE;
                level = Math.max(1, Math.min(10, level));
                cost = level * 1000;
            }
            case "AREA" -> {
                enchantment = com.ziyete.jiuwei.JiuweiMod.AREA_BREAK.get();
                level = 1;
                cost = 3000;
            }
            case "RADGUARD" -> {
                // 防毒：1~4 级 = 60/120/180/240 秒，价格 3000 起每级往上抬到 15000
                enchantment = com.ziyete.jiuwei.JiuweiMod.RAD_GUARD.get();
                level = Math.max(1, Math.min(4, level));
                cost = switch (level) {
                    case 1 -> 3000;
                    case 2 -> 6000;
                    case 3 -> 10000;
                    default -> 15000;
                };
            }
            case "RADREPAIR" -> {
                // 防毒修复：圈外回防护秒，1~2 级，5000 / 8000
                enchantment = com.ziyete.jiuwei.JiuweiMod.RAD_REPAIR.get();
                level = Math.max(1, Math.min(2, level));
                cost = level == 1 ? 5000 : 8000;
            }
            default -> {
                player.displayClientMessage(Component.literal("没有这本附魔书：" + spec)
                        .withStyle(ChatFormatting.RED), true);
                return;
            }
        }
        if (!Wallet.spend(player, cost)) {
            return;
        }
        ItemStack book = com.ziyete.jiuwei.JiuweiMod.enchantBook(enchantment, level);
        book.getOrCreateTag().putBoolean(com.ziyete.jiuwei.event.JiuweiAnvilBookEvents.TAG_EXACT, true);
        player.getInventory().placeItemBackInInventory(book);
        player.displayClientMessage(Component.literal("购买：")
                .append(book.getHoverName())
                .append(Component.literal(" · " + level + " 级（-$" + cost + "，放原版铁砧贴到工具上）"))
                .withStyle(ChatFormatting.AQUA), false);
        if (player.level() instanceof net.minecraft.server.level.ServerLevel level2) {
            level2.playSound(null, player.blockPosition(), net.minecraft.sounds.SoundEvents.BOOK_PAGE_TURN,
                    net.minecraft.sounds.SoundSource.PLAYERS, 0.9F, 1.4F);
        }
    }

    private static ItemStack quickBookStack(
            com.ziyete.jiuwei.item.QuickBookItem.Kind kind) {        return switch (kind) {
            case RESCUE -> new ItemStack(com.ziyete.jiuwei.JiuweiMod.QUICK_RESCUE_BOOK.get());
            case RELOAD -> new ItemStack(com.ziyete.jiuwei.JiuweiMod.QUICK_RELOAD_BOOK.get());
            case MINING -> new ItemStack(com.ziyete.jiuwei.JiuweiMod.QUICK_MINING_BOOK.get());
            case SMELT -> com.ziyete.jiuwei.JiuweiMod.enchantBook(
                    com.ziyete.jiuwei.JiuweiMod.SMELT.get(), 1);
            case SALVO -> com.ziyete.jiuwei.JiuweiMod.enchantBook(
                    com.ziyete.jiuwei.JiuweiMod.SALVO.get(), 1);
            case EXPLOSIVE -> com.ziyete.jiuwei.JiuweiMod.enchantBook(
                    com.ziyete.jiuwei.JiuweiMod.EXPLOSIVE_AMMO.get(), 1);
        };
    }

    private static void buyRandom(ServerPlayer player) {
        if (!Wallet.spend(player, Wallet.RANDOM_GUN_COST)) {
            return;
        }
        ResourceLocation picked = com.ziyete.jiuwei.item.TaczShop.randomGunId();
        ItemStack gun = picked == null ? null : com.ziyete.jiuwei.item.TaczShop.buildGun(picked);
        if (gun == null || gun.isEmpty()) {
            Wallet.add(player, Wallet.RANDOM_GUN_COST);
            player.displayClientMessage(Component.literal("没有读到 tacz 枪包，已退款")
                    .withStyle(ChatFormatting.RED), false);
            return;
        }
        // 随机武器带随机强化等级（1~10）+ 随机附魔，不再发白板
        com.ziyete.jiuwei.item.RandomGunRoll.roll(gun, player.getRandom());
        String rollDesc = com.ziyete.jiuwei.item.RandomGunRoll.describe(gun);
        player.getInventory().placeItemBackInInventory(gun);
        player.displayClientMessage(Component.literal("随机抽取：")
                .append(gunName(picked))
                .append(Component.literal(" · " + rollDesc + "（-$" + Wallet.RANDOM_GUN_COST + "）"))
                .withStyle(ChatFormatting.AQUA), false);
        com.mojang.logging.LogUtils.getLogger().info("[商店] 随机抽枪：{} · {}", picked, rollDesc);
    }

    /** 枪名走枪包里的翻译键，服务端直接读 tacz 物品名会拿到空名字 */
    private static Component gunName(ResourceLocation id) {
        String key = com.ziyete.jiuwei.item.TaczShop.gunNameKey(id);
        return key.contains(".") ? Component.translatable(key) : Component.literal(key);
    }

    private static void buyGun(ServerPlayer player, String id) {
        ResourceLocation gunId = parse(id);
        if (gunId == null) {
            player.displayClientMessage(Component.literal("枪械 ID 无效：" + id)
                    .withStyle(ChatFormatting.RED), true);
            return;
        }
        ItemStack gun = TaczShop.buildGun(gunId);
        if (gun == null || gun.isEmpty() || TaczShop.gunIdOf(gun) == null) {
            player.displayClientMessage(Component.literal("枪包里没有这把枪：" + id)
                    .withStyle(ChatFormatting.RED), true);
            return;
        }
        // 加特林单独定价（9500），其它枪仍是 5000
        int cost = com.ziyete.jiuwei.item.TaczShop.isMinigunId(gunId)
                ? Wallet.MINIGUN_COST : Wallet.SPECIFIC_GUN_COST;
        if (!Wallet.spend(player, cost)) {
            return;
        }
        player.getInventory().placeItemBackInInventory(gun);
        player.displayClientMessage(Component.literal("购买：")
                .append(gunName(gunId))
                .append(Component.literal("（-$" + cost
                        + (cost == Wallet.MINIGUN_COST ? "，加特林" : "")
                        + "，白板枪，配件另算 $" + Wallet.ATTACHMENT_COST + "/件）"))
                .withStyle(ChatFormatting.AQUA), false);
    }

    private static void installAttachment(ServerPlayer player, String id) {
        ItemStack gun = player.getMainHandItem();
        if (TaczShop.gunIdOf(gun) == null) {
            player.displayClientMessage(Component.literal("请把要改装的 tacz 枪拿在主手")
                    .withStyle(ChatFormatting.RED), true);
            return;
        }
        ResourceLocation attId = parse(id);
        if (attId == null) {
            player.displayClientMessage(Component.literal("配件 ID 无效：" + id)
                    .withStyle(ChatFormatting.RED), true);
            return;
        }
        if (!TaczShop.compatibleAttachments(gun).contains(attId)) {
            player.displayClientMessage(Component.literal("这把枪装不了这个配件（槽位或型号不匹配）")
                    .withStyle(ChatFormatting.RED), true);
            return;
        }
        String slotName = TaczShop.attachmentSlot(attId);
        int installed = TaczShop.installedCount(gun);

        // 1) 这个槽位原来有配件：先卸下来，装新件成功后再还回背包（失败就原样装回去）
        String oldId = slotName == null ? null : TaczShop.installedIdInSlot(gun, slotName);
        net.minecraft.world.item.ItemStack oldAtt = null;
        if (oldId != null) {
            oldAtt = TaczShop.uninstall(gun, slotName);
            if (oldAtt == null || oldAtt.isEmpty()) {
                // tacz 偶尔卸下来拿到空栈：按 ID 重新造一件，别把玩家的旧件弄丢
                oldAtt = TaczShop.buildAttachment(net.minecraft.resources.ResourceLocation.tryParse(oldId));
            }
        }

        // 2) 背包里有这个配件就直接用掉，没有才扣 500
        int bagSlot = TaczShop.findAttachmentSlot(player, attId);
        boolean fromBag = bagSlot >= 0;
        if (fromBag) {
            player.getInventory().getItem(bagSlot).shrink(1);
        } else if (!Wallet.spend(player, Wallet.ATTACHMENT_COST)) {
            // 钱不够：把刚卸下来的原配件再装回去，别让玩家白丢一件
            if (oldId != null) {
                TaczShop.install(gun, net.minecraft.resources.ResourceLocation.tryParse(oldId));
            }
            return;
        }

        if (!TaczShop.install(gun, attId)) {
            if (!fromBag) {
                Wallet.add(player, Wallet.ATTACHMENT_COST);
            } else {
                ItemStack giveBack = TaczShop.buildAttachment(attId);
                if (giveBack != null && !giveBack.isEmpty()) {
                    player.getInventory().placeItemBackInInventory(giveBack);
                }
            }
            if (oldId != null) {
                TaczShop.install(gun, net.minecraft.resources.ResourceLocation.tryParse(oldId));
            }
            player.displayClientMessage(Component.literal("安装失败，已退款").withStyle(ChatFormatting.RED), false);
            return;
        }

        // 3) 装新件成功了：旧配件放回背包（背包满就掉在脚边，不会被吞）
        if (oldId != null) {
            ItemStack back = oldAtt;
            if (back == null || back.isEmpty()) {
                back = TaczShop.buildAttachment(net.minecraft.resources.ResourceLocation.tryParse(oldId));
            }
            if (back != null && !back.isEmpty()) {
                player.getInventory().placeItemBackInInventory(back);
                player.displayClientMessage(Component.literal("换下来的旧配件已放进背包：")
                        .append(attName(net.minecraft.resources.ResourceLocation.tryParse(oldId)))
                        .withStyle(ChatFormatting.GRAY), false);
            }
        }
        int slot = player.getInventory().selected;
        RefitFee.markSlot(player, slot);
        player.displayClientMessage(Component.literal("改装：")
                .append(attName(attId))
                .append(Component.literal((fromBag ? "（用掉背包里的 1 件）" : "（-$" + Wallet.ATTACHMENT_COST + "）")
                        + "，这把枪现在 " + (installed + 1) + " 件配件"))
                .withStyle(ChatFormatting.AQUA), false);
    }

    /** 配件名：枪包给的是翻译键（带点）就交给客户端翻，纯名字直接当字面量 */
    private static Component attName(ResourceLocation id) {
        String key = TaczShop.attachmentNameKey(id);
        return key.contains(".") ? Component.translatable(key) : Component.literal(key);
    }
    private static ResourceLocation parse(String id) {
        if (id == null || id.isBlank() || !id.contains(":")) {
            return null;
        }
        try {
            return new ResourceLocation(id);
        } catch (Throwable ignored) {
            return null;
        }
    }
}
