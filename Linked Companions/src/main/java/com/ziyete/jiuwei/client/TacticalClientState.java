package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.network.JiuweiNetwork;
import com.ziyete.jiuwei.network.TacticalEquipPacket;
import com.ziyete.jiuwei.network.TacticalSyncPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;

/**
 * 客户端侧 Q/E 槽状态缓存（HUD 与独立界面共用），只在收到 {@link TacticalSyncPacket} 时整份替换。
 *
 * <p>0.6.77：槽内容改成服务端下发的真物品栈（{@code stacks}），不再回本地背包找那一格。
 * 以前"槽画的是背包里那一格"的做法会让同一件东西在背包和槽上同时出现，看着像装备没生效。
 */
public final class TacticalClientState {

    private static final String[] KIND = new String[2];
    private static final String[] ITEM_ID = {"", ""};
    private static final String[] SKILL_ID = {"", ""};
    private static final String[] BIND_KEY = {"", ""};
    private static final String[] NAME = {"", ""};
    private static final CompoundTag[] STACK_TAG = new CompoundTag[2];
    private static final ItemStack[] STACK = {ItemStack.EMPTY, ItemStack.EMPTY};

    private static int throwLimit = 2;
    private static int extraThrowLevel = 0;
    private static int recycleLevel = 0;
    private static int recycleInterval = 0;
    private static int expandLevel = 0;
    private static int aimLevel = 0;
    private static boolean linked = false;
    private static boolean ready = false;

    /** 0.6.78：SSC 技能清单（服务端下发的那份，已翻成本地语言） */
    private static boolean sscInstalled = false;
    private static boolean sscReady = false;
    private static java.util.List<String[]> sscSkills = java.util.List.of();

    private TacticalClientState() {}

    public static void apply(TacticalSyncPacket msg) {
        for (int i = 0; i < 2; i++) {
            KIND[i] = msg.kinds[i];
            ITEM_ID[i] = msg.itemIds[i];
            SKILL_ID[i] = msg.skillIds[i];
            BIND_KEY[i] = msg.bindKeys[i];
            NAME[i] = msg.names[i];
            STACK_TAG[i] = msg.stacks[i];
            STACK[i] = (msg.stacks[i] == null || msg.stacks[i].isEmpty())
                    ? ItemStack.EMPTY : ItemStack.of(msg.stacks[i]);
        }
        throwLimit = msg.throwLimit;
        extraThrowLevel = msg.extraThrowLevel;
        recycleLevel = msg.recycleLevel;
        recycleInterval = msg.recycleInterval;
        expandLevel = msg.expandLevel;
        aimLevel = msg.aimLevel;
        linked = msg.linked;
        ready = true;

        sscInstalled = msg.sscInstalled;
        java.util.List<String[]> rows = new java.util.ArrayList<>();
        for (int i = 0; i < msg.sscNames.length; i++) {
            rows.add(new String[]{translate(msg.sscNameKeys[i], msg.sscNames[i]),
                    msg.sscSubs[i], msg.sscTags[i], msg.sscIds[i], msg.sscKeys[i]});
        }
        sscSkills = rows;
        sscReady = true;
    }

    /** 语言键优先，翻不到就用服务端给的兜底名（英文/中文都可能是） */
    private static String translate(String key, String fallback) {
        if (key == null || key.isEmpty()) {
            return fallback == null ? "" : fallback;
        }
        try {
            String t = net.minecraft.network.chat.Component.translatable(key).getString();
            if (t != null && !t.isEmpty() && !t.equals(key)) {
                return t.replaceAll("§.", "").trim();
            }
        } catch (Throwable ignored) {
        }
        return fallback == null ? "" : fallback;
    }

    /** 服务端有没有发过 SSC 清单（没发过时才让界面回落到本地读） */
    public static boolean sscReady() {
        return sscReady;
    }

    /** 服务端视角装了没装 SSC */
    public static boolean sscInstalled() {
        return sscInstalled;
    }

    /** 当前形态可装技能：{显示名, 副行, 状态标签, skillId, bindKey} */
    public static java.util.List<String[]> sscSkills() {
        return sscSkills;
    }


    public static boolean ready() {
        return ready;
    }

    public static boolean linked() {
        return linked;
    }

    public static boolean isEmpty(int which) {
        return KIND[which] == null || KIND[which].isEmpty();
    }

    public static boolean isItem(int which) {
        return "item".equals(KIND[which]);
    }

    public static boolean isSkill(int which) {
        return "skill".equals(KIND[which]);
    }

    public static String skillName(int which) {
        return NAME[which] == null ? "" : NAME[which];
    }

    public static String skillId(int which) {
        return SKILL_ID[which] == null ? "" : SKILL_ID[which];
    }

    /** SSC 的键名（active_skill_N），按 Q/E 时按它代发 */
    public static String skillBindKey(int which) {
        return BIND_KEY[which] == null ? "" : BIND_KEY[which];
    }

    public static String itemId(int which) {
        return ITEM_ID[which] == null ? "" : ITEM_ID[which];
    }

    /** 槽内物品栈（服务端下发的那份，不再回背包取） */
    public static ItemStack stackOf(int which) {
        if (!isItem(which)) {
            return ItemStack.EMPTY;
        }
        ItemStack s = STACK[which];
        return s == null ? ItemStack.EMPTY : s;
    }

    public static int count(int which) {
        return stackOf(which).getCount();
    }

    public static int throwLimit() {
        return throwLimit;
    }

    public static int extraThrowLevel() {
        return extraThrowLevel;
    }

    public static int recycleLevel() {
        return recycleLevel;
    }

    public static int recycleInterval() {
        return recycleInterval;
    }

    public static int expandLevel() {
        return expandLevel;
    }

    public static int aimLevel() {
        return aimLevel;
    }

    /** 槽内是不是有东西（技能也算有） */
    public static boolean filled(int which) {
        return !isEmpty(which) && (!isItem(which) || !stackOf(which).isEmpty());
    }

    // ------------------------------------------------------------ 发包

    public static void requestEquipItem(int which, int invIndex) {
        JiuweiNetwork.CHANNEL.sendToServer(TacticalEquipPacket.equipItem(which, invIndex));
    }

    public static void requestEquipSkill(int which, String skillId, String name) {
        JiuweiNetwork.CHANNEL.sendToServer(TacticalEquipPacket.equipSkill(which, skillId, name));
    }

    /** 带 SSC 键名的装入（0.6.77 起用这个，Q/E 时按这个键精确代发） */
    public static void requestEquipSkill(int which, String skillId, String name, String bindKey) {
        JiuweiNetwork.CHANNEL.sendToServer(
                TacticalEquipPacket.equipSkill(which, skillId, name, bindKey));
    }

    public static void requestClear(int which) {
        JiuweiNetwork.CHANNEL.sendToServer(TacticalEquipPacket.clear(which));
    }

    public static void requestTrigger(int which) {
        JiuweiNetwork.CHANNEL.sendToServer(TacticalEquipPacket.trigger(which));
    }
}
