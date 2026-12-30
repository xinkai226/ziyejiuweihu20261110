package com.ziyete.jiuwei.item;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/**
 * 开局补给：装了 tacz 就发一把随机枪械（自带 1~10 级 + 随机附魔）+ 一把近战。
 * 近战优先用枪包里的近战枪（刀/剑），枪包没有近战（默认包就是纯枪械）就发原版刀剑镐。
 * 每个玩家每个存档只发一次，标记写在玩家持久化 NBT 里。
 */
public final class StarterKit {

    private static final org.slf4j.Logger LOG =
            org.slf4j.LoggerFactory.getLogger("jiuwei-starter");

    /** 玩家持久化 NBT 标记 */
    public static final String FLAG = "jiuwei_starter_kit";

    /** 原版近战兜底池：刀、剑、斧、镐 */
    private static final Item[] VANILLA_MELEE = {
            Items.IRON_SWORD, Items.IRON_AXE, Items.IRON_PICKAXE,
            Items.STONE_SWORD, Items.STONE_AXE, Items.STONE_PICKAXE,
            Items.WOODEN_SWORD, Items.WOODEN_AXE, Items.WOODEN_PICKAXE,
    };

    private StarterKit() {}

    /**
     * 登录后延迟多久才发（tick）。
     * 别的模组（CustomStartingGear 等）会在登录那一刻清空 / 占用背包，
     * 我们登录瞬间发的东西会被它 clearContent() 直接抹掉，所以改成等它们折腾完再发。
     */
    private static final int DELAY_TICKS = 400;

    /**
     * 为什么要等这么久（20 秒）：TaCZ 进世界之后才扫描枪包、并触发一次资源重载
     * （实测：进世界 08:39:48，GunPackFinder 08:39:54，重载 08:39:58）。
     * 如果枪/弹药在枪包就绪之前就进了背包，客户端会先把它们的图标当成"缺失贴图"
     * 请求进图集，之后即使枪包加载完，图标也一直是紫黑方格
     * （日志：Failed to load texture: tacz:textures/gun/slot/uzi.png / ammo/slot/9mm.png）。
     * 所以补给必须等到枪包就绪以后再发。
     */

    /** UUID -> 剩余 tick */
    private static final java.util.Map<java.util.UUID, Integer> PENDING = new java.util.HashMap<>();

    public static boolean alreadyGiven(ServerPlayer player) {
        return player.getPersistentData().getBoolean(FLAG);
    }

    /** 登录时调用：没领过的排进延迟队列（不立刻发，避开其他模组的开局清背包） */
    public static void queueIfFirst(ServerPlayer player) {
        if (player.isSpectator()) {
            return;
        }
        // 补给和九尾蛋任一样没发，就排队
        if (alreadyGiven(player) && com.ziyete.jiuwei.event.JiuweiForgeEvents.eggGiven(player)) {
            return;
        }
        if (PENDING.containsKey(player.getUUID())) {
            return;
        }
        PENDING.put(player.getUUID(), DELAY_TICKS);
        LOG.info("[开局补给] 玩家={} 已排队，{} tick（{} 秒）后发放（避开其他模组登录时清背包）",
                player.getName().getString(), DELAY_TICKS, DELAY_TICKS / 20);
    }

    /** 服务端每 tick 调用：倒计时到点就发 */
    public static void tickServer(net.minecraft.server.MinecraftServer server) {
        if (PENDING.isEmpty()) {
            return;
        }
        java.util.Iterator<java.util.Map.Entry<java.util.UUID, Integer>> it = PENDING.entrySet().iterator();
        while (it.hasNext()) {
            java.util.Map.Entry<java.util.UUID, Integer> e = it.next();
            int left = e.getValue() - 1;
            if (left > 0) {
                e.setValue(left);
                continue;
            }
            it.remove();
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            if (p == null || !p.isAlive()) {
                continue;
            }
            // taCZ 装了但枪包还没读完：往后推，别让枪/弹药带着紫黑图标进背包
            if (com.ziyete.jiuwei.item.TaczShop.available()
                    && com.ziyete.jiuwei.item.TaczShop.gunIdList().isEmpty()) {
                PENDING.put(e.getKey(), 100);
                LOG.info("[开局补给] {} 的枪包还没加载完，补给再等 5 秒", p.getName().getString());
                continue;
            }
            grantIfFirst(p);
            com.ziyete.jiuwei.event.JiuweiForgeEvents.giveEggIfFirst(p);
        }
    }

    /** 玩家下线：把还没轮到的排队取消（下次登录会重新排队） */
    public static void forget(java.util.UUID id) {
        PENDING.remove(id);
    }

    /** 发一把原版近战（兜底用） */
    public static ItemStack randomVanillaMelee(RandomSource random) {
        return new ItemStack(VANILLA_MELEE[random.nextInt(VANILLA_MELEE.length)]);
    }

    private static String itemName(ItemStack stack) {
        return stack.getItem().builtInRegistryHolder().key().location().toString();
    }

    /**
     * 首次进存档发一套开局装备。
     *
     * @return 真正发了返回 true；已经发过 / 不是生存玩家返回 false
     */
    public static boolean grantIfFirst(ServerPlayer player) {
        if (alreadyGiven(player)) {
            return false;
        }
        if (player.isSpectator()) {
            return false;
        }
        CompoundTag held = new CompoundTag();
        held.putBoolean(FLAG, true);
        player.getPersistentData().merge(held);

        List<String> given = new ArrayList<>();
        RandomSource random = player.getRandom();

        // 直接按枪包 ID 造，不靠“造完再反查 ID”，避免枪包索引时序问题
        // 开局随机不抽加特林（加特林只在商店随机 / 指定购买里出现）
        List<ResourceLocation> guns = TaczShop.gunIdListNoMinigun();
        if (!guns.isEmpty()) {
            ResourceLocation gunId = guns.get(random.nextInt(guns.size()));
            ItemStack gun = TaczShop.buildGun(gunId);
            if (gun != null && !gun.isEmpty()) {
                // 开局那把枪也掷一下：1~10 级 + 随机附魔
                RandomGunRoll.roll(gun, random);
                // 弹药 ID 必须在 add() 之前取，add 会把栈吞掉
                String ammoId = TaczLink.ammoIdOf(gun);
                String gunDesc = RandomGunRoll.describe(gun);
                // 开局备弹：直接写枪内虚拟弹（不占背包格子），64 + 等级 × 9
                int lv = com.ziyete.jiuwei.item.WeaponUpgrade.getLevel(gun);
                int dummy = TaczLink.dummySupplyTarget(lv);
                boolean dummyOk = TaczLink.setMaxDummyAmmo(gun, dummy) && TaczLink.setDummyAmmo(gun, dummy);
                player.getInventory().add(gun);
                given.add("枪=" + gunId + "（" + gunDesc + "）");
                if (dummyOk) {
                    given.add("备弹=" + dummy + "（枪内虚拟弹，不占格子）");
                }
                if (ammoId != null) {
                    // 兜底：一组物品弹药（换枪 / 丢枪时还能继续打）
                    int stackSize = Math.max(1, TaczLink.ammoStackSize(ammoId));
                    int got = TaczLink.giveAmmo(player, ammoId, stackSize);
                    given.add("弹药=" + TaczLink.shortAmmoName(ammoId) + " ×" + got + "（一组兜底）");
                } else if (!dummyOk) {
                    given.add("弹药=没读到弹药类型");
                }
            }
        }

        List<ResourceLocation> meleeIds = TaczShop.meleeGunIdList();
        ItemStack meleeStack = null;
        String meleeDesc;
        if (!meleeIds.isEmpty()) {
            ResourceLocation meleeId = meleeIds.get(random.nextInt(meleeIds.size()));
            ItemStack melee = TaczShop.buildGun(meleeId);
            if (melee != null && !melee.isEmpty()) {
                meleeStack = melee;
                meleeDesc = "近战(tacz)=" + meleeId;
            } else {
                meleeStack = randomVanillaMelee(random);
                meleeDesc = "近战(原版)=" + itemName(meleeStack);
            }
        } else {
            meleeStack = randomVanillaMelee(random);
            meleeDesc = "近战(原版)=" + itemName(meleeStack);
        }
        // 注意：getInventory().add() 会把栈吞进槽位并清空传进去的对象，
        // 所以名字/ID 必须在 add 之前取
        player.getInventory().add(meleeStack);
        given.add(meleeDesc);

        // 护甲板 6 块（和补给兵给的一样，进背包不占上限）
        int plates = com.ziyete.jiuwei.link.Supply.give(player,
                com.ziyete.jiuwei.JiuweiMod.ARMOR_PLATE.get(), 6);
        given.add("护甲板 ×" + plates);

        player.containerMenu.broadcastChanges();
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                net.minecraft.sounds.SoundEvents.PLAYER_LEVELUP,
                net.minecraft.sounds.SoundSource.PLAYERS, 0.6F, 1.4F);
        player.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                "§b[九尾] §f开局补给：§e" + String.join(" §f· §e", given)));
        LOG.info("[开局补给] 玩家={} 发放={}", player.getName().getString(), given);
        return true;
    }
}
