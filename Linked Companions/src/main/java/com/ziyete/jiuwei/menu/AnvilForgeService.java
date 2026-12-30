package com.ziyete.jiuwei.menu;

import com.mojang.logging.LogUtils;
import com.ziyete.jiuwei.network.JiuweiNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import org.slf4j.Logger;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 0.4.139：九尾锻造台 = 原版铁砧的"真功能"，但**不走容器**。
 *
 * 上一版（0.4.136 / 0.4.137）把真正的 AnvilMenu 挂到 player.containerMenu 上、
 * 再让客户端注册界面去接，最容易栽的就是客户端接不住容器（Failed to create screen）和
 * 关界面递归爆栈。这里改成服务端全程自己养一个 AnvilMenu 当"计算引擎"：
 *
 * - 物品只放在这个引擎的 3 个槽里（0 左槽 / 1 材料 / 2 结果），不联网、不开容器；
 * - 每次改动后把 3 个槽 + 经验代价 + 名字打包成 AnvilSyncPacket 发给客户端；
 * - 客户端只是画（面板自己的风格），点击发 AnvilActionPacket 回来。
 *
 * 这样修复耐久 / 合并附魔 / 改名 / 扣经验全是原版 AnvilMenu.createResult() 在算，
 * 客户端不需要任何容器和界面注册，也就不会再出现"打不开"。
 */
public final class AnvilForgeService {

    private static final Logger LOG = LogUtils.getLogger();

    /** 客户端动作码 */
    public static final byte ACT_INSERT_ALL = 0;   // a = 背包原始索引：整叠加进左/材料槽
    public static final byte ACT_INSERT_ONE = 1;   // a = 背包原始索引：只拿 1 个
    public static final byte ACT_TAKE_INPUT = 2;   // a = 0/1：把左槽/材料槽拿回背包
    public static final byte ACT_TAKE_RESULT = 3;  // 取走结果槽（扣经验、消耗材料）
    public static final byte ACT_RENAME = 4;       // name = 新名字
    public static final byte ACT_CLOSE = 5;        // 关面板，把槽里的东西还回去
    public static final byte ACT_REQUEST = 6;      // 只请求一次同步

    private static final Map<UUID, Sess> SESSIONS = new HashMap<>();

    private static final class Sess {
        final ServerPlayer player;
        final AnvilMenu menu;
        BlockPos pos;
        long touched;
        /** 面板名字框里还没被取走的名字（原版改名代价是即时计算的，这里要回传给客户端显示） */
        String pendingName = "";

        Sess(ServerPlayer player, AnvilMenu menu) {
            this.player = player;
            this.menu = menu;
            this.touched = System.currentTimeMillis();
        }
    }

    private AnvilForgeService() {
    }

    /** 打开锻造台：建一个新的引擎（把上一个残留的还回去），并同步一次 */
    public static void open(ServerPlayer player, BlockPos pos) {
        close(player);
        AnvilMenu menu = new AnvilMenu(0, player.getInventory(), ContainerLevelAccess.NULL);
        Sess sess = new Sess(player, menu);
        sess.pos = pos;
        SESSIONS.put(player.getUUID(), sess);
        sync(player, sess);
    }

    /** 关掉：槽里的东西全部还给玩家，别吞物品 */
    public static void close(ServerPlayer player) {
        Sess sess = SESSIONS.remove(player.getUUID());
        if (sess == null) {
            return;
        }
        giveBack(player, sess.menu.getSlot(0).getItem());
        giveBack(player, sess.menu.getSlot(1).getItem());
        sess.menu.getSlot(0).set(ItemStack.EMPTY);
        sess.menu.getSlot(1).set(ItemStack.EMPTY);
    }

    public static void handleAction(ServerPlayer player, byte act, int a, int b, String name) {
        Sess sess = SESSIONS.get(player.getUUID());
        if (sess == null) {
            // 面板没从铁砧进来（比如直接按面板键）时也允许用锻造页：这里补一个引擎
            open(player, player.blockPosition());
            sess = SESSIONS.get(player.getUUID());
            if (sess == null) {
                return;
            }
        }
        sess.touched = System.currentTimeMillis();
        try {
            switch (act) {
                case ACT_INSERT_ALL -> insert(player, sess, a, false);
                case ACT_INSERT_ONE -> insert(player, sess, a, true);
                case ACT_TAKE_INPUT -> takeInput(player, sess, a);
                case ACT_TAKE_RESULT -> takeResult(player, sess);
                case ACT_RENAME -> {
                    sess.pendingName = name == null ? "" : name;
                    sess.menu.setItemName(sess.pendingName);
                    sess.menu.createResult();
                }
                case ACT_CLOSE -> {
                    close(player);
                    return;
                }
                default -> {
                }
            }
        } catch (Throwable t) {
            LOG.warn("[锻造台] 动作 {} 出错：{}", act, t.toString());
        }
        sync(player, sess);
    }

    // ------------------------------------------------------------------ 动作

    /** 从玩家背包挪进左槽(0) / 材料槽(1)：优先空槽，其次同类可叠加的槽 */
    private static void insert(ServerPlayer player, Sess sess, int invIndex, boolean single) {
        Inventory inv = player.getInventory();
        if (invIndex < 0 || invIndex >= inv.getContainerSize()) {
            return;
        }
        ItemStack from = inv.getItem(invIndex);
        if (from.isEmpty()) {
            return;
        }
        int target = pickTarget(sess.menu, from);
        if (target < 0) {
            player.displayClientMessage(net.minecraft.network.chat.Component.literal(
                    "两个槽都占着别的东西了：先点槽里的物品拿回背包再放"), true);
            return;
        }
        ItemStack cur = sess.menu.getSlot(target).getItem();
        if (cur.isEmpty()) {
            ItemStack moving = single ? from.copyWithCount(1) : from.copy();
            if (single) {
                inv.removeItem(invIndex, 1);
            } else {
                inv.setItem(invIndex, ItemStack.EMPTY);
            }
            sess.menu.getSlot(target).set(moving);
        } else {
            int move = Math.min(single ? 1 : from.getCount(),
                    cur.getMaxStackSize() - cur.getCount());
            if (move <= 0) {
                return;
            }
            ItemStack grown = cur.copy();
            grown.grow(move);
            inv.removeItem(invIndex, move);
            sess.menu.getSlot(target).set(grown);
        }
        if (target == 0) {
            // 左槽换成新物品：名字按原版规则清空
            sess.pendingName = "";
        }
        inv.setChanged();
        // 关键：原版铁砧的结果是靠 AnvilMenu.createResult() 现算的，
        // 我们没挂容器，容器不会替我们调，这里必须自己调一次，否则结果槽永远是空的
        sess.menu.createResult();
    }

    private static int pickTarget(AnvilMenu menu, ItemStack stack) {
        ItemStack s0 = menu.getSlot(0).getItem();
        ItemStack s1 = menu.getSlot(1).getItem();
        // 左槽有东西：同类叠到左槽，能当材料/同类叠到材料槽，其它一律拒绝（不许乱塞）
        if (!s0.isEmpty()) {
            if (ItemStack.isSameItemSameTags(s0, stack) && s0.getCount() < s0.getMaxStackSize()) {
                return 0;
            }
            if (!s1.isEmpty() && ItemStack.isSameItemSameTags(s1, stack)
                    && s1.getCount() < s1.getMaxStackSize()) {
                return 1;
            }
            if (s1.isEmpty()) {
                return 1;
            }
            return -1;
        }
        // 左槽空：材料槽有东西时优先叠材料，否则这个物品进左槽
        if (!s1.isEmpty()) {
            if (ItemStack.isSameItemSameTags(s1, stack) && s1.getCount() < s1.getMaxStackSize()) {
                return 1;
            }
            return 0;
        }
        // 两个槽都空：带耐久/带附魔的东西当主物品，别的当材料（钻石、铁锭、附魔书都进材料槽）
        if (stack.is(net.minecraft.world.item.Items.ENCHANTED_BOOK)) {
            return 1;
        }
        boolean looksLikeWeapon = stack.isDamageableItem() || stack.isEnchanted();
        return looksLikeWeapon ? 0 : 1;
    }

    private static void takeInput(ServerPlayer player, Sess sess, int slot) {
        if (slot != 0 && slot != 1) {
            return;
        }
        ItemStack stack = sess.menu.getSlot(slot).getItem();
        if (stack.isEmpty()) {
            return;
        }
        sess.menu.getSlot(slot).set(ItemStack.EMPTY);
        giveBack(player, stack);
        sess.menu.createResult();
    }

    private static void takeResult(ServerPlayer player, Sess sess) {
        ItemStack result = sess.menu.getSlot(2).getItem();
        if (result.isEmpty()) {
            return;
        }
        int cost = sess.menu.getCost();
        boolean creative = player.getAbilities().instabuild;
        if (!creative && cost > 0 && player.experienceLevel < cost) {
            player.displayClientMessage(net.minecraft.network.chat.Component.literal(
                    "经验不够：这次要 " + cost + " 级，你只有 " + player.experienceLevel + " 级"), true);
            return;
        }
        ItemStack taken = result.copy();
        // 原版结算：扣等级经验、消耗材料、清结果槽（ItemCombinerMenu 的结果槽自己会处理）
        sess.menu.getSlot(2).onTake(player, taken);
        sess.menu.getSlot(2).set(ItemStack.EMPTY);
        sess.menu.createResult();
        sess.pendingName = "";
        giveBack(player, taken);
        player.getInventory().setChanged();
    }

    private static void giveBack(ServerPlayer player, ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        ItemStack copy = stack.copy();
        if (!player.getInventory().add(copy)) {
            player.drop(copy, false);
        }
    }

    // ------------------------------------------------------------------ 同步

    private static void sync(ServerPlayer player, Sess sess) {
        ItemStack s0 = sess.menu.getSlot(0).getItem().copy();
        ItemStack s1 = sess.menu.getSlot(1).getItem().copy();
        ItemStack s2 = sess.menu.getSlot(2).getItem().copy();
        int cost = sess.menu.getCost();
        String name = sess.pendingName;
        if (name.isEmpty() && !s0.isEmpty() && s0.hasCustomHoverName()) {
            name = s0.getHoverName().getString();
        }
        JiuweiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                new JiuweiNetwork.AnvilSyncPacket(s0, s1, s2, cost, name, true));
    }

    /** 自测/排查用：把引擎现在的状态拼成一行文字 */
    public static String debugState(ServerPlayer player) {
        Sess sess = SESSIONS.get(player.getUUID());
        if (sess == null) {
            return "无引擎";
        }
        ItemStack s0 = sess.menu.getSlot(0).getItem();
        ItemStack s1 = sess.menu.getSlot(1).getItem();
        ItemStack s2 = sess.menu.getSlot(2).getItem();
        return "左=" + s0 + " 材=" + s1 + " 果=" + s2 + " 代价=" + sess.menu.getCost()
                + " 经验=" + player.experienceLevel;
    }

    /** 保存/退出时把槽里的东西还回去，别让人丢装备 */
    @Mod.EventBusSubscriber(modid = com.ziyete.jiuwei.JiuweiMod.MODID)
    public static final class Events {

        @SubscribeEvent
        public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
            if (event.getEntity() instanceof ServerPlayer sp) {
                close(sp);
            }
        }

        @SubscribeEvent
        public static void onServerTick(TickEvent.ServerTickEvent event) {
            if (event.phase != TickEvent.Phase.END || SESSIONS.isEmpty()) {
                return;
            }
            long now = System.currentTimeMillis();
            SESSIONS.entrySet().removeIf(e -> {
                if (e.getValue().player.hasDisconnected()) {
                    return true;
                }
                if (now - e.getValue().touched > 10 * 60 * 1000L) {
                    ServerPlayer owner = e.getValue().player;
                    ItemStack a = e.getValue().menu.getSlot(0).getItem().copy();
                    ItemStack b = e.getValue().menu.getSlot(1).getItem().copy();
                    giveBack(owner, a);
                    giveBack(owner, b);
                    return true;
                }
                return false;
            });
        }
    }
}
