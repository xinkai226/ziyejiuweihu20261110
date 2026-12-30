package com.ziyete.jiuwei.link;

import com.mojang.logging.LogUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 合体态 × YSM（Yes Steve Model）联动：把玩家的 YSM 皮临时收起来。
 *
 * <p>根因：YSM 挂 {@code RenderPlayerEvent.Pre} 自行取消并画自己的模型、且不理会 {@code setInvisible}，
 * 于是我们有 {@code JiuweiPlayerFormRenderer} 也轮不到，玩家身上只剩一张人形 YSM 皮。
 *
 * <p>实测可用开关（YSM 2.6.2）：{@code /ysm model disable <玩家> true|false}。
 * 但这条命令是 **OP 级（2 级）**，普通队员执行会被拒并返回 0 —— 0.6.75 的写法不看返回值、
 * 失败了仍把状态记成"已隐藏"，于是该玩家永远看到人形皮（自己开服当 OP 时永远碰不到这个坑）。
 *
 * <p>0.6.76 修正四件事：
 * <ol>
 *   <li>命令源提权到 4 级（{@code withPermission(4)}），不再依赖玩家自己是不是 OP</li>
 *   <li>校验 {@code performPrefixedCommand} 返回值 ≥1 才写状态，失败清缓存</li>
 *   <li>失败只提示一次（聊天 + 日志），不每 tick 刷屏</li>
 *   <li>合体态每 10 秒无条件重发一次，兜住 YSM 在重生 / 跨维度 / 切模型时自己把皮放回来的情况</li>
 * </ol>
 *
 * <p>只做状态对账：只处理"期望状态"和"上次发过"不一致的情况，不每 tick 发命令。
 */
public final class YsmBridge {

    private static final Logger LOG = LogUtils.getLogger();
    private static final Map<UUID, Boolean> APPLIED = new HashMap<>();
    private static final Map<UUID, Long> LAST_SEND = new HashMap<>();
    private static final Map<UUID, Boolean> WARNED = new HashMap<>();

    /** 合体态每 10 秒无条件重发一次 */
    private static final long RESEND_TICKS = 200L;

    /**
     * 0.6.85：让位命令改成**默认开启**。
     *
     * <p>0.6.77 把它默认关掉了，理由是 {@code JiuweiPlayerFormRenderer} 已经提到 HIGHEST +
     * receiveCanceled，抢在 YSM 前面取消事件、自己画形态模型。但那只覆盖"我们在画"的场景：
     * <ul>
     *   <li>未合体、只是 SSC 变成家狐/鹿/猫 —— 我们不画，YSM 照画人形 → 人形与形态模型同屏；</li>
     *   <li>合体态下 YSM 若换个渲染入口（不走 RenderPlayerEvent）—— 我们抢不到，模型仍叠着。</li>
     * </ul>
     * 所以命令兜底必须真的发出去，优先级仍按 {@link #wantSuppressed}：合体 &gt; SSC 形态 &gt; YSM 皮照常。
     *
     * <p>要临时关掉排查渲染问题时：启动加 {@code -Djiuwei.ysmcommand=false}。
     */
    private static final boolean FALLBACK =
            !"false".equalsIgnoreCase(System.getProperty("jiuwei.ysmcommand", "true"));

    private YsmBridge() {}

    public static boolean loaded() {
        return net.minecraftforge.fml.ModList.get().isLoaded("yes_steve_model");
    }

    /**
     * 要不要让 YSM 走开的裁决（同一时刻只允许一个模型占用这个玩家）：
     * <ol>
     *   <li>最高：九尾 / 霜风狼合体态 —— YSM 与 SSC 都让</li>
     *   <li>次之：SSC 非人形态（狐 / 鹿 / 猫 / 蜘蛛 / 美西螈 …）—— 只让 YSM</li>
     *   <li>否则：YSM 皮肤照常显示</li>
     * </ol>
     * SSC 形态判定见 {@link com.ziyete.jiuwei.compat.SscFormState}：直接读它的
     * {@code ModCapabilities.PLAYER_FORM} capability 里的 {@code getFormId()}，
     * 人形两个常量（{@code original_before_enable} / {@code original_shifter}）不算变身。
     * 反射取不到就返回 false，宁可让 YSM 显示，也不让没变身的人凭空消失。
     */
    public static boolean wantSuppressed(ServerPlayer player) {
        return LinkState.isLinked(player)
                || FrostwolfLink.isLinked(player)
                || com.ziyete.jiuwei.compat.SscFormState.isTransformed(player);
    }

    /** 让位原因（给提示与日志用） */
    public static String reasonOf(ServerPlayer player) {
        if (LinkState.isLinked(player)) {
            return "九尾合体态";
        }
        if (FrostwolfLink.isLinked(player)) {
            return "霜风狼合体态";
        }
        if (com.ziyete.jiuwei.compat.SscFormState.isTransformed(player)) {
            return "SSC 非人形态 " + com.ziyete.jiuwei.compat.SscFormState.formId(player);
        }
        return "无";
    }

    /** 每 tick 对账（状态变化即发；合体态每 10 秒补发一次） */
    public static void sync(ServerPlayer player) {
        if (!loaded() || !FALLBACK || player.getServer() == null) {
            return;
        }
        boolean want = wantSuppressed(player);
        // 我们能命令 YSM 让位，但没有能命令 SSC 让位的手段（它自己按 formId 接管模型渲染）。
        // 合体态和 SSC 变身同时成立时，唯一正确做法是告诉玩家，而不是硬改人家的状态。
        if (want && com.ziyete.jiuwei.compat.SscFormState.isTransformed(player)
                && (LinkState.isLinked(player) || FrostwolfLink.isLinked(player))) {
            warnOnce(player, "你正处在 SSC 变身形态，合体模型会被 SSC 的形态模型挡住；先变回人形再合体");
        }
        Boolean last = APPLIED.get(player.getUUID());
        Long lastSend = LAST_SEND.get(player.getUUID());
        long now = player.level().getGameTime();
        boolean settled = last != null && last == want;
        if (!settled) {
            // 只在状态翻转时记一行，便于核对 SSC 形态到底有没有被认出来（反射链路是否通）
            LOG.info("[YSM] {} 让位={} 原因={}",
                    player.getGameProfile().getName(), want, reasonOf(player));
        }
        // 不需要让位、而且从没让过位（绝大多数时候）：记一笔"确认显示"，命令一条都不发
        if (!want && last == null) {
            APPLIED.put(player.getUUID(), Boolean.FALSE);
            LAST_SEND.put(player.getUUID(), now);
            return;
        }
        // 已经是"显示 YSM 皮"：恢复只发一次，不跟着 10 秒重发
        if (!want && settled) {
            return;
        }
        if (settled && lastSend != null && now - lastSend < RESEND_TICKS) {
            return;
        }
        apply(player, want);
    }

    /** 面板换服装 / 重新 set 模型之后调用：清缓存，立刻重发一次 */
    public static void refresh(ServerPlayer player) {
        if (!loaded() || !FALLBACK) {
            return;
        }
        boolean want = wantSuppressed(player);
        Boolean last = APPLIED.get(player.getUUID());
        // 从来没让过位、现在也不需要让 → 不发命令，省得白跑一条、失败提示还吓人
        if (!want && (last == null || !last)) {
            APPLIED.remove(player.getUUID());
            LAST_SEND.remove(player.getUUID());
            return;
        }
        APPLIED.remove(player.getUUID());
        LAST_SEND.remove(player.getUUID());
        apply(player, want);
    }

    /** 登录对账：服务器命令源此时才真的能跑，重登后必须重新确认一次 */
    public static void reconcileOnLogin(ServerPlayer player) {
        if (!loaded() || !FALLBACK) {
            return;
        }
        APPLIED.remove(player.getUUID());
        LAST_SEND.remove(player.getUUID());
        WARNED.remove(player.getUUID());
        apply(player, wantSuppressed(player));
    }

    /** 强制回到"显示 YSM 皮"（换伙伴 / 解除链接时调用） */
    public static void release(ServerPlayer player) {
        if (!loaded() || !FALLBACK || player.getServer() == null) {
            APPLIED.remove(player.getUUID());
            LAST_SEND.remove(player.getUUID());
            return;
        }
        apply(player, false);
    }

    public static void forget(UUID id) {
        APPLIED.remove(id);
        LAST_SEND.remove(id);
        WARNED.remove(id);
    }

    private static void apply(ServerPlayer player, boolean hide) {
        String name = player.getGameProfile().getName();
        String cmd = "ysm model disable " + name + (hide ? " true" : " false");
        int result;
        try {
            result = player.getServer().getCommands().performPrefixedCommand(
                    player.createCommandSourceStack().withSuppressedOutput().withPermission(4), cmd);
        } catch (Throwable t) {
            APPLIED.remove(player.getUUID());
            LAST_SEND.remove(player.getUUID());
            warnOnce(player, "YSM 让位命令执行异常：" + t.getClass().getSimpleName());
            return;
        }
        // 每次真的发过命令都记一行：排查"YSM 到底让没让"只看这条就够了
        LOG.info("[YSM] cmd=\"/{}\" ret={}", cmd, result);
        if (result < 1) {
            // 命令被拒 / 玩家名不匹配 / YSM 换了命令写法：绝不能记成"已隐藏"，否则这个玩家永远只看到人形皮
            APPLIED.remove(player.getUUID());
            LAST_SEND.remove(player.getUUID());
            warnOnce(player, hide
                    ? "YSM 让位没成功（命令返回 " + result + "，可能是这个 YSM 版本的写法变了）：九尾模型可能被人形皮挡住"
                    : "YSM 皮恢复没成功（命令返回 " + result + "）：人形皮可能还藏着");
            return;
        }
        APPLIED.put(player.getUUID(), hide);
        LAST_SEND.put(player.getUUID(), player.level().getGameTime());
    }

    /** 失败只提示一次，避免每 tick 刷屏 */
    private static void warnOnce(ServerPlayer player, String text) {
        if (WARNED.getOrDefault(player.getUUID(), false)) {
            return;
        }
        WARNED.put(player.getUUID(), true);
        player.displayClientMessage(Component.literal("[链接伙伴] " + text), false);
        LOG.warn("[YSM] {}", text);
    }
}
