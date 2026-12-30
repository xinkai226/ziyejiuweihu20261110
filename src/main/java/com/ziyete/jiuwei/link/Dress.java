package com.ziyete.jiuwei.link;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * 服饰档位 —— 真的去驱动 YSM（Yes Steve Model）的模型。
 *
 * YSM 的命令树（运行时从 brigadier 里 dump 出来的）：
 *   /ysm model set <players> <model_id>
 * 内置模型是 "Wine Fox（酒狐）" 系列，这里挑两套当"服装 1 / 服装 2"。
 * 没装 YSM 就什么都不做，面板上也能看到提示。
 */
public final class Dress {

    public static final String TAG = "jiuwei:dress";
    public static final String[] NAMES = {"无服装", "服装 1 · 紫夜", "服装 2 · 酒狐"};
    /** 0 = 原版 Steve 外观；1 / 2 = 两套酒狐模型 */
    private static final String[] MODELS = {
            "misc/2_steve",
            "wine_fox/13_matured",
            "wine_fox/01_taisho_maid"
    };

    private Dress() {}

    public static int get(ServerPlayer player) {
        int v = player.getPersistentData().getInt(TAG);
        return v < 0 || v >= MODELS.length ? 0 : v;
    }

    public static void set(ServerPlayer player, int index) {
        int i = Math.max(0, Math.min(MODELS.length - 1, index));
        player.getPersistentData().putInt(TAG, i);
        if (!apply(player, i)) {
            player.displayClientMessage(Component.literal("没装 YSM，服装只记了档位，外观不会变")
                    .withStyle(ChatFormatting.GRAY), true);
            return;
        }
        player.displayClientMessage(Component.literal("服装已切换 · " + NAMES[i])
                .withStyle(ChatFormatting.AQUA), true);
    }

    /** 登录时把上次选的服装重新套上（档位 0 不动，避免覆盖你自己在 YSM 里选的模型） */
    public static void applyStored(ServerPlayer player) {
        int i = get(player);
        if (i > 0) {
            apply(player, i);
        }
    }

    private static boolean apply(ServerPlayer player, int index) {
        if (!net.minecraftforge.fml.ModList.get().isLoaded("yes_steve_model")) {
            return false;
        }
        if (player.getServer() == null) {
            return false;
        }
        String cmd = "ysm model set " + player.getGameProfile().getName() + " " + MODELS[index];
        try {
            player.getServer().getCommands().performPrefixedCommand(
                    player.createCommandSourceStack().withSuppressedOutput(), cmd);
            // 0.6.23：换装会重新把 YSM 模型挂上来，合体态得再藏一次，否则人形皮又会跟形态模型叠画
            YsmBridge.refresh(player);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }
}
