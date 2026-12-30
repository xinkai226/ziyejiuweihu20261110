package com.ziyete.jiuwei.link;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.dialogue.FoxDialogue;
import com.ziyete.jiuwei.dialogue.JiuweiLines;
import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 九尾蛋"被丢出一天"事件。
 *
 * 触发条件（两条任一）：
 *   1. 玩家把九尾蛋丢出去，游戏内满一天（24000 tick）还没捡回背包
 *   2. 蛋在期间直接消失了（烧掉 / 掉虚空 / 掉落物超时 / 被别的东西销毁）
 *
 * 触发后：
 *   - 蛋会传送到玩家身边（重新生成一枚实体蛋），玩家被定在原地
 *   - 蛋里传来"？？？"的声音，玩家在输入框里回复「能」或「不能」
 *   - 能   -> 当场孵化，直接绑定
 *   - 不能 -> 再问一次「确认」/「不确认」，两个分支都走"紫夜离开"：蛋消失 + 成就「独自行动」
 *            并且之后这位玩家在九尾行商那里再也买不到蛋
 *
 * 定身期间服务端每 tick 把玩家钉回锚点，所以只能站在原地打字。
 */
public final class EggEvent {

    /** 被紫夜拒绝过、行商不再卖蛋给这位玩家的标记 */
    public static final String TAG_EGG_BANNED = "jiuwei:egg_refused";

    /** 游戏内一天 = 24000 tick */
    private static final long WAIT_TICKS = 24000L;
    /** 对话 2 分钟没回，按"不确认"收场，避免玩家被永久定住 */
    private static final int TALK_TIMEOUT_TICKS = 2400;

    private static final Map<UUID, Watch> WATCHES = new HashMap<>();
    private static final Map<UUID, Talk> TALKS = new HashMap<>();

    /** 被丢出去的蛋 */
    private static final class Watch {
        final UUID egg;
        final long start;

        Watch(UUID egg, long start) {
            this.egg = egg;
            this.start = start;
        }
    }

    /** 正在进行的对话 */
    private static final class Talk {
        final int stage;
        final double x;
        final double y;
        final double z;
        final UUID eggEntity;
        int ticks;

        Talk(int stage, double x, double y, double z, UUID eggEntity) {
            this.stage = stage;
            this.x = x;
            this.y = y;
            this.z = z;
            this.eggEntity = eggEntity;
        }
    }

    private EggEvent() {}

    // ───────────────────────── 监听 ─────────────────────────

    /** 玩家把九尾蛋丢出去：开始计时 */
    public static void onToss(ServerPlayer player, ItemEntity item) {
        if (item == null || !item.getItem().is(JiuweiMod.JIUWEI_FOX_SPAWN_EGG.get())) {
            return;
        }
        WATCHES.put(player.getUUID(), new Watch(item.getUUID(), player.level().getGameTime()));
    }

    /** 每 20 tick 由 PlayerTick 调用：查蛋还在不在、到点没到点 */
    public static void tick(ServerPlayer player, MinecraftServer server) {
        UUID id = player.getUUID();
        Talk talk = TALKS.get(id);
        if (talk != null) {
            talk.ticks += 20;
            if (talk.ticks >= TALK_TIMEOUT_TICKS) {
                // 玩家一直不回：按"不确认"收场
                leave(player, talk, false);
            }
            return;
        }
        Watch w = WATCHES.get(id);
        if (w == null) {
            return;
        }
        // 已经捡回背包（或箱子外的任何槽位）：作废
        if (countEggs(player) > 0) {
            WATCHES.remove(id);
            return;
        }
        Entity egg = findEntity(server, w.egg);
        long now = player.level().getGameTime();
        boolean gone = egg == null || !egg.isAlive();
        if (gone || (now - w.start) >= WAIT_TICKS) {
            WATCHES.remove(id);
            // 原来那枚还在地上的话先收走，避免变出两枚蛋
            if (egg != null) {
                egg.discard();
            }
            begin(player);
        }
    }

    // ───────────────────────── 定身 ─────────────────────────

    /** PlayerTick START：把正在对话的玩家钉在原地 */
    public static void hold(ServerPlayer player) {
        Talk t = TALKS.get(player.getUUID());
        if (t == null) {
            return;
        }
        player.setDeltaMovement(0.0D, 0.0D, 0.0D);
        player.setSprinting(false);
        player.fallDistance = 0.0F;
        if (player.distanceToSqr(t.x, t.y, t.z) > 0.0004D) {
            player.setPos(t.x, t.y, t.z);
        }
    }

    // ───────────────────────── 开局 ─────────────────────────

    private static void begin(ServerPlayer player) {
        ServerLevel level = (ServerLevel) player.level();
        double angle = Math.toRadians(player.getYRot());
        double x = player.getX() - Math.sin(angle) * 2.0D;
        double z = player.getZ() + Math.cos(angle) * 2.0D;
        double y = player.getY();

        ItemStack eggStack = new ItemStack(JiuweiMod.JIUWEI_FOX_SPAWN_EGG.get(), 1);
        ItemEntity eggEntity = new ItemEntity(level, x, y, z, eggStack);
        eggEntity.setPickUpDelay(20);
        level.addFreshEntity(eggEntity);

        level.playSound(null, player.blockPosition(), SoundEvents.ENDERMAN_AMBIENT,
                SoundSource.NEUTRAL, 0.8F, 0.6F);

        List<String> lines = new ArrayList<>();
        lines.add("？？？：哎哎哎~有人吗？");
        lines.add("？？？：我在里面憋死了！！！");
        lines.add("？？？：能不能帮我一下！");
        lines.add(player.getName().getString() + "：这不是我昨天丢掉的蛋吗？为什么会在这？");
        lines.add("？？？：哎！有人！你能不能帮我一下（输入 能 / 不能）");

        TALKS.put(player.getUUID(), new Talk(0, player.getX(), player.getY(), player.getZ(),
                eggEntity.getUUID()));
        com.ziyete.jiuwei.network.JiuweiNetwork.sendEggTalk(player, lines, 0);
    }

    // ───────────────────────── 回复 ─────────────────────────

    /** 客户端输入框提交的文字 */
    public static void onReply(ServerPlayer player, String text) {
        Talk t = TALKS.get(player.getUUID());
        if (t == null || text == null) {
            return;
        }
        String s = text.trim();
        if (s.isEmpty()) {
            return;
        }
        if (t.stage == 0) {
            if (s.startsWith("不") || s.contains("不能")) {
                // 不能 -> 再确认一次
                TALKS.put(player.getUUID(), new Talk(1, t.x, t.y, t.z, t.eggEntity));
                List<String> lines = new ArrayList<>();
                lines.add("？？？：看样子你真想那么做。");
                lines.add("？？？：那么好！咱们再确认一次！你确定这样做？（输入 确认 / 不确认）");
                com.ziyete.jiuwei.network.JiuweiNetwork.sendEggTalk(player, lines, 1);
                return;
            }
            if (s.contains("能")) {
                hatch(player, t);
                return;
            }
            resendHint(player, t, "（请直接输入 能 或 不能）");
            return;
        }
        // stage 1：确认 / 不确认
        if (s.contains("确认") && s.startsWith("不")) {
            // 不确认：紫夜三句，仍是离开
            leave(player, t, false);
            return;
        }
        if (s.contains("确认")) {
            leave(player, t, true);
            return;
        }
        resendHint(player, t, "（请直接输入 确认 或 不确认）");
    }

    private static void resendHint(ServerPlayer player, Talk t, String hint) {
        List<String> lines = new ArrayList<>();
        lines.add("？？？：" + hint);
        com.ziyete.jiuwei.network.JiuweiNetwork.sendEggTalk(player, lines, t.stage);
    }

    // ───────────────────────── 结局 ─────────────────────────

    /** 回复「能」：当场孵化并绑定 */
    private static void hatch(ServerPlayer player, Talk t) {
        TALKS.remove(player.getUUID());
        delEntity(player.getServer(), t.eggEntity);

        ServerLevel level = (ServerLevel) player.level();
        JiuweiFoxEntity fox = JiuweiMod.JIUWEI_FOX.get().create(level);
        if (fox != null) {
            BlockPos pos = player.blockPosition();
            fox.moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, player.getYRot(), 0.0F);
            fox.setVariant(fox.getRandom().nextInt(2));
            fox.tame(player);
            fox.setOrderedToSit(false);
            FoxBinding.bind(player, fox);
            level.addFreshEntity(fox);
            level.playSound(null, pos, SoundEvents.BELL_BLOCK, SoundSource.NEUTRAL, 0.9F, 1.5F);
            FoxDialogue.forceSay(fox, player, JiuweiLines.TAME);
        }

        List<String> lines = new ArrayList<>();
        lines.add("九尾狐：我挺欣赏你的！好了我来帮你净化这个世界！");
        com.ziyete.jiuwei.network.JiuweiNetwork.sendEggTalk(player, lines, 2);
    }

    /** 紫夜离开：蛋消失 + 成就「独自行动」+ 行商不再卖蛋给这位玩家 */
    private static void leave(ServerPlayer player, Talk t, boolean confirmed) {
        TALKS.remove(player.getUUID());
        delEntity(player.getServer(), t.eggEntity);

        List<String> lines = new ArrayList<>();
        if (confirmed) {
            lines.add("紫夜：看样子你做好了打算！");
            lines.add("紫夜：这个世界可不是你想想那么简单！");
            lines.add("紫夜：也存在不该存在的东西！");
            lines.add("紫夜：我还有其他事情我先走了！");
        } else {
            lines.add("紫夜：看样子你还是没有把握在这个世界！我是紫夜也是九尾狐！");
            lines.add("紫夜：咱们下次再见，需要我的时候去特殊商人那里拿到我的蛋！");
            lines.add("紫夜：到时候会有东西帮你！");
        }
        player.getPersistentData().putBoolean(TAG_EGG_BANNED, true);
        com.ziyete.jiuwei.util.JiuweiAdvancements.award(player, "lone_walk", "lone");
        com.ziyete.jiuwei.network.JiuweiNetwork.sendEggTalk(player, lines, 2);

        player.displayClientMessage(Component.literal("成就达成：独自行动")
                .withStyle(ChatFormatting.LIGHT_PURPLE), false);
    }

    // ───────────────────────── 工具 ─────────────────────────

    private static int countEggs(ServerPlayer player) {
        int n = 0;
        var inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.is(JiuweiMod.JIUWEI_FOX_SPAWN_EGG.get())) {
                n += stack.getCount();
            }
        }
        return n;
    }

    private static Entity findEntity(MinecraftServer server, UUID id) {
        if (server == null || id == null) {
            return null;
        }
        for (ServerLevel lv : server.getAllLevels()) {
            Entity e = lv.getEntity(id);
            if (e != null) {
                return e;
            }
        }
        return null;
    }

    private static void delEntity(MinecraftServer server, UUID id) {
        Entity e = findEntity(server, id);
        if (e != null) {
            e.discard();
        }
    }

    /** 自检 / 调试用：跳过一天计时，立刻开对话 */
    public static void debugTrigger(ServerPlayer player) {
        begin(player);
    }

    /** 自检 / 调试用：目前有多少玩家在蛋的对话里 */
    public static boolean inTalk(ServerPlayer player) {
        return TALKS.containsKey(player.getUUID());
    }
}
