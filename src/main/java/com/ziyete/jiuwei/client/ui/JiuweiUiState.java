package com.ziyete.jiuwei.client.ui;

import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * 面板的本地状态（纯客户端）：技能配装、行囊内容、护甲板、冰弹属性。
 * 技能配装 / 行囊 / 护甲板由服务端回推，客户端只做展示。
 */
public final class JiuweiUiState {

    public static final int BIT_SMITE = 1;
    public static final int BIT_ICE = 2;
    public static final int BIT_WEATHER = 8;
    public static final int BIT_CHANT = 16;

    /** 默认只带三个：天罚 / 冰弹 / 吟唱复活 */
    public static final int DEFAULT_LOADOUT = BIT_SMITE | BIT_ICE | BIT_CHANT;

    private static int loadout = DEFAULT_LOADOUT;
    private static int previewVariant = 0;
    private static int element = 0;
    private static List<ItemStack> bag = new ArrayList<>();
    private static int bagLevel = 0;
    private static List<ItemStack> secure = new ArrayList<>();
    /** 玩家背包快照（36 格：0~26 主背包、27~35 快捷栏），行囊面板像箱子一样下半区显示 */
    private static List<ItemStack> inventory = new ArrayList<>();
    private static int plateMax = 3;
    private static int plateCur = 450;

    private JiuweiUiState() {}

    public static int getLoadout() {
        return loadout;
    }

    public static void setLoadout(int mask) {
        loadout = mask & (BIT_SMITE | BIT_ICE | BIT_WEATHER | BIT_CHANT);
    }

    public static int equippedCount() {
        int n = 0;
        for (int bit : new int[]{BIT_SMITE, BIT_ICE, BIT_WEATHER, BIT_CHANT}) {
            if ((loadout & bit) != 0) {
                n++;
            }
        }
        return n;
    }

    public static boolean has(int bit) {
        return (loadout & bit) != 0;
    }

    public static int getPreviewVariant() {
        return previewVariant;
    }

    public static void setPreviewVariant(int v) {
        previewVariant = Math.floorMod(v, 2);
    }

    public static List<ItemStack> getBag() {
        return bag;
    }

    public static void setBag(List<ItemStack> stacks) {
        bag = new ArrayList<>(stacks);
    }

    public static void setBag(List<ItemStack> stacks, int level, List<ItemStack> secureList) {
        bag = new ArrayList<>(stacks);
        bagLevel = level;
        secure = new ArrayList<>(secureList);
    }

    /** 行囊等级（0~10），容量 = 20 + 10×等级 */
    public static int getBagLevel() {
        return bagLevel;
    }

    public static List<ItemStack> getSecure() {
        return secure;
    }

    public static ItemStack getSecureSlot(int i) {
        return i >= 0 && i < secure.size() ? secure.get(i) : ItemStack.EMPTY;
    }

    public static ItemStack getBagSlot(int i) {
        return i >= 0 && i < bag.size() ? bag.get(i) : ItemStack.EMPTY;
    }

    public static List<ItemStack> getInventory() {
        return inventory;
    }

    public static void setInventory(List<ItemStack> stacks) {
        inventory = new ArrayList<>(stacks);
    }

    /** 背包快照的第 i 格（0~26 主背包、27~35 快捷栏） */
    public static ItemStack getInvSlot(int i) {
        return i >= 0 && i < inventory.size() ? inventory.get(i) : ItemStack.EMPTY;
    }

    public static int getElement() {
        return element;
    }

    public static void setElement(int e) {
        element = Math.floorMod(e, 5);
    }

    public static int getPlateMax() {
        return plateMax;
    }

    public static int getPlateCur() {
        return plateCur;
    }

    public static void setPlates(int max, int cur) {
        plateMax = Math.max(1, max);
        plateCur = Math.max(0, cur);
    }
}
