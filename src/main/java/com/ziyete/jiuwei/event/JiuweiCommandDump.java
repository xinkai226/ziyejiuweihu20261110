package com.ziyete.jiuwei.event;

import com.mojang.brigadier.tree.CommandNode;
import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.commands.CommandSourceStack;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 调试用：把别的模组注册的命令树打出来（只在 -Djiuwei.cmdtest=true 时生效）。
 * 用来确认 YSM 的 /ysm 到底有哪些子命令和参数 —— 它是混淆过的，只能运行时问 brigadier。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class JiuweiCommandDump {

    private JiuweiCommandDump() {}

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        if (!Boolean.getBoolean("jiuwei.cmdtest")) {
            return;
        }
        // 事件顺序不保证（别的模组可能在我们之后注册），所以延后到服务器启动再 dump 一次
        DUMP_LATER = true;
        org.slf4j.Logger log = com.mojang.logging.LogUtils.getLogger();
        log.info("[命令树] RegisterCommandsEvent 触发，稍后服务器启动时再输出完整树");
    }

    private static boolean DUMP_LATER;

    @SubscribeEvent
    public static void onServerStarted(net.minecraftforge.event.server.ServerStartedEvent event) {
        if (!DUMP_LATER && !Boolean.getBoolean("jiuwei.cmdtest")) {
            return;
        }
        DUMP_LATER = false;
        var dispatcher = event.getServer().getCommands().getDispatcher();
        org.slf4j.Logger log = com.mojang.logging.LogUtils.getLogger();
        for (String root : new String[]{"ysm", "ysmclient"}) {
            CommandNode<CommandSourceStack> node = dispatcher.getRoot().getChild(root);
            if (node == null) {
                log.info("[命令树] 服务器启动后仍找不到 /{}", root);
                continue;
            }
            StringBuilder sb = new StringBuilder();
            dump(node, root, sb, 0);
            log.info("[命令树] /{} -> {}", root, sb);
        }
    }

    private static void dump(CommandNode<CommandSourceStack> node, String path,
                             StringBuilder sb, int depth) {
        if (depth > 4) {
            return;
        }
        sb.append(path);
        if (!node.getChildren().isEmpty()) {
            sb.append(" {");
            for (CommandNode<CommandSourceStack> child : node.getChildren()) {
                dump(child, child.getName(), sb, depth + 1);
                sb.append(" | ");
            }
            sb.append("}");
        } else {
            sb.append(" ; ");
        }
    }
}
