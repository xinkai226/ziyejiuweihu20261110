package com.ziyete.jiuwei.link;

import com.ziyete.jiuwei.network.JiuweiNetwork;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;

import java.util.Random;

/**
 * 霜风狼的通用台词池（0.6.31）。
 *
 * 口径：走现有字幕条（{@link JiuweiNetwork#sendWolfDialogue}），名字「霜风狼」是与冰九尾同一支蓝，
 * 台词白色。这里只负责"什么时候说什么"，不负责画。
 *
 * 触发点（已接）：
 * - SPAWN  召出来 / 换上场
 * - LINK   合体（玩家套上狼）
 * - UNLINK 分离回宠物态
 * - KILL   狼自己咬死目标
 * - SAVE   主人倒地时走到身边开始护着
 * - CHAT   闲置闲聊（服务端每 10 秒掷一次，命中才说，避免刷屏）
 *
 * 台词池按"事件"分组，同一事件内随机且不会连着说同一条；CHAT 有 45 秒冷却。
 */
public final class WolfLines {

    public static final int SPAWN = 0;
    public static final int LINK = 1;
    public static final int UNLINK = 2;
    public static final int KILL = 3;
    public static final int SAVE = 4;
    public static final int CHAT = 5;

    /** 上次说话的时间（gameTick），按事件分开记，互不挤占 */
    private static final String TAG_LAST = "jiuwei:wolf_line_last";
    /** 同一事件上一次说的是第几条，避免连续重复 */
    private static final String TAG_IDX = "jiuwei:wolf_line_idx";

    /** 闲聊最小间隔 45 秒；事件台词 4 秒内不重复 */
    private static final long CHAT_GAP = 900L;
    private static final long EVENT_GAP = 80L;

    private static final String[][] POOL = {
            // SPAWN
            {
                    "叫我来做什么。风里已经有味道了。",
                    "我到了。你走前面，我断后。",
                    "别怕，我闻得到那些东西在哪儿。",
                    "又是这片草地。我记得这块石头。",
            },
            // LINK
            {
                    "抓紧我。风会托着你。",
                    "刀在嘴里，别乱动。",
                    "合上了。现在你的手就是我的牙。",
                    "跟紧，别在半路松手。",
            },
            // UNLINK
            {
                    "先放我下来。这样打不痛快。",
                    "我在这儿等你，别走太远。",
                    "分开一会儿。你自己小心。",
                    "去吧。我盯着你后背。",
            },
            // KILL
            {
                    "下一个。",
                    "牙还没热。",
                    "别让它们围上来。",
                    "这血是冷的，不好闻。",
                    "站着别动，剩下的我来。",
            },
            // SAVE
            {
                    "别闭眼。我在这儿。",
                    "撑住。它们不敢过来。",
                    "起来。趴着不是你的样子。",
                    "我把路清开了，你只管站。",
            },
            // CHAT
            {
                    "风往东边吹，那边有活物的味道。",
                    "你身上那件衣服该换了，全是血。",
                    "再往北走，雪会更深，走慢点。",
                    "我不明白你为什么总往高处爬。",
                    "刀磨过了。别拿它去砍木头。",
                    "那头狐狸又在看你。它不放心你。",
                    "夜里有动静。我醒着。",
                    "你要是累了，就靠一会儿，我盯着。",
                    "这地方的水是甜的，别喝那口井里的。",
                    "记得那次你差点掉下去吗。我叼住了你。",
            },
    };

    private static final Random RNG = new Random();

    private WolfLines() {}

    /** 说一条该事件的台词。服务端调用。 */
    public static void say(ServerPlayer player, int event) {
        if (player == null || event < 0 || event >= POOL.length) {
            return;
        }
        CompoundTag data = player.getPersistentData();
        long now = player.level().getGameTime();
        long gap = event == CHAT ? CHAT_GAP : EVENT_GAP;
        String lastKey = TAG_LAST + "_" + event;
        if (now - data.getLong(lastKey) < gap) {
            return;
        }
        String[] pool = POOL[event];
        int lastIdx = data.getInt(TAG_IDX + "_" + event);
        int idx = RNG.nextInt(pool.length);
        // 池子大于 1 时避免重复上一条
        if (pool.length > 1 && idx == lastIdx) {
            idx = (idx + 1) % pool.length;
        }
        data.putLong(lastKey, now);
        data.putInt(TAG_IDX + "_" + event, idx);
        JiuweiNetwork.sendWolfDialogue(player, pool[idx]);
    }

    /**
     * 闲置闲聊：服务端每 10 秒调一次，1/3 概率真说话。
     * 合体态和宠物态都说（他一直在玩家身边）。
     */
    public static void maybeChat(ServerPlayer player) {
        if (player == null) {
            return;
        }
        if (RNG.nextInt(3) != 0) {
            return;
        }
        say(player, CHAT);
    }
}
