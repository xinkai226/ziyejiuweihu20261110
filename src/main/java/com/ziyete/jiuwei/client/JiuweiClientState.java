package com.ziyete.jiuwei.client;

/**
 * 客户端侧缓存的链接形态 / 金币 / 倒地状态（由服务端同步包写入）。
 */
public final class JiuweiClientState {

    private static volatile boolean linked = false;
    private static volatile int variant = 0;
    /**
     * 链接态挂在哪个伙伴身上：0 = 九尾（狐狸形态 · 冰/紫肤色），1 = 霜风狼。
     * 0.6.23：按 J 链接按"当前上场的那只"走，客户端靠这个选该画哪套模型。
     */
    private static volatile int linkedKind = 0;
    private static volatile int coins = 0;
    private static volatile boolean downed = false;
    private static volatile int downedSeconds = 0;
    private static volatile boolean downedHasKit = false;
    /** 免费自救还剩几次（服务端同步） */
    private static volatile int freeRescue = 0;
    /** 背包里自救包数量（服务端同步） */
    private static volatile int kitCount = 0;
    /** 自救读条剩余 tick（按下 X 后客户端自己倒计时，服务端才是真判定） */
    private static volatile int selfRescueTicks = 0;
    /** 救援队友的读条（服务端每 5 tick 发一次真实进度，0.6 秒没新包就自动收掉） */
    private static volatile float rescueBar = 0.0F;
    private static volatile String rescueBarName = "";
    private static volatile boolean rescueBarFast = false;
    private static volatile long rescueBarUntil = 0L;
    /** 长按 C 放弃的已按住 tick（0 = 没按，60 = 满 3 秒该发了） */
    private static volatile int giveUpTicks = 0;
    /** 铭刻掩码（服务端 MarkSyncPacket 同步）：客户端算挖速 / 换弹要用 */
    private static volatile int markMask = 0;
    /** 每个铭刻的等级（下标 = 位序，0 = 未铭刻） */
    private static volatile int[] markLevels = new int[13];

    public static void setMarks(int mask, int[] levels) {
        markMask = mask;
        if (levels != null) {
            markLevels = levels.clone();
        }
    }

    public static void setMarks(int mask) {
        setMarks(mask, null);
    }

    public static boolean hasMark(int bit) {
        return (markMask & bit) != 0;
    }

    /** 某一项的等级（0 = 未铭刻） */
    public static int markLevel(int bit) {
        int idx = Integer.numberOfTrailingZeros(bit);
        if (idx < 0 || idx >= markLevels.length) {
            return 0;
        }
        return markLevels[idx];
    }

    /** 铭刻数量（已拥有几个） */
    public static int markCount() {
        return Integer.bitCount(markMask & 0x1FFF);
    }

    /** 快速挖掘铭刻（客户端） */
    public static boolean hasQuickMiningMark() {
        return hasMark(com.ziyete.jiuwei.link.ArmorPlates.BIT_QUICK_MINING);
    }

    /** 伞开着（服务端同步过来，客户端据此把自己的下落速度钉成缓降） */
    private static volatile boolean parachuteOpen = false;

    /** 商店目录（由服务端 ShopCatalogPacket 填充） */
    private static volatile int shopKind = 0;
    private static volatile String shopTitle = "";
    private static volatile java.util.List<String[]> shopEntries = java.util.List.of();
    private static volatile java.util.List<String> shopInstalled = java.util.List.of();
    private static volatile long shopVersion = 0L;
    /** 商店里"找回九尾蛋"这一格要不要显示（服务端判定：没绑九尾、背包没蛋、地上也没蛋） */
    private static volatile boolean eggRestock = false;

    /** 开局出生选择界面（服务端发来"该选了"） */
    private static volatile boolean spawnChoicePending = false;

    /** 宠物头像：0 隐藏（没绑 / 走散）· 1 活着 · 2 复活倒计时（FoxHudPacket 每秒写入） */
    private static volatile byte foxHudState = 0;
    private static volatile int foxHudVariant = 0;
    private static volatile int foxHudSeconds = 0;

    public static void setFoxHud(byte state, int variant, int seconds) {
        foxHudState = state;
        // 0 冰九尾 / 1 紫夜 / 2 霜风狼：以前夹在 0..1，霜风狼的 2 会被压成紫夜脸（0.6.27 修）
        foxHudVariant = Math.max(0, Math.min(2, variant));
        foxHudSeconds = Math.max(0, seconds);
    }

    public static byte getFoxHudState() {
        return foxHudState;
    }

    public static int getFoxHudVariant() {
        return foxHudVariant;
    }

    public static int getFoxHudSeconds() {
        return foxHudSeconds;
    }

    /** 霜狼群数量（服务端每 5 秒对一次账，WolfPackPacket 写入；0 = 没有狼群） */
    private static volatile int wolfPackCount = 0;

    public static void setWolfPackCount(int n) {
        wolfPackCount = Math.max(0, n);
    }

    public static int wolfPackCount() {
        return wolfPackCount;
    }

    /** 掉线 / 换维度时清零，避免旧数量挂着 */
    public static void resetWolfPack() {
        wolfPackCount = 0;
    }

    private JiuweiClientState() {}

    public static void setLinked(boolean value, int foxVariant) {
        setLinked(value, foxVariant, 0);
    }

    /** kind：0 = 九尾形态，1 = 霜风狼形态 */
    public static void setLinked(boolean value, int foxVariant, int kind) {
        linked = value;
        variant = Math.max(0, Math.min(1, foxVariant));
        linkedKind = Math.max(0, Math.min(1, kind));
    }

    public static boolean isLinked() {
        return linked;
    }

    public static int linkedKind() {
        return linkedKind;
    }

    /** 合体态是不是霜风狼（渲染要画狼那套模型） */
    public static boolean isWolfForm() {
        return linked && linkedKind == 1;
    }

    public static int getVariant() {
        return variant;
    }

    public static void setCoins(int value) {
        coins = Math.max(0, value);
    }

    public static int getCoins() {
        return coins;
    }

    public static void setParachute(boolean open) {
        parachuteOpen = open;
    }

    public static boolean isParachuteOpen() {
        return parachuteOpen;
    }

    public static void setDowned(boolean value, int seconds, boolean hasKit,
                                 int selfTicks, int freeLeft, int kits) {
        downed = value;
        downedSeconds = Math.max(0, seconds);
        downedHasKit = hasKit;
        freeRescue = Math.max(0, freeLeft);
        kitCount = Math.max(0, kits);
        // 服务端才是真判定：它的读条数比本地小就听它的；为 0 就是没在读条
        int synced = Math.max(0, selfTicks);
        if (synced == 0) {
            selfRescueTicks = 0;
        } else if (selfRescueTicks <= 0) {
            selfRescueTicks = synced;
        } else {
            selfRescueTicks = Math.min(selfRescueTicks, synced + 2);
        }
    }

    /** 免费自救还剩几次 */
    public static int getFreeRescue() {
        return freeRescue;
    }

    /** 背包里自救包数量 */
    public static int getKitCount() {
        return kitCount;
    }

    public static boolean isDowned() {
        return downed;
    }

    public static int getDownedSeconds() {
        return downedSeconds;
    }

    public static void startSelfRescue() {
        selfRescueTicks = 100;
    }

    /** 长按开始：只在没读条的时候起，别每 tick 重置（否则进度永远走不动） */
    public static void beginSelfRescue() {
        if (selfRescueTicks <= 0) {
            selfRescueTicks = 100;
        }
    }

    /** 松手：本地条立刻收掉（服务端那边也会按心跳超时清掉） */
    public static void stopSelfRescue() {
        selfRescueTicks = 0;
    }

    /** 每 tick 调一次（不是每帧！）：本地倒计时，服务端同步会来纠正 */
    public static void tickSelfRescue() {
        if (selfRescueTicks <= 0) {
            return;
        }
        if (!downed) {
            selfRescueTicks = 0;
            return;
        }
        selfRescueTicks--;
    }

    /** 正在自救读条吗（按下 X 的同一帧就是要画条的那一帧，不能等到有进度才画） */
    public static boolean isSelfRescuing() {
        return downed && selfRescueTicks > 0;
    }

    /** 读条进度 0~1；0 表示没在读条 */
    public static float selfRescueProgress() {
        if (!downed || selfRescueTicks <= 0) {
            return 0.0F;
        }
        return (100 - selfRescueTicks) / 100.0F;
    }

    public static boolean hasSelfRescueKit() {
        return downedHasKit;
    }

    /** 服务端下发的救援进度：正在救谁、救了多少 */
    public static void setRescueBar(float progress, String name, boolean fast) {
        rescueBar = Math.max(0.0F, Math.min(1.0F, progress));
        rescueBarName = name == null ? "" : name;
        rescueBarFast = fast;
        rescueBarUntil = System.currentTimeMillis() + 600L;
    }

    /** 现在该不该画救援读条（0 = 不画） */
    public static float rescueBarProgress() {
        return System.currentTimeMillis() < rescueBarUntil ? rescueBar : 0.0F;
    }

    public static String rescueBarName() {
        return System.currentTimeMillis() < rescueBarUntil ? rescueBarName : "";
    }

    public static boolean rescueBarFast() {
        return rescueBarFast;
    }

    /** 长按 C 放弃：满 60 tick（3 秒）才算按够 */
    public static final int GIVE_UP_TICKS = 60;

    /** 每 tick 调：按着 +1，松手归零；倒地结束也归零 */
    public static void tickGiveUp(boolean holding) {
        if (!downed) {
            giveUpTicks = 0;
            return;
        }
        if (holding) {
            if (giveUpTicks < GIVE_UP_TICKS) {
                giveUpTicks++;
            }
        } else {
            giveUpTicks = 0;
        }
    }

    /** 已经按住几 tick（给调试用） */
    public static int getGiveUpTicks() {
        return giveUpTicks;
    }

    /** 按够 3 秒了吗（调用方发完包要主动 resetGiveUp） */
    public static boolean isGiveUpReady() {
        return downed && giveUpTicks >= GIVE_UP_TICKS;
    }

    public static void resetGiveUp() {
        giveUpTicks = 0;
    }

    /** 正在长按放弃（进度 > 0 才画红条） */
    public static boolean isGivingUp() {
        return downed && giveUpTicks > 0;
    }

    /** 放弃读条进度 0~1（按满 3 秒 = 1） */
    public static float giveUpProgress() {
        if (!downed || giveUpTicks <= 0) {
            return 0.0F;
        }
        return Math.min(1.0F, giveUpTicks / (float) GIVE_UP_TICKS);
    }

    public static void setShopCatalog(int kind, String title,
                                      java.util.List<String[]> entries, java.util.List<String> installed) {
        shopKind = kind;
        shopTitle = title == null ? "" : title;
        shopEntries = entries == null ? java.util.List.of() : entries;
        shopInstalled = installed == null ? java.util.List.of() : installed;
        shopVersion++;
    }

    public static int getShopKind() {
        return shopKind;
    }

    public static String getShopTitle() {
        return shopTitle;
    }

    public static java.util.List<String[]> getShopEntries() {
        return shopEntries;
    }

    public static java.util.List<String> getShopInstalled() {
        return shopInstalled;
    }

    public static long getShopVersion() {
        return shopVersion;
    }

    public static void setEggRestock(boolean value) {
        eggRestock = value;
    }

    public static boolean isEggRestock() {
        return eggRestock;
    }

    public static void setSpawnChoicePending(boolean value) {
        spawnChoicePending = value;
    }

    public static boolean isSpawnChoicePending() {
        return spawnChoicePending;
    }

    /** 把 "tacz.gun.ak47.name" 这种键翻成当前语言；翻不出来就退回短名 */
    public static String translate(String key) {
        if (key == null || key.isBlank()) {
            return "";
        }
        String out = net.minecraft.network.chat.Component.translatable(key).getString();
        if (!out.equals(key)) {
            return out;
        }
        String shortName = key;
        if (shortName.endsWith(".name")) {
            shortName = shortName.substring(0, shortName.length() - 5);
        }
        int dot = shortName.lastIndexOf('.');
        return dot >= 0 ? shortName.substring(dot + 1) : shortName;
    }

    public static void clear() {
        linked = false;
        variant = 0;
        coins = 0;
        downed = false;
        downedSeconds = 0;
        downedHasKit = false;
        ultKills = 0;
        ultKind = -1;
        ultTicks = 0;
        boomTicks = 0;
        boomKind = -1;
        SkillClientState.clear();
    }

    // ===== 终极轮盘（K）：击杀充能 + 释放后的 10 秒读秒 =====

    /** 已攒的击杀数（服务端同步，满 30 可放） */
    private static volatile int ultKills = 0;
    /** 正在读秒的终极技能：-1 = 没有，0 = 究极巨化，1 = 核弹 */
    private static volatile int ultKind = -1;
    /** 读秒剩余 tick（客户端自己递减，服务端只在开始/结束时同步） */
    private static volatile int ultTicks = 0;

    public static void setUltimate(int kills, int kind, int ticks) {
        ultKills = Math.max(0, kills);
        ultKind = kind;
        ultTicks = Math.max(0, ticks);
    }

    public static void tickUltimate() {
        if (ultTicks > 0) {
            ultTicks--;
            if (ultTicks == 0) {
                ultKind = -1;
            }
        }
    }

    public static int ultimateKills() {
        return ultKills;
    }

    /** 正在读秒的终极技能：-1 = 没有 */
    public static int ultimateKind() {
        return ultTicks > 0 ? ultKind : -1;
    }

    public static int ultimateTicks() {
        return ultTicks;
    }

    /** 能不能放（击杀攒满 30 且没有正在读秒的） */
    public static boolean ultimateReady() {
        return ultKills >= com.ziyete.jiuwei.link.Ultimate.NEED_KILLS && ultTicks <= 0;
    }

    // ===== 终极技能"落地"的表现：屏幕闪白 + 镜头抖动 =====

    /** 落地特效剩余 tick（服务端发 UltimateBoomPacket 时置上） */
    private static volatile int boomTicks = 0;
    private static volatile int boomKind = -1;

    public static void startBoom(int kind) {
        boomKind = kind;
        boomTicks = 45;
    }

    public static void tickBoom() {
        if (boomTicks > 0) {
            boomTicks--;
        }
    }

    public static int boomTicks() {
        return boomTicks;
    }

    public static int boomKind() {
        return boomKind;
    }

}
