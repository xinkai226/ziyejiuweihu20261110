package com.ziyete.jiuwei.skill;

import com.ziyete.jiuwei.network.JiuweiNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 0.6.18：技能激活闸（只针对两个区域技能）。
 *
 * 口径（用户定）：
 *   - 只有暴风雪·域、雷爆区要“先激活才能装”，别的技能照旧点一下就装
 *   - 激活 = 左键按住 2 秒（40 tick）+ 花 100 级原版经验等级（学完等级归 0）
 *   - 按住计时完全在服务端跑：中途松手 / 关面板 / 切维度 / 断线 / 死亡一律作废
 *   - 激活位永久存玩家持久数据（死亡不掉、跨维度不丢），创造模式免经验
 */
public final class SkillLearn {

    private static final String TAG = "jiuwei:learn";
    private static final String K_ACT = "act";

    /** 正在长按的会话（只在服务端内存里活，玩家退出即丢） */
    private static final class Hold {
        final int skill;
        final int slot;
        final int startTick;
        final String dim;

        Hold(int skill, int slot, int startTick, String dim) {
            this.skill = skill;
            this.slot = slot;
            this.startTick = startTick;
            this.dim = dim;
        }
    }

    private static final Map<UUID, Hold> HOLDS = new HashMap<>();

    private SkillLearn() {}

    private static CompoundTag tag(ServerPlayer player) {
        CompoundTag root = player.getPersistentData();
        return root.contains(TAG) ? root.getCompound(TAG) : new CompoundTag();
    }

    private static void save(ServerPlayer player, CompoundTag t) {
        player.getPersistentData().put(TAG, t);
    }

    /** 已激活的技能 id 列表（给同步包用） */
    public static int[] activatedIds(ServerPlayer player) {
        return tag(player).getIntArray(K_ACT).clone();
    }

    /** 这个技能激活了没；不需要激活的技能一律返回 true（等价于“随时可装”） */
    public static boolean isActivated(ServerPlayer player, int skill) {
        if (!SkillDefs.requiresLearn(0, skill)) {
            return true;
        }
        for (int v : tag(player).getIntArray(K_ACT)) {
            if (v == skill) {
                return true;
            }
        }
        return false;
    }

    /** 测试可调：游戏目录放 jiuwei_skill_cost.txt 写个整数就用它当成本，没有就按 100 级 */
    private static int costLevel() {
        try {
            java.nio.file.Path p = net.minecraftforge.fml.loading.FMLPaths.GAMEDIR.get()
                    .resolve("jiuwei_skill_cost.txt");
            if (java.nio.file.Files.exists(p)) {
                int v = Integer.parseInt(java.nio.file.Files.readString(p).trim());
                if (v > 0 && v <= 1000) {
                    return v;
                }
            }
        } catch (Throwable ignored) {
        }
        return SkillDefs.LEARN_COST_LEVEL;
    }

    /** 客户端请求：开始长按（slot = 激活后要自动装到哪个槽） */
    public static void beginHold(ServerPlayer player, int skill, int slot) {
        if (player == null) {
            return;
        }
        int variant = SkillKit.variantOf(player);
        if (!SkillDefs.hasSkill(variant, skill) || !SkillDefs.requiresLearn(variant, skill)) {
            return;
        }
        if (slot < 0 || slot > 1) {
            slot = 0;
        }
        if (isActivated(player, skill)) {
            HOLDS.remove(player.getUUID());
            player.displayClientMessage(Component.literal(
                    "「" + SkillDefs.skillName(variant, skill) + "」已经激活了，点一下就装进槽")
                    .withStyle(ChatFormatting.GRAY), true);
            JiuweiNetwork.sendSkillLearnResult(player, skill, 2);
            return;
        }
        HOLDS.put(player.getUUID(), new Hold(skill, slot, player.tickCount,
                player.level().dimension().location().toString()));
    }

    /** 客户端请求：松手 / 移开 / 关面板 */
    public static void cancelHold(ServerPlayer player) {
        if (player != null) {
            HOLDS.remove(player.getUUID());
        }
    }

    /** 服务端每 tick 走一遍：计时、作废、到点结算 */
    public static void tick(ServerPlayer player) {
        if (player == null) {
            return;
        }
        // 旧存档兜底：两个槽里如果躺着未激活的区域技能，换回默认（不然会白放）
        normalize(player);

        Hold h = HOLDS.get(player.getUUID());
        if (h == null) {
            return;
        }
        if (!player.isAlive()
                || !player.level().dimension().location().toString().equals(h.dim)) {
            HOLDS.remove(player.getUUID());
            return;
        }
        if (player.tickCount - h.startTick < SkillDefs.LEARN_HOLD_TICKS) {
            return;
        }
        HOLDS.remove(player.getUUID());
        activate(player, h.skill, h.slot, false);
    }

    /** 装满 2 秒才走到这里：校验 -> 扣 100 级 -> 永久激活 -> 自动装到槽 */
    public static boolean activate(ServerPlayer player, int skill, int slot, boolean force) {
        int variant = SkillKit.variantOf(player);
        if (!SkillDefs.hasSkill(variant, skill)) {
            player.displayClientMessage(Component.literal("这个技能在"
                    + (variant == 1 ? "紫夜" : "冰九尾") + "形态里不能用")
                    .withStyle(ChatFormatting.GRAY), true);
            JiuweiNetwork.sendSkillLearnResult(player, skill, 1);
            return false;
        }
        if (isActivated(player, skill)) {
            JiuweiNetwork.sendSkillLearnResult(player, skill, 2);
            return false;
        }
        int cost = costLevel();
        boolean free = force || player.getAbilities().instabuild;
        if (!free && player.experienceLevel < cost) {
            player.displayClientMessage(Component.literal("经验不足：激活需要 " + cost
                            + " 级，你现在 " + player.experienceLevel + " 级")
                    .withStyle(ChatFormatting.RED), true);
            JiuweiNetwork.sendSkillLearnResult(player, skill, 1);
            return false;
        }
        if (!free) {
            player.giveExperienceLevels(-cost);
        }
        CompoundTag t = tag(player);
        int[] old = t.getIntArray(K_ACT);
        int[] now = new int[old.length + 1];
        System.arraycopy(old, 0, now, 0, old.length);
        now[old.length] = skill;
        t.putIntArray(K_ACT, now);
        save(player, t);
        player.displayClientMessage(Component.literal("已激活「"
                + SkillDefs.skillName(variant, skill) + "」").withStyle(ChatFormatting.AQUA), false);
        JiuweiNetwork.sendSkillLearnResult(player, skill, 0);
        // 激活完直接装到刚才选中的槽（口径：学完就能用）
        if (slot >= 0 && slot <= 1) {
            SkillKit.setSlot(player, slot, skill);
        } else {
            SkillKit.resend(player);
        }
        return true;
    }

    /** OP 指令：直接给 / 收回 */
    public static boolean forceActivate(ServerPlayer player, int skill) {
        int variant = SkillKit.variantOf(player);
        if (!SkillDefs.hasSkill(variant, skill)) {
            return false;
        }
        if (isActivated(player, skill)) {
            return true;
        }
        CompoundTag t = tag(player);
        int[] old = t.getIntArray(K_ACT);
        int[] now = new int[old.length + 1];
        System.arraycopy(old, 0, now, 0, old.length);
        now[old.length] = skill;
        t.putIntArray(K_ACT, now);
        save(player, t);
        SkillKit.resend(player);
        return true;
    }

    public static boolean revoke(ServerPlayer player, int skill) {
        CompoundTag t = tag(player);
        int[] old = t.getIntArray(K_ACT);
        int[] keep = new int[old.length];
        int n = 0;
        for (int v : old) {
            if (v != skill) {
                keep[n++] = v;
            }
        }
        int[] now = new int[n];
        System.arraycopy(keep, 0, now, 0, n);
        t.putIntArray(K_ACT, now);
        save(player, t);
        int variant = SkillKit.variantOf(player);
        int[] eq = SkillKit.equip(player);
        for (int slot = 0; slot < 2; slot++) {
            if (eq[slot] == skill) {
                SkillKit.forceDefaultSlot(player, slot);
            }
        }
        SkillKit.resend(player);
        return true;
    }

    /** 装备槽里躺着未激活的区域技能 -> 换回默认（给老存档兜底） */
    private static void normalize(ServerPlayer player) {
        int variant = SkillKit.variantOf(player);
        int[] eq = SkillKit.equip(player);
        for (int slot = 0; slot < 2; slot++) {
            int skill = eq[slot];
            if (SkillDefs.requiresLearn(variant, skill) && !isActivated(player, skill)) {
                SkillKit.forceDefaultSlot(player, slot);
                player.displayClientMessage(Component.literal("「"
                                + SkillDefs.skillName(variant, skill) + "」还没激活，已换回默认技能")
                        .withStyle(ChatFormatting.GRAY), true);
            }
        }
    }

    public static void onLogout(ServerPlayer player) {
        if (player != null) {
            HOLDS.remove(player.getUUID());
        }
    }

    // ------------------------------------------------------------------ 调试探针
    /**
     * 测试实例键盘/鼠标注入进不了游戏，这里留个文件探针：
     * 游戏目录放 jiuwei_skill_cmd.txt，内容支持
     *   xp &lt;级&gt;           给第一个在线玩家加经验等级
     *   hold &lt;技能&gt; &lt;槽&gt;   模拟“开始长按”，服务端自己跑 40 tick
     *   cancel            取消长按
     *   slot &lt;槽&gt; &lt;技能&gt;   尝试装槽（用来验未激活会被拒）
     *   grant / reset &lt;技能&gt; 直接激活 / 清回未激活
     *   status            只打印状态
     * 执行一次就删文件，结果写日志（搜 [技能探针]）。
     */
    public static void probe(net.minecraft.server.MinecraftServer server) {
        if (server == null) {
            return;
        }
        try {
            java.nio.file.Path path = net.minecraftforge.fml.loading.FMLPaths.GAMEDIR.get()
                    .resolve("jiuwei_skill_cmd.txt");
            if (!java.nio.file.Files.exists(path)) {
                return;
            }
            String cmd = java.nio.file.Files.readString(path).trim();
            java.nio.file.Files.deleteIfExists(path);
            if (cmd.isEmpty()) {
                return;
            }
            java.util.List<ServerPlayer> online = server.getPlayerList().getPlayers();
            if (online.isEmpty()) {
                log("探针收到 " + cmd + "，但没有玩家在线");
                return;
            }
            ServerPlayer p = online.get(0);
            String[] w = cmd.split("\\s+");
            switch (w[0]) {
                case "xp" -> {
                    p.giveExperienceLevels(Integer.parseInt(w[1]));
                    log("xp " + w[1] + " -> level=" + p.experienceLevel);
                }
                case "hold" -> {
                    beginHold(p, Integer.parseInt(w[1]), Integer.parseInt(w[2]));
                    log("hold skill=" + w[1] + " slot=" + w[2] + " startTick=" + p.tickCount);
                }
                case "cancel" -> {
                    cancelHold(p);
                    log("hold 已取消");
                }
                case "slot" -> {
                    boolean ok = SkillKit.setSlot(p, Integer.parseInt(w[1]), Integer.parseInt(w[2]));
                    log("setSlot(" + w[1] + "," + w[2] + ")=" + ok);
                }
                case "grant" -> log("grant " + w[1] + "=" + forceActivate(p, Integer.parseInt(w[1])));
                case "reset" -> log("reset " + w[1] + "=" + revoke(p, Integer.parseInt(w[1])));
                case "status" -> { }
                default -> log("未知命令 " + cmd);
            }
            log("状态 level=" + p.experienceLevel
                    + " act=" + java.util.Arrays.toString(activatedIds(p))
                    + " eq=" + java.util.Arrays.toString(SkillKit.equip(p))
                    + " hold=" + HOLDS.containsKey(p.getUUID())
                    + " 成本=" + costLevel());
        } catch (Throwable t) {
            log("探针异常 " + t);
        }
    }

    private static void log(String msg) {
        com.mojang.logging.LogUtils.getLogger().info("[技能探针] {}", msg);
    }
}
