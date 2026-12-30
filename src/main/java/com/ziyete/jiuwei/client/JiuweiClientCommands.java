package com.ziyete.jiuwei.client;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.client.music.MusicCommand;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 纯客户端命令：/jiuwei marks 用来开关"单位框选标记"这一层。
 *
 * <p>存在的意义是排查"屏幕上那些框到底是谁画的"：关掉这一层之后框还在，
 * 那就是连杀模组自己残留的绘制，不是我们的标注。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class JiuweiClientCommands {

    private JiuweiClientCommands() {}

    @SubscribeEvent
    public static void onRegisterClient(RegisterClientCommandsEvent event) {
        LiteralArgumentBuilder<CommandSourceStack> marks = Commands.literal("marks")
                .executes(ctx -> {
                    boolean on = JiuweiEntityMarks.toggle();
                    ctx.getSource().sendSuccess(() -> Component.literal(
                            "单位标注：" + (on ? "开" : "关")), false);
                    return 1;
                })
                .then(Commands.literal("on").executes(ctx -> {
                    if (!JiuweiEntityMarks.isEnabled()) {
                        JiuweiEntityMarks.toggle();
                    }
                    ctx.getSource().sendSuccess(() -> Component.literal("单位标注：开"), false);
                    return 1;
                }))
                .then(Commands.literal("off").executes(ctx -> {
                    if (JiuweiEntityMarks.isEnabled()) {
                        JiuweiEntityMarks.toggle();
                    }
                    ctx.getSource().sendSuccess(() -> Component.literal("单位标注：关"), false);
                    return 1;
                }))
                .then(Commands.literal("debug").executes(ctx -> {
                    int i = 0;
                    for (String line : JiuweiEntityMarks.describeAll()) {
                        final String text = line;
                        ctx.getSource().sendSuccess(() -> Component.literal(text), false);
                        if (++i >= 12) {
                            break;
                        }
                    }
                    return 1;
                }));

        LiteralArgumentBuilder<CommandSourceStack> map = Commands.literal("map")
                .executes(ctx -> {
                    ctx.getSource().sendSuccess(() -> Component.literal(
                            "地图标签：" + JiuweiMapLabels.modeName() + "，字号 " + JiuweiMapLabels.scale()), false);
                    return 1;
                })
                .then(Commands.literal("label")
                        .then(Commands.literal("off").executes(ctx -> setLabelMode(ctx, JiuweiMapLabels.OFF)))
                        .then(Commands.literal("short").executes(ctx -> setLabelMode(ctx, JiuweiMapLabels.SHORT)))
                        .then(Commands.literal("full").executes(ctx -> setLabelMode(ctx, JiuweiMapLabels.FULL)))
                        .executes(ctx -> {
                            ctx.getSource().sendSuccess(() -> Component.literal(
                                    "用法：/jiuwei map label off|short|full"), false);
                            return 1;
                        }))
                .then(Commands.literal("scale")
                        .then(Commands.argument("value", StringArgumentType.word()).executes(ctx -> {
                            String raw = StringArgumentType.getString(ctx, "value");
                            try {
                                float s = Float.parseFloat(raw);
                                JiuweiMapLabels.setScale(s);
                                ctx.getSource().sendSuccess(() -> Component.literal(
                                        "地图标签字号：" + JiuweiMapLabels.scale()), false);
                            } catch (RuntimeException e) {
                                ctx.getSource().sendFailure(Component.literal(
                                        "不是数字：" + raw + "（范围 0.3 ~ 3.0）"));
                            }
                            return 1;
                        }))
                        .executes(ctx -> {
                            ctx.getSource().sendSuccess(() -> Component.literal(
                                    "当前字号 " + JiuweiMapLabels.scale() + "，用法：/jiuwei map scale 0.6"), false);
                            return 1;
                        }))
                .then(Commands.literal("reload").executes(ctx -> {
                    JiuweiMapLabels.reload();
                    ctx.getSource().sendSuccess(() -> Component.literal(
                            "已重读 config/jiuwei-map.properties：" + JiuweiMapLabels.modeName()
                                    + "，字号 " + JiuweiMapLabels.scale()), false);
                    return 1;
                }));

        LiteralArgumentBuilder<CommandSourceStack> ysm = Commands.literal("ysm")
                .then(Commands.literal("push")
                        .then(Commands.argument("model", StringArgumentType.word()).executes(ctx -> {
                            String modelId = StringArgumentType.getString(ctx, "model");
                            String err = YsmUploader.push(modelId);
                            if (err != null) {
                                ctx.getSource().sendFailure(Component.literal(err));
                            } else {
                                ctx.getSource().sendSuccess(() -> Component.literal(
                                        "§d正在上传 " + modelId + "…"), false);
                            }
                            return 1;
                        }))
                        .executes(ctx -> {
                            var models = YsmUploader.localModels();
                            ctx.getSource().sendSuccess(() -> Component.literal(models.isEmpty()
                                    ? "§7本地 custom 里没有模型；模型要放在 config/yes_steve_model/custom/<模型ID>/"
                                    : "§7本地可上传的模型：" + String.join(" §7/ §f", models)), false);
                            ctx.getSource().sendSuccess(() -> Component.literal(
                                    "§7用法：/jiuwei ysm push <模型ID>"), false);
                            return 1;
                        }))
                .executes(ctx -> {
                    var models = YsmUploader.localModels();
                    ctx.getSource().sendSuccess(() -> Component.literal("§dYSM 本地模型：" + models.size()
                            + " 个"), false);
                    for (String m : models) {
                        ctx.getSource().sendSuccess(() -> Component.literal("  §f" + m), false);
                    }
                    ctx.getSource().sendSuccess(() -> Component.literal(
                            "§7用法：/jiuwei ysm push <模型ID>（服务端落 auth，只授权你本人）"), false);
                    return 1;
                });

        // 兼容模组补齐界面：主菜单前会自动弹一次，这个命令用来随时重看
        LiteralArgumentBuilder<CommandSourceStack> compatui = Commands.literal("compatui")
                .executes(ctx -> {
                    net.minecraft.client.Minecraft.getInstance().execute(
                            com.ziyete.jiuwei.client.compat.CompatScreen::open);
                    ctx.getSource().sendSuccess(() -> Component.literal("§a已打开兼容模组补齐界面"), false);
                    return 1;
                });

        event.getDispatcher().register(Commands.literal("jiuwei").then(marks).then(map).then(ysm)
                .then(compatui).then(MusicCommand.build()));
    }

    private static int setLabelMode(CommandContext<CommandSourceStack> ctx, int mode) {
        JiuweiMapLabels.setMode(mode);
        ctx.getSource().sendSuccess(() -> Component.literal("地图标签：" + JiuweiMapLabels.modeName()), false);
        return 1;
    }
}
