package com.ziyete.jiuwei.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.dialogue.AiConfig;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 对话 AI 接口的设置入口。
 *
 * /jiuwei ai status                 看当前配置
 * /jiuwei ai on | off               开 / 关
 * /jiuwei ai url <地址>             例：https://api.openai.com/v1
 * /jiuwei ai key <密钥>
 * /jiuwei ai model <模型名>
 * /jiuwei ai prompt <人设提示词>
 * /jiuwei ai test                   立刻发一次请求，验证连通性
 * /jiuwei ai reload                 重新读 config/jiuwei-ai.properties
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class JiuweiCommands {

    private JiuweiCommands() {}

    /** 把兼容层返回的多行结果逐条发给执行者 */
    private static int report(CommandContext<CommandSourceStack> ctx, java.util.List<String> lines) {
        for (String line : lines) {
            ctx.getSource().sendSuccess(() -> Component.literal(line), false);
        }
        return 1;
    }

    /** 辐射区维度：jiuwei:radiation_zone（数据定义在 data/jiuwei/dimension） */
    public static final ResourceKey<Level> RAD_DIM = ResourceKey.create(Registries.DIMENSION,
            new ResourceLocation(JiuweiMod.MODID, "radiation_zone"));

    /**
     * 落点：**当前这一轮**地图正中心的地面（Y64 是路面，玩家脚底在 Y65）。
     * 每轮地图整体平移 {@code round * 1024}，所以这里不能写死，必须问生成器要原点。
     */
    public static final double RAD_SPAWN_Y = 65.0D;

    public static double radSpawnX() {
        return com.ziyete.jiuwei.worldgen.RadiationChunkGenerator.originX() + 0.5D;
    }

    public static double radSpawnZ() {
        return com.ziyete.jiuwei.worldgen.RadiationChunkGenerator.originZ() + 0.5D;
    }

    /**
     * 进入辐射区：/jiuwei rad 与辐射信标共用。
     *
     * <p>落点不再固定在中心，而是**随机挑一条街道**（避开楼体和边界），
     * 在那一列地面以上 400 格把人扔下去，自动开伞 —— 就是空投进场。
     * 这样每次进来都不在同一个点，也不会直接站在楼里。
     */
    public static boolean enterRad(ServerPlayer player) {
        ServerLevel target = player.server.getLevel(RAD_DIM);
        if (target == null) {
            return false;
        }
        // 先把生成器轮次对齐到存档里的那一轮，免得落到上一轮的旧地盘上
        com.ziyete.jiuwei.worldgen.RadZoneData data =
                com.ziyete.jiuwei.worldgen.RadZoneData.get(target);
        com.ziyete.jiuwei.worldgen.RadiationChunkGenerator.setRound(data.round);
        int ox = com.ziyete.jiuwei.worldgen.RadiationChunkGenerator.originX();
        int oz = com.ziyete.jiuwei.worldgen.RadiationChunkGenerator.originZ();
        int cell = 32;
        int x = ox;
        int z = oz;
        java.util.Random random = new java.util.Random();
        for (int attempt = 0; attempt < 24; attempt++) {
            int lx = -324 + random.nextInt(648);
            int lz = -324 + random.nextInt(648);
            x = ox + lx;
            z = oz + lz;
            // 摊在街道上（cell 内前 8 格是街道），免得直接落进楼里、也免得落在竖井口
            if (Math.floorMod(lx, cell) < 8 || Math.floorMod(lz, cell) < 8) {
                break;
            }
        }
        // 平台地面固定 Y64，所以落点高度就是 64+400；不再现算高度，
        // 免得为了一个数字同步预生成一大片区块（进去之前卡好几秒）。
        int y = Math.min(64 + 120, target.getMaxBuildHeight() - 4);
        // 先把落点这一片街区预载出来再传送：中心 3×3 同步就绪，外圈 5×5 进队列限流生成。
        // 不预载的话玩家是"人先到、地形后到"，客户端一帧涌进几十个区块 → 明显掉帧、脚下像虚空。
        com.ziyete.jiuwei.worldgen.RadPreload.preload(target, x >> 4, z >> 4);
        player.displayClientMessage(Component.literal("§7正在预载落点街区…").withStyle(
                net.minecraft.ChatFormatting.GRAY), true);
        // 0.6.9：进图先把"创造飞行"和重力拿掉。0.6.8 实机就是卡在这里 ——
        // 创造模式双击空格会开飞行，人悬停在 y=184 一格都不掉，服务端又被新区块生成拖住。
        player.getAbilities().flying = false;
        player.onUpdateAbilities();
        player.setNoGravity(true);
        player.setDeltaMovement(0.0D, 0.0D, 0.0D);
        player.fallDistance = 0.0F;
        player.teleportTo(target, x + 0.5D, (double) y, z + 0.5D, player.getYRot(), 60.0F);
        com.ziyete.jiuwei.link.Parachute.forceOpen(player);
        com.ziyete.jiuwei.worldgen.RadDrop.start(player);
        player.displayClientMessage(Component.literal("§b空投进入辐射区§7 · 离地 120 格，自动开伞")
                .withStyle(net.minecraft.ChatFormatting.AQUA), false);
        return true;
    }

    private static int radEnter(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) {
            ctx.getSource().sendFailure(Component.literal("这个指令只能由玩家在游戏里执行"));
            return 0;
        }
        boolean inside = player.level().dimension().equals(RAD_DIM);
        if (!enterRad(player)) {
            ctx.getSource().sendFailure(Component.literal(
                    "辐射区维度没有注册上：检查 data/jiuwei/dimension/radiation_zone.json 与生成器注册"));
            return 0;
        }
        if (inside) {
            ctx.getSource().sendSuccess(() -> Component.literal("已在辐射区内，传送回中心"), false);
            return 1;
        }
        ctx.getSource().sendSuccess(() -> Component.literal(
                "已进入辐射区 · 768×768 骨架版（第一版只有地面、街区网格与楼体，辐射机制未接）"), false);
        return 1;
    }

    private static int radLeave(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) {
            ctx.getSource().sendFailure(Component.literal("这个指令只能由玩家在游戏里执行"));
            return 0;
        }
        ServerLevel overworld = ctx.getSource().getServer().overworld();
        var spawn = overworld.getSharedSpawnPos();
        player.teleportTo(overworld, spawn.getX() + 0.5D, spawn.getY() + 1.0D, spawn.getZ() + 0.5D,
                player.getYRot(), player.getXRot());
        ctx.getSource().sendSuccess(() -> Component.literal("已退出辐射区，回到主世界出生点"), false);
        return 1;
    }

    /** /jiuwei rad newmap：把轮次 +1，直接作废当前这张图，下次进图就是全新街区（op） */
    private static int radNewMap(CommandContext<CommandSourceStack> ctx) {
        net.minecraft.server.MinecraftServer server = ctx.getSource().getServer();
        ServerLevel dim = server.getLevel(RAD_DIM);
        if (dim == null) {
            ctx.getSource().sendFailure(Component.literal("辐射维度没有注册"));
            return 0;
        }
        com.ziyete.jiuwei.worldgen.RadZoneData data = com.ziyete.jiuwei.worldgen.RadZoneData.get(dim);
        data.round++;
        data.mapDead = true;
        data.visited = false;
        data.setDirty(true);
        com.ziyete.jiuwei.worldgen.RadRoundStore.publish(server, data.round);
        com.ziyete.jiuwei.worldgen.RadiationChunkGenerator.setRound(data.round);
        int round = data.round;
        ctx.getSource().sendSuccess(() -> Component.literal(
                "§5☢ 已作废这张图，切到第 " + (round + 1) + " 轮§7（下次进图落在全新坐标，室内/门/雾/箱子都是新版）"), false);
        return 1;
    }

    // ===== 金币指令 =====

    private static int moneyShow(CommandContext<CommandSourceStack> ctx) {
        var p = ctx.getSource().getPlayer();
        if (p == null) {
            ctx.getSource().sendFailure(Component.literal("这个指令只能由玩家在游戏里执行"));
            return 0;
        }
        int v = com.ziyete.jiuwei.economy.Wallet.get(p);
        ctx.getSource().sendSuccess(() -> Component.literal("当前金币：$" + v)
                .withStyle(ChatFormatting.GOLD), false);
        return 1;
    }

    private static int moneyAdd(CommandContext<CommandSourceStack> ctx, int amount) {
        var p = ctx.getSource().getPlayer();
        if (p == null) {
            ctx.getSource().sendFailure(Component.literal("这个指令只能由玩家在游戏里执行"));
            return 0;
        }
        com.ziyete.jiuwei.economy.Wallet.add(p, amount);
        int v = com.ziyete.jiuwei.economy.Wallet.get(p);
        ctx.getSource().sendSuccess(() -> Component.literal("已加 $" + amount + "，当前 $" + v)
                .withStyle(ChatFormatting.GOLD), false);
        return 1;
    }

    private static int moneySet(CommandContext<CommandSourceStack> ctx, int amount) {
        var p = ctx.getSource().getPlayer();
        if (p == null) {
            ctx.getSource().sendFailure(Component.literal("这个指令只能由玩家在游戏里执行"));
            return 0;
        }
        com.ziyete.jiuwei.economy.Wallet.set(p, amount);
        ctx.getSource().sendSuccess(() -> Component.literal("金币已设为 $" + amount)
                .withStyle(ChatFormatting.GOLD), false);
        return 1;
    }

    private static int moneyTake(CommandContext<CommandSourceStack> ctx, int amount) {
        var p = ctx.getSource().getPlayer();
        if (p == null) {
            ctx.getSource().sendFailure(Component.literal("这个指令只能由玩家在游戏里执行"));
            return 0;
        }
        int now = com.ziyete.jiuwei.economy.Wallet.get(p);
        if (now < amount) {
            final int n = now;
            ctx.getSource().sendFailure(Component.literal("金币不足：要扣 $" + amount + "，现在 $" + n));
            return 0;
        }
        com.ziyete.jiuwei.economy.Wallet.set(p, now - amount);
        ctx.getSource().sendSuccess(() -> Component.literal("已扣 $" + amount + "，当前 $" + (now - amount))
                .withStyle(ChatFormatting.GOLD), false);
        return 1;
    }

    private static int moneyGive(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        net.minecraft.server.level.ServerPlayer target =
                net.minecraft.commands.arguments.EntityArgument.getPlayer(ctx, "玩家");
        int amount = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "数量");
        com.ziyete.jiuwei.economy.Wallet.add(target, amount);
        int v = com.ziyete.jiuwei.economy.Wallet.get(target);
        target.displayClientMessage(Component.literal("收到 $" + amount + "（当前 $" + v + "）")
                .withStyle(ChatFormatting.GOLD), false);
        ctx.getSource().sendSuccess(() -> Component.literal("已给 " + target.getName().getString()
                + " $" + amount + "，他现在 $" + v).withStyle(ChatFormatting.GOLD), false);
        return 1;
    }

    /** /jiuwei quest capture|hunt|deliver|sabotage：手上下发一张话机任务 */
    private static int questStart(com.mojang.brigadier.context.CommandContext<
            net.minecraft.commands.CommandSourceStack> ctx, int mode) {
        var src = ctx.getSource();
        var p = src.getPlayer();
        if (p == null) {
            src.sendFailure(Component.literal("这个指令只能由玩家在游戏里执行"));
            return 0;
        }
        if (!(p.level() instanceof net.minecraft.server.level.ServerLevel level)) {
            src.sendFailure(Component.literal("当前维度不支持下发任务"));
            return 0;
        }
        String name = switch (mode) {
            case 1 -> "猎杀";
            case 2 -> "运输";
            case 3 -> "破坏";
            default -> "据点";
        };
        boolean ok = switch (mode) {
            case 1 -> com.ziyete.jiuwei.dialogue.HuntQuest.start(level, p.blockPosition(), p);
            case 2 -> com.ziyete.jiuwei.dialogue.DeliverQuest.start(level, p.blockPosition(), p);
            case 3 -> com.ziyete.jiuwei.dialogue.SabotageQuest.start(level, p.blockPosition(), p);
            default -> com.ziyete.jiuwei.dialogue.CaptureQuest.start(level, p.blockPosition(), p);
        };
        src.sendSuccess(() -> Component.literal(ok
                ? name + "任务已下发"
                : "没下发出去（看看聊天里的紫夜台词）"), false);
        return ok ? 1 : 0;
    }

    /** /jiuwei quest cancel：队伍任务走投票（单人直接撤），红衣学姐那单还是直接撤 */
    private static int questCancel(com.mojang.brigadier.context.CommandContext<
            net.minecraft.commands.CommandSourceStack> ctx) {
        var src = ctx.getSource();
        var p = src.getPlayer();
        if (p == null) {
            src.sendFailure(Component.literal("这个指令只能由玩家在游戏里执行"));
            return 0;
        }
        com.ziyete.jiuwei.dialogue.QuestCancelVote.request(p);
        src.sendSuccess(() -> Component.literal("已发起取消（队伍任务需要队友同意）"), false);
        return 1;
    }

    /** /jiuwei quest vote：聊天栏黄色「同意取消」点一下跑的就是这个 */
    private static int questVote(com.mojang.brigadier.context.CommandContext<
            net.minecraft.commands.CommandSourceStack> ctx) {
        var src = ctx.getSource();
        var p = src.getPlayer();
        if (p == null) {
            src.sendFailure(Component.literal("这个指令只能由玩家在游戏里执行"));
            return 0;
        }
        com.ziyete.jiuwei.dialogue.QuestCancelVote.vote(p);
        return 1;
    }

    /** /jiuwei charge [all|q|e|x|槽号]：立刻把技能充能补满（测试 / 救急用） */
    private static int doCharge(com.mojang.brigadier.context.CommandContext<
            net.minecraft.commands.CommandSourceStack> ctx, int slot) {
        net.minecraft.commands.CommandSourceStack src = ctx.getSource();
        var p = src.getPlayer();
        if (p == null) {
            src.sendFailure(Component.literal("这个指令只能由玩家在游戏里执行"));
            return 0;
        }
        String done = com.ziyete.jiuwei.skill.SkillKit.recharge(p, slot);
        if (done == null || done.isBlank()) {
            src.sendFailure(Component.literal("没充上：槽号只支持 0/1/3（0 = Q，1 = E，3 = 大技能）"));
            return 0;
        }
        src.sendSuccess(() -> Component.literal("技能充能完成：" + done), false);
        p.displayClientMessage(Component.literal("技能已充满：" + done)
                .withStyle(ChatFormatting.AQUA), true);
        return 1;
    }

    @SubscribeEvent
    public static void onRegister(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("jiuwei")
                // 辐射区维度（0.5.2 第一版）：进 / 出 / 回到中心
                .then(Commands.literal("rad")
                        .executes(ctx -> radEnter(ctx))
                        .then(Commands.literal("leave")
                                .executes(ctx -> radLeave(ctx)))
                        // 强制换下一轮：不用等"图里没人"，执行完下次进图就是全新街区（op 用）
                        .then(Commands.literal("newmap")
                                .requires(src -> src.hasPermission(2))
                                .executes(ctx -> radNewMap(ctx))))
                // 话机任务的测试入口：/jiuwei quest capture|hunt|cancel
                .then(Commands.literal("quest")
                        .then(Commands.literal("capture")
                                .requires(src -> src.hasPermission(2))
                                .executes(ctx -> questStart(ctx, 0)))
                        .then(Commands.literal("hunt")
                                .requires(src -> src.hasPermission(2))
                                .executes(ctx -> questStart(ctx, 1)))
                        .then(Commands.literal("deliver")
                                .requires(src -> src.hasPermission(2))
                                .executes(ctx -> questStart(ctx, 2)))
                        .then(Commands.literal("sabotage")
                                .requires(src -> src.hasPermission(2))
                                .executes(ctx -> questStart(ctx, 3)))
                        .then(Commands.literal("ignite")
                                .requires(src -> src.hasPermission(2))
                                .executes(ctx -> {
                                    var p = ctx.getSource().getPlayer();
                                    if (p == null) {
                                        return 0;
                                        }
                                    int n = com.ziyete.jiuwei.dialogue.SabotageQuest.selfTestIgniteAll(p);
                                    ctx.getSource().sendSuccess(() -> Component.literal(
                                            n > 0 ? ("已点燃 " + n + " 个点位（自测）")
                                                  : "没有进行中的破坏任务，或者 C4 已经不在了"), false);
                                    return n > 0 ? 1 : 0;
                                }))
                        .then(Commands.literal("cancel")
                                .executes(ctx -> questCancel(ctx)))
                        .then(Commands.literal("vote")
                                .executes(ctx -> questVote(ctx)))
                        .then(Commands.literal("cancelnow")
                                .requires(src -> src.hasPermission(2))
                                .executes(ctx -> {
                                    var p = ctx.getSource().getPlayer();
                                    if (p == null) {
                                        return 0;
                                    }
                                    com.ziyete.jiuwei.dialogue.CaptureQuest.onCancel(p);
                                    com.ziyete.jiuwei.dialogue.HuntQuest.onCancel(p);
                                    com.ziyete.jiuwei.dialogue.DeliverQuest.onCancel(p);
                                    com.ziyete.jiuwei.dialogue.SabotageQuest.onCancel(p);
                                    ctx.getSource().sendSuccess(
                                            () -> Component.literal("已强制取消话机任务（绕过投票）"), false);
                                    return 1;
                                }))
                        .executes(ctx -> {
                            var p = ctx.getSource().getPlayer();
                            if (p == null) {
                                return 0;
                            }
                            ctx.getSource().sendSuccess(() -> Component.literal(
                                    "手上：据点 " + com.ziyete.jiuwei.dialogue.CaptureQuest.isBusy(p)
                                            + " / 猎杀 " + com.ziyete.jiuwei.dialogue.HuntQuest.isBusy(p)
                                            + " / 运输 " + com.ziyete.jiuwei.dialogue.DeliverQuest.isBusy(p)
                                            + " / 破坏 " + com.ziyete.jiuwei.dialogue.SabotageQuest.isBusy(p)
                                            + " / 红衣 " + com.ziyete.jiuwei.dialogue.RedDressQuest.isBusy(p)), false);
                            return 1;
                        }))
                .then(Commands.literal("compat")
                        .then(Commands.literal("status")
                                .executes(ctx -> {
                                    ctx.getSource().sendSuccess(() -> Component.literal(
                                            "Killstreaks：" + (com.ziyete.jiuwei.compat.KillstreakCompat.installed()
                                                    ? "已安装" : "未安装")
                                                    + " / 自动优化：" + (com.ziyete.jiuwei.compat.KillstreakAutoTune.enabled()
                                                            ? "开" : "关")), false);
                                    if (com.ziyete.jiuwei.compat.KillstreakCompat.installed()) {
                                        String cfg = com.ziyete.jiuwei.compat.KillstreakAutoTune.describeConfig();
                                        ctx.getSource().sendSuccess(() -> Component.literal(cfg), false);
                                    }
                                    return 1;
                                }))
                        .then(Commands.literal("autotune")
                                .requires(src -> src.hasPermission(2))
                                .then(Commands.literal("on")
                                        .executes(ctx -> {
                                            com.ziyete.jiuwei.compat.KillstreakAutoTune.setEnabled(true);
                                            return report(ctx, com.ziyete.jiuwei.compat.KillstreakAutoTune.applyAll());
                                        }))
                                .then(Commands.literal("off")
                                        .executes(ctx -> {
                                            com.ziyete.jiuwei.compat.KillstreakAutoTune.setEnabled(false);
                                            ctx.getSource().sendSuccess(() -> Component.literal(
                                                    "自动优化已关闭（已写入的配置不会自动回滚，可用 restore 还原）"), false);
                                            return 1;
                                        }))
                                .then(Commands.literal("restore")
                                        .executes(ctx -> report(ctx,
                                                com.ziyete.jiuwei.compat.KillstreakAutoTune.restoreAll())))
                                .executes(ctx -> {
                                    ctx.getSource().sendSuccess(() -> Component.literal(
                                            "用法：/jiuwei compat autotune on|off|restore"), false);
                                    return 1;
                                }))
                        .then(Commands.literal("keys")
                                .then(Commands.literal("reset")
                                        .executes(ctx -> report(ctx,
                                                com.ziyete.jiuwei.compat.KillstreakKeyLayout.reset())))
                                .then(Commands.literal("restore")
                                        .executes(ctx -> report(ctx,
                                                com.ziyete.jiuwei.compat.KillstreakKeyLayout.restore())))
                                .executes(ctx -> {
                                    ctx.getSource().sendSuccess(() -> Component.literal(
                                            "用法：/jiuwei compat keys reset|restore"), false);
                                    return 1;
                                }))
                        .then(Commands.literal("streak")
                                .executes(ctx -> {
                                    var p = ctx.getSource().getPlayer();
                                    if (p == null) {
                                        ctx.getSource().sendFailure(Component.literal("只能由玩家执行"));
                                        return 0;
                                    }
                                    if (!com.ziyete.jiuwei.compat.KillstreakCompat.installed()) {
                                        ctx.getSource().sendFailure(Component.literal(
                                                "没装 Killstreaks（killstreakcod），连杀装载用不了"));
                                        return 0;
                                    }
                                    com.ziyete.jiuwei.network.JiuweiNetwork.CHANNEL.send(
                                            net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> p),
                                            new com.ziyete.jiuwei.network.JiuweiNetwork.OpenStreakPacket());
                                    return 1;
                                })))
                .then(Commands.literal("downed")
                        .executes(ctx -> {
                            var p = ctx.getSource().getPlayer();
                            if (p == null) {
                                return 0;
                            }
                            com.ziyete.jiuwei.link.Downed.enter(p);
                            ctx.getSource().sendSuccess(() -> Component.literal("已进入倒地状态（测试用）"), false);
                            return 1;
                        }))
                .then(Commands.literal("money")
                        .executes(JiuweiCommands::moneyShow)
                        .then(Commands.literal("add")
                                .requires(src -> src.hasPermission(2))
                                .then(Commands.argument("数量", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1))
                                        .executes(ctx -> moneyAdd(ctx,
                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "数量")))))
                        .then(Commands.literal("set")
                                .requires(src -> src.hasPermission(2))
                                .then(Commands.argument("数量", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0))
                                        .executes(ctx -> moneySet(ctx,
                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "数量")))))
                        .then(Commands.literal("take")
                                .requires(src -> src.hasPermission(2))
                                .then(Commands.argument("数量", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1))
                                        .executes(ctx -> moneyTake(ctx,
                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "数量")))))
                        .then(Commands.literal("give")
                                .requires(src -> src.hasPermission(2))
                                .then(Commands.argument("玩家", net.minecraft.commands.arguments.EntityArgument.player())
                                        .then(Commands.argument("数量", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1))
                                                .executes(JiuweiCommands::moneyGive))))
                        // 简写：/jiuwei money 1000 就是给自己加 1000
                        .then(Commands.argument("数量", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0))
                                .requires(src -> src.hasPermission(2))
                                .executes(ctx -> moneyAdd(ctx,
                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "数量")))))
                .then(Commands.literal("deploy")
                        .then(Commands.literal("auto").executes(ctx -> deploy(ctx, com.ziyete.jiuwei.link.Deploy.MODE_AUTO)))
                        .then(Commands.literal("vanilla").executes(ctx -> deploy(ctx, 0)))
                        .then(Commands.literal("airdrop").executes(ctx -> deploy(ctx, 1)))
                        .executes(ctx -> {
                            var p = ctx.getSource().getPlayer();
                            int mode = p == null ? com.ziyete.jiuwei.link.Deploy.MODE_AUTO
                                    : com.ziyete.jiuwei.link.Deploy.getMode(p);
                            String now = mode == com.ziyete.jiuwei.link.Deploy.MODE_AUTO
                                    ? "跟随维度（只有辐射维度跳伞，其他维度原生落地）"
                                    : mode == com.ziyete.jiuwei.link.Deploy.MODE_AIRDROP
                                            ? "空投（离地 " + com.ziyete.jiuwei.link.Deploy.AIRDROP_HEIGHT + " 格）"
                                            : "原生";
                            ctx.getSource().sendSuccess(() -> Component.literal("当前复活部署：" + now), false);
                            return 1;
                        }))
                // PVP 总开关（0.6.16）：Java 版没有基岩版那条 /gamerule pvp，这里补一个随时能切的
                .then(Commands.literal("pvp")
                        .requires(src -> src.hasPermission(2))
                        .then(Commands.literal("on").executes(ctx -> setPvp(ctx, true)))
                        .then(Commands.literal("off").executes(ctx -> setPvp(ctx, false)))
                        .then(Commands.literal("reset").executes(JiuweiCommands::resetPvp))
                        .then(Commands.literal("query").executes(JiuweiCommands::pvpStatus))
                        .executes(JiuweiCommands::pvpStatus))
                // YSM 模型临时共享（0.6.17）：OP 闸门 / 列条目 / 手动撤下；上传本身走客户端 /jiuwei ysm push
                .then(Commands.literal("ysm")
                        .then(Commands.literal("upload")
                                .requires(src -> src.hasPermission(2))
                                .then(Commands.literal("on").executes(ctx -> setYsmUpload(ctx, true)))
                                .then(Commands.literal("off").executes(ctx -> setYsmUpload(ctx, false)))
                                .then(Commands.literal("status").executes(JiuweiCommands::ysmStatus))
                                .executes(JiuweiCommands::ysmStatus))
                        .then(Commands.literal("list").executes(JiuweiCommands::ysmList))
                        .then(Commands.literal("remove")
                                .requires(src -> src.hasPermission(2))
                                .then(Commands.argument("model", StringArgumentType.word())
                                        .executes(JiuweiCommands::ysmRemove))
                                .executes(ctx -> {
                                    ctx.getSource().sendSuccess(() -> Component.literal(
                                            "§7用法：/jiuwei ysm remove <模型ID>"), false);
                                    return 1;
                                }))
                        .executes(JiuweiCommands::ysmStatus))
                // 0.6.19：霜风狼（第六个伙伴）召唤 / 合体态开关 / 状态
                .then(Commands.literal("wolf")
                        .then(Commands.literal("spawn").executes(JiuweiCommands::wolfSpawn))
                        .then(Commands.literal("link").executes(JiuweiCommands::wolfLink))
                        .then(Commands.literal("status").executes(JiuweiCommands::wolfStatus))
                        // 台词试播：字幕条固定「霜风狼（蓝）：文本（白）」，实机验收 / 配台词都用这条
                        .then(Commands.literal("say")
                                .then(Commands.argument("文本", StringArgumentType.greedyString())
                                        .executes(JiuweiCommands::wolfSay)))
                        // 0.6.21：实机验收用的直放通道（不走冷却 / 充能 / 按键）
                        .then(Commands.literal("cast")
                                .then(Commands.literal("blade").executes(ctx -> wolfCast(ctx, 0)))
                                .then(Commands.literal("tail").executes(ctx -> wolfCast(ctx, 1)))
                                .then(Commands.literal("tornado").executes(ctx -> wolfCast(ctx, 2)))
                                .then(Commands.literal("summon").executes(ctx -> wolfCast(ctx, 3)))
                                // 0.6.41：天降巨狼验收通道 —— 直接把终极充满并选"究极巨化"，走真实的 10 秒读秒
                                .then(Commands.literal("ult").executes(JiuweiCommands::wolfUltDrop))
                                .executes(ctx -> {
                                    ctx.getSource().sendSuccess(() -> Component.literal(
                                            "§7用法：/jiuwei wolf cast <blade|tail|tornado|summon|ult>"), false);
                                    return 1;
                                }))
                        .executes(JiuweiCommands::wolfSpawn))
                // 0.6.22：换上场伙伴（面板装扮页点卡片走同一个入口）
                .then(Commands.literal("pet")
                        .then(Commands.literal("fox").executes(ctx -> petSwitch(ctx, false)))
                        .then(Commands.literal("wolf").executes(ctx -> petSwitch(ctx, true)))
                        .then(Commands.literal("status").executes(JiuweiCommands::petStatus))
                        .executes(ctx -> {
                            ctx.getSource().sendSuccess(() -> Component.literal(
                                    "§7用法：/jiuwei pet <fox|wolf|status>"), false);
                            return 1;
                        }))
                // 0.6.18：技能激活闸（暴风雪·域 / 雷爆区）：OP 直接给 / 收回，测试与补偿用
                .then(Commands.literal("skill")
                        .requires(src -> src.hasPermission(2))
                        .then(Commands.literal("grant")
                                .then(Commands.argument("玩家",
                                                net.minecraft.commands.arguments.EntityArgument.player())
                                        .then(Commands.argument("技能ID",
                                                        com.mojang.brigadier.arguments.IntegerArgumentType
                                                                .integer(0, com.ziyete.jiuwei.skill.SkillDefs.POOL_SIZE - 1))
                                                .executes(ctx -> skillLearnOp(ctx, true))))
                                .executes(ctx -> {
                                    ctx.getSource().sendSuccess(() -> Component.literal(
                                            "§7用法：/jiuwei skill grant <玩家> <技能ID>（4 = 暴风雪·域，5 = 雷爆区）"), false);
                                    return 1;
                                }))
                        .then(Commands.literal("reset")
                                .then(Commands.argument("玩家",
                                                net.minecraft.commands.arguments.EntityArgument.player())
                                        .then(Commands.argument("技能ID",
                                                        com.mojang.brigadier.arguments.IntegerArgumentType
                                                                .integer(0, com.ziyete.jiuwei.skill.SkillDefs.POOL_SIZE - 1))
                                                .executes(ctx -> skillLearnOp(ctx, false))))
                                .executes(ctx -> {
                                    ctx.getSource().sendSuccess(() -> Component.literal(
                                            "§7用法：/jiuwei skill reset <玩家> <技能ID>（清回未激活，不退经验）"), false);
                                    return 1;
                                }))
                        .executes(ctx -> {
                            ctx.getSource().sendSuccess(() -> Component.literal(
                                    "§7技能激活：\n"
                                            + "§7  /jiuwei skill grant <玩家> <技能ID>  直接激活\n"
                                            + "§7  /jiuwei skill reset <玩家> <技能ID>  清回未激活\n"
                                            + "§7技能ID：0 吟唱 / 1 暴风雪 / 2 冰锥 / 3 雷击 / 4 暴风雪·域 / 5 雷爆区"), false);
                            return 1;
                        }))
                .then(Commands.literal("starter")
                        .executes(ctx -> {
                            var p = ctx.getSource().getPlayer();
                            if (p == null) {
                                ctx.getSource().sendFailure(Component.literal("这个指令只能由玩家在游戏里执行"));
                                return 0;
                             }
                            // 清掉已领标记，再发一次（老存档光验证用）；九尾蛋一起补
                            p.getPersistentData().remove(com.ziyete.jiuwei.item.StarterKit.FLAG);
                            p.getPersistentData().remove("jiuwei:egg_given");
                            boolean ok = com.ziyete.jiuwei.item.StarterKit.grantIfFirst(p);
                            com.ziyete.jiuwei.event.JiuweiForgeEvents.giveEggIfFirst(p);
                            ctx.getSource().sendSuccess(() -> Component.literal(ok
                                    ? "已重发开局补给（随机枪 + 一组弹药 + 6 块护甲板 + 近战）并补了一枚九尾蛋"
                                    : "补给没发成：先看看背包有没有空位；九尾蛋已补"), false);
                            return 1;
                        }))
                .then(Commands.literal("squad")
                        .then(Commands.literal("max")
                                .requires(src -> src.hasPermission(2))
                                .then(Commands.argument("人数",
                                                com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 64))
                                        .executes(ctx -> {
                                            int n = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "人数");
                                            com.ziyete.jiuwei.link.SquadTeams.setMaxSize(n);
                                            int applied = com.ziyete.jiuwei.link.SquadTeams.maxSize();
                                            ctx.getSource().sendSuccess(() -> Component.literal("队伍人数上限已设为 "
                                                    + applied + "（默认 4）"), true);
                                            return 1;
                                        }))
                                .executes(ctx -> {
                                    ctx.getSource().sendSuccess(() -> Component.literal("当前队伍人数上限："
                                            + com.ziyete.jiuwei.link.SquadTeams.maxSize()), false);
                                    return 1;
                                }))
                        .then(Commands.literal("leave")
                                .executes(ctx -> {
                                    var p = ctx.getSource().getPlayer();
                                    if (p == null) {
                                        ctx.getSource().sendFailure(Component.literal("这个指令只能由玩家在游戏里执行"));
                                        return 0;
                                    }
                                    com.ziyete.jiuwei.link.SquadTeams.leave(p);
                                    return 1;
                                }))
                        .then(Commands.literal("kick")
                                .requires(src -> src.hasPermission(2))
                                .then(Commands.argument("玩家",
                                                com.mojang.brigadier.arguments.StringArgumentType.word())
                                        .executes(ctx -> {
                                            var p = ctx.getSource().getPlayer();
                                            if (p == null) {
                                                ctx.getSource().sendFailure(Component.literal("这个指令只能由玩家在游戏里执行"));
                                                return 0;
                                            }
                                            com.ziyete.jiuwei.link.SquadTeams.kick(p,
                                                    com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "玩家"));
                                            return 1;
                                        }))))
                .then(Commands.literal("charge")
                        .requires(src -> src.hasPermission(2))
                        .executes(ctx -> doCharge(ctx, -1))
                        .then(Commands.literal("all").executes(ctx -> doCharge(ctx, -1)))
                        .then(Commands.literal("q").executes(ctx -> doCharge(ctx, 0)))
                        .then(Commands.literal("e").executes(ctx -> doCharge(ctx, 1)))
                        .then(Commands.literal("x").executes(ctx -> doCharge(ctx, 3)))
                        .then(Commands.argument("槽",
                                        com.mojang.brigadier.arguments.IntegerArgumentType.integer(0, 3))
                                .executes(ctx -> doCharge(ctx,
                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "槽")))))
                .then(Commands.literal("supply")
                        .executes(ctx -> {
                            var p = ctx.getSource().getPlayer();
                            if (p == null) {
                                ctx.getSource().sendFailure(Component.literal("这个指令只能由玩家在游戏里执行"));
                                return 0;
                            }
                            if (!(p.level() instanceof net.minecraft.server.level.ServerLevel level)) {
                                return 0;
                            }
                            var t = com.ziyete.jiuwei.entity.SupplyTrader.spawnNear(level, p);
                            ctx.getSource().sendSuccess(() -> Component.literal(t == null
                                    ? "身边找不到空地，换个地方再试"
                                    : "已召唤九尾补给兵（青色发光那只，右键/按 F 直接补给）"), false);
                            return 1;
                        }))
                .then(Commands.literal("spawn")
                        .then(Commands.literal("village").executes(ctx -> spawnChoice(ctx, 1)))
                        .then(Commands.literal("default").executes(ctx -> spawnChoice(ctx, 0)))
                        .executes(ctx -> spawnChoice(ctx, -1)))
                .then(Commands.literal("anvil").executes(JiuweiCommands::placeAnvil))
                .then(Commands.literal("killtest")
                        .requires(src -> src.hasPermission(2))
                        .executes(ctx -> {
                            var p = ctx.getSource().getPlayer();
                            if (p == null) {
                                ctx.getSource().sendFailure(Component.literal("这个指令只能由玩家在游戏里执行"));
                                return 0;
                            }
                            String r = com.ziyete.jiuwei.dialogue.RedDressQuest.selfTest(p);
                            ctx.getSource().sendSuccess(() -> Component.literal(r), false);
                            return r.startsWith("已开自检") ? 1 : 0;
                        }))
                .then(Commands.literal("chat")
                        .then(Commands.literal("chatty").executes(ctx -> chatMode(ctx, "chatty")))
                        .then(Commands.literal("normal").executes(ctx -> chatMode(ctx, "normal")))
                        .then(Commands.literal("quiet").executes(ctx -> chatMode(ctx, "quiet")))
                        .then(Commands.literal("off").executes(ctx -> chatMode(ctx, "off")))
                        .then(Commands.literal("status").executes(ctx -> chatStatus(ctx)))
                        .executes(ctx -> chatStatus(ctx)))
                .then(Commands.literal("screen").executes(ctx -> screenStatus(ctx.getSource())))
                .then(Commands.literal("radshop")
                        .then(Commands.literal("helmet").executes(ctx -> radShopBuy(ctx, "helmet")))
                        .then(Commands.literal("pill").executes(ctx -> radShopBuy(ctx, "pill"))))
                .then(Commands.literal("foxshop")
                        .then(Commands.literal("helmet").executes(ctx -> foxShopBuy(ctx, "helmet")))
                        .then(Commands.literal("adv").executes(ctx -> foxShopBuy(ctx, "adv")))
                        .then(Commands.literal("pill").executes(ctx -> foxShopBuy(ctx, "pill")))
                        .then(Commands.literal("refill").executes(ctx -> foxShopBuy(ctx, "refill"))))
                .then(Commands.literal("radstatus").executes(JiuweiCommands::radStatus))
                .then(Commands.literal("radenter")
                        .then(Commands.literal("yes").executes(ctx -> radEnterAnswer(ctx, true)))
                        .then(Commands.literal("no").executes(ctx -> radEnterAnswer(ctx, false))))                .then(Commands.literal("horror")
                        .then(Commands.literal("list").executes(JiuweiCommands::horrorList))
                        .then(Commands.literal("scan").executes(JiuweiCommands::horrorScan))
                        .then(Commands.literal("learned").executes(JiuweiCommands::horrorLearned))
                        .then(Commands.literal("purge")
                                .executes(ctx -> horrorPurge(ctx, 32.0D))
                                .then(Commands.argument("radius",
                                                com.mojang.brigadier.arguments.DoubleArgumentType
                                                        .doubleArg(1.0D, 128.0D))
                                        .executes(ctx -> horrorPurge(ctx,
                                                com.mojang.brigadier.arguments.DoubleArgumentType
                                                        .getDouble(ctx, "radius")))))
                        .then(Commands.literal("reload").executes(ctx -> {
                            com.ziyete.jiuwei.entity.HorrorMobs.reload();
                            return horrorList(ctx);
                        }))
                        .then(Commands.literal("add")
                                .then(Commands.argument("modid", StringArgumentType.word())
                                        .executes(ctx -> {
                                            String id = StringArgumentType.getString(ctx, "modid");
                                            boolean added = com.ziyete.jiuwei.entity.HorrorMobs.add(id);
                                            ctx.getSource().sendSuccess(() -> Component.literal(added
                                                    ? "已加入恐怖模组清单：" + id
                                                    : "没有写入：" + id + "（可能已在清单里，或文件不可写）"), false);
                                            return 1;
                                        })))
                        .executes(JiuweiCommands::horrorList))
                .then(Commands.literal("ai")
                        .then(Commands.literal("status").executes(JiuweiCommands::status))
                        .then(Commands.literal("reload").executes(ctx -> {
                            AiConfig.load();
                            return status(ctx);
                        }))
                        .then(Commands.literal("on").executes(ctx -> {
                            AiConfig.setEnabled(true);
                            return ok(ctx, "AI 台词已开启");
                        }))
                        .then(Commands.literal("off").executes(ctx -> {
                            AiConfig.setEnabled(false);
                            return ok(ctx, "AI 台词已关闭，回到本地台词池");
                        }))
                        .then(Commands.literal("url")
                                .then(Commands.argument("地址", StringArgumentType.greedyString())
                                        .executes(ctx -> {
                                            AiConfig.setBaseUrl(StringArgumentType.getString(ctx, "地址"));
                                            return ok(ctx, "接口地址已设为 " + AiConfig.getBaseUrl());
                                        })))
                        .then(Commands.literal("key")
                                .then(Commands.argument("密钥", StringArgumentType.greedyString())
                                        .executes(ctx -> {
                                            AiConfig.setApiKey(StringArgumentType.getString(ctx, "密钥").trim());
                                            return ok(ctx, "密钥已保存（长度 " + AiConfig.getApiKey().length() + "）");
                                        })))
                        .then(Commands.literal("model")
                                .then(Commands.argument("模型", StringArgumentType.greedyString())
                                        .executes(ctx -> {
                                            AiConfig.setModel(StringArgumentType.getString(ctx, "模型").trim());
                                            return ok(ctx, "模型已设为 " + AiConfig.getModel());
                                        })))
                        .then(Commands.literal("prompt")
                                .then(Commands.argument("提示词", StringArgumentType.greedyString())
                                        .executes(ctx -> {
                                            AiConfig.setPersona(StringArgumentType.getString(ctx, "提示词"));
                                            return ok(ctx, "人设提示词已保存");
                                        })))
                        .then(Commands.literal("test").executes(ctx -> {
                            if (!AiConfig.isEnabled()) {
                                ctx.getSource().sendFailure(Component.literal("还没配好：需要 on + url + key + model"));
                                return 0;
                            }
                            var player = ctx.getSource().getPlayer();
                            ctx.getSource().sendSuccess(() -> Component.literal("已发出测试请求…"), false);
                            com.ziyete.jiuwei.dialogue.AiDialogue.ask(
                                    "测试：玩家刚打开设置，确认接口能用",
                                    "这群里没别人，就说一句。",
                                    line -> {
                                        if (player != null && player.server != null) {
                                            player.server.execute(() -> player.displayClientMessage(
                                                    Component.literal("[AI台词] " + line)
                                                            .withStyle(ChatFormatting.LIGHT_PURPLE), false));
                                        }
                                    });
                            return 1;
                        }))));
    }

    private static int horrorList(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        java.util.List<String> extra = com.ziyete.jiuwei.entity.HorrorMobs.extraNamespaces();
        src.sendSuccess(() -> Component.literal("—— 恐怖模组清单 ——").withStyle(ChatFormatting.LIGHT_PURPLE), false);
        src.sendSuccess(() -> Component.literal("内置：" + String.join(", ",
                com.ziyete.jiuwei.entity.HorrorMobs.HORROR_NAMESPACES)), false);
        src.sendSuccess(() -> Component.literal("额外：" + (extra.isEmpty() ? "（空）" : String.join(", ", extra))), false);
        java.util.List<String> learned = com.ziyete.jiuwei.entity.HorrorMobs.learnedTypes();
        src.sendSuccess(() -> Component.literal("行为学习：" + (learned.isEmpty() ? "（空）" : String.join(", ", learned))), false);
        src.sendSuccess(() -> Component.literal("配置文件：" + com.ziyete.jiuwei.entity.HorrorMobs.configFile()), false);
        src.sendSuccess(() -> Component.literal("怪物分类是 MONSTER 的生物不需要写清单，九尾本来就会打"), false);
        return 1;
    }

    private static int horrorLearned(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        java.util.List<String> learned = com.ziyete.jiuwei.entity.HorrorMobs.learnedTypes();
        src.sendSuccess(() -> Component.literal("—— 已学会的敌对生物 ——").withStyle(ChatFormatting.LIGHT_PURPLE), false);
        if (learned.isEmpty()) {
            src.sendSuccess(() -> Component.literal("还没有。让陌生怪打你一下，或先用 /jiuwei horror scan 看附近生物 ID"), false);
        } else {
            for (String s : learned) {
                src.sendSuccess(() -> Component.literal(s), false);
            }
        }
        src.sendSuccess(() -> Component.literal("文件：" + com.ziyete.jiuwei.entity.HorrorMobs.learnedFile()), false);
        return 1;
    }

    private static int horrorScan(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        var player = src.getPlayer();
        if (player == null) {
            src.sendFailure(Component.literal("这个指令只能由玩家在游戏里执行"));
            return 0;
        }
        src.sendSuccess(() -> Component.literal("—— 附近 32 格内的生物 ——").withStyle(ChatFormatting.LIGHT_PURPLE), false);
        for (String line : com.ziyete.jiuwei.entity.HorrorMobs.scanNearby(player)) {
            src.sendSuccess(() -> Component.literal(line), false);
        }
        src.sendSuccess(() -> Component.literal("要手动加就把冒号前的 modid 填进 /jiuwei horror add <modid>；不加也行，它打你一下九尾就会自己学会"), false);
        return 1;
    }

    /** /jiuwei horror purge [半径]：把附近的敌对（含不是活体实体的怪）按九尾的标准直接抹掉 */
    private static int horrorPurge(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx, double radius) {
        CommandSourceStack src = ctx.getSource();
        var player = src.getPlayer();
        if (player == null) {
            src.sendFailure(Component.literal("这个指令只能由玩家在游戏里执行"));
            return 0;
        }
        java.util.List<net.minecraft.world.entity.Entity> targets = player.level().getEntities(player,
                player.getBoundingBox().inflate(radius),
                e -> com.ziyete.jiuwei.entity.HorrorMobs.isPurgeable(e, player));
        int n = 0;
        for (net.minecraft.world.entity.Entity e : targets) {
            com.ziyete.jiuwei.link.TrueDamage.hardKillAny(e,
                    player.damageSources().playerAttack(player));
            n++;
        }
        int finalN = n;
        src.sendSuccess(() -> Component.literal("已抹除附近 " + (int) radius + " 格内的敌对 "
                + finalN + " 个（含非活体实体）").withStyle(ChatFormatting.LIGHT_PURPLE), false);
        return n;
    }

    private static int deploy(CommandContext<CommandSourceStack> ctx, int mode) {
        var player = ctx.getSource().getPlayer();
        if (player == null) {
            ctx.getSource().sendFailure(Component.literal("这个设置只能由玩家自己切换"));
            return 0;
        }
        com.ziyete.jiuwei.link.Deploy.setMode(player, mode);
        return 1;
    }

    /**
     * /jiuwei pvp on|off：0.6.16 补的 PVP 总开关。
     * <p>
     * Java 版没有基岩版那条 {@code /gamerule pvp}，专用服务器只能改 server.properties 再重启，
     * 单人世界只能在对局域网开放里勾，这里给 OP 一个随时切、切完立刻生效、写进存档的入口。
     */
    private static int setPvp(CommandContext<CommandSourceStack> ctx, boolean on) {
        CommandSourceStack src = ctx.getSource();
        com.ziyete.jiuwei.link.PvpSwitch.set(src.getServer(), on);
        src.sendSuccess(() -> Component.literal(on
                ? "PVP 已开启：只放行玩家阵营之间（含敌方阵营没合体的九尾）的伤害，怪物/环境照常"
                : "PVP 已关闭：玩家打玩家、打敌方九尾全部免伤，怪物/爆炸/摔落/辐射照常扣血，不用重启")
                .withStyle(ChatFormatting.GREEN), false);
        return 1;
    }

    /** /jiuwei pvp reset：清掉模组开关，回落到原版 server.properties / 单人世界设置 */
    private static int resetPvp(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        com.ziyete.jiuwei.link.PvpSwitch.reset(src.getServer());
        boolean now = com.ziyete.jiuwei.link.PvpSwitch.enabled(src.getServer());
        src.sendSuccess(() -> Component.literal("模组开关已清除，回落到原版设置：现在 PVP "
                + (now ? "开启" : "关闭")), false);
        return 1;
    }

    /** /jiuwei pvp：打印现在开没开、这个值是谁定的 */
    /** 0.6.18：/jiuwei skill grant|reset —— 直接改激活位（grant 不扣经验，reset 不退经验） */
    private static int skillLearnOp(CommandContext<CommandSourceStack> ctx, boolean grant)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        net.minecraft.server.level.ServerPlayer target =
                net.minecraft.commands.arguments.EntityArgument.getPlayer(ctx, "玩家");
        int skill = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "技能ID");
        int variant = com.ziyete.jiuwei.skill.SkillKit.variantOf(target);
        if (!com.ziyete.jiuwei.skill.SkillDefs.hasSkill(variant, skill)) {
            ctx.getSource().sendFailure(Component.literal("技能 ID " + skill + " 不在 "
                    + (variant == 1 ? "紫夜" : "冰九尾") + " 形态的技能池里"));
            return 0;
        }
        String name = com.ziyete.jiuwei.skill.SkillDefs.skillName(variant, skill);
        String who = target.getGameProfile().getName();
        if (grant) {
            com.ziyete.jiuwei.skill.SkillLearn.forceActivate(target, skill);
            target.displayClientMessage(Component.literal("OP 给你激活了「" + name + "」")
                    .withStyle(net.minecraft.ChatFormatting.AQUA), true);
            ctx.getSource().sendSuccess(() -> Component.literal("已给 " + who + " 激活「" + name + "」"), true);
        } else {
            com.ziyete.jiuwei.skill.SkillLearn.revoke(target, skill);
            target.displayClientMessage(Component.literal("「" + name + "」被 OP 收回（已装的话换回默认）")
                    .withStyle(net.minecraft.ChatFormatting.GRAY), true);
            ctx.getSource().sendSuccess(() -> Component.literal("已把 " + who + " 的「" + name
                    + "」清回未激活"), true);
        }
        return 1;
    }

    private static int pvpStatus(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        String text = com.ziyete.jiuwei.link.PvpSwitch.describe(src.getServer());
        src.sendSuccess(() -> Component.literal("§d" + text), false);
        src.sendSuccess(() -> Component.literal("§7用法：/jiuwei pvp on|off|reset|query"), false);
        return 1;
    }

    // ---------------------------------------------------------------- YSM 模型共享

    /** /jiuwei ysm upload on|off：OP 闸门，管玩家还能不能往服务端传模型 */
    private static int setYsmUpload(CommandContext<CommandSourceStack> ctx, boolean on) {
        CommandSourceStack src = ctx.getSource();
        com.ziyete.jiuwei.link.YsmShare.setAllowed(src.getServer(), on);
        src.sendSuccess(() -> Component.literal(on
                ? "玩家上传 YSM 模型：开（落 auth，只授权上传者本人，离线满 60 分钟自动撤下）"
                : "玩家上传 YSM 模型：关（已有条目继续按离线计时清理）")
                .withStyle(ChatFormatting.GREEN), false);
        return 1;
    }

    /** /jiuwei ysm：看闸门和条目数 */
    private static int ysmStatus(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        var server = src.getServer();
        if (server == null) {
            return 0;
        }
        boolean on = com.ziyete.jiuwei.link.YsmShare.allowed(server);
        int n = com.ziyete.jiuwei.link.YsmShare.list(server).size();
        src.sendSuccess(() -> Component.literal("§dYSM 临时模型：上传 " + (on ? "§a开" : "§c关")
                + "§d，当前条目 §f" + n), false);
        src.sendSuccess(() -> Component.literal(
                "§7用法：/jiuwei ysm upload on|off | list | remove <模型ID>；上传请在客户端敲 /jiuwei ysm push <模型ID>"),
                false);
        return 1;
    }

    /** /jiuwei ysm list：谁传了什么、还在不在世 */
    private static int ysmList(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        var server = src.getServer();
        if (server == null) {
            return 0;
        }
        var all = com.ziyete.jiuwei.link.YsmShare.list(server);
        if (all.isEmpty()) {
            src.sendSuccess(() -> Component.literal("§7当前没有临时共享模型"), false);
            return 1;
        }
        long now = System.currentTimeMillis();
        int i = 0;
        for (var e : all) {
            final String line = "§d" + e.modelId + " §7| 作者 §f" + e.ownerName
                    + " §7| " + (server.getPlayerList().getPlayer(e.owner) != null
                            ? "§a在线"
                            : "§e离线 " + ((now - e.lastSeen) / 60000L) + " 分，满 "
                                    + (com.ziyete.jiuwei.link.YsmShare.OFFLINE_LIMIT_MS / 60000L) + " 分撤下")
                    + " §7| 目录 " + (java.nio.file.Files.isDirectory(
                            com.ziyete.jiuwei.link.YsmShare.authDir(e.modelId)) ? "§a在" : "§c缺");
            src.sendSuccess(() -> Component.literal(line), false);
            if (++i >= 20) {
                src.sendSuccess(() -> Component.literal("§7（只显示前 20 条）"), false);
                break;
            }
        }
        return 1;
    }

    /** /jiuwei ysm remove <模型ID>：立刻撤（删 auth 目录 + reload + 通知客户端） */
    private static int ysmRemove(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        var server = src.getServer();
        if (server == null) {
            return 0;
        }
        String modelId = StringArgumentType.getString(ctx, "model");
        if (com.ziyete.jiuwei.link.YsmShare.list(server).stream().noneMatch(e -> e.modelId.equals(modelId))
                && !java.nio.file.Files.isDirectory(com.ziyete.jiuwei.link.YsmShare.authDir(modelId))) {
            src.sendSuccess(() -> Component.literal("§c没有这个条目：" + modelId), false);
            return 0;
        }
        com.ziyete.jiuwei.link.YsmShare.remove(server, modelId, "OP 手动撤下");
        src.sendSuccess(() -> Component.literal("§a已撤下 " + modelId + "（目录已删、已 reload）"), false);
        return 1;
    }

    private static int status(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        String key = AiConfig.getApiKey();
        String masked = key.isEmpty() ? "（未设置）"
                : key.length() <= 6 ? "***" : key.substring(0, 3) + "***" + key.substring(key.length() - 3);
        src.sendSuccess(() -> Component.literal("—— 九尾对话 AI ——").withStyle(ChatFormatting.LIGHT_PURPLE), false);
        src.sendSuccess(() -> Component.literal("开关：" + (AiConfig.isEnabled() ? "开" : "关")
                + "（enabled=" + AiConfig.isEnabled() + "）"), false);
        src.sendSuccess(() -> Component.literal("地址：" + AiConfig.getBaseUrl()), false);
        src.sendSuccess(() -> Component.literal("模型：" + AiConfig.getModel()), false);
        src.sendSuccess(() -> Component.literal("密钥：" + masked), false);
        src.sendSuccess(() -> Component.literal("超时：" + AiConfig.getTimeoutSeconds() + " 秒"), false);
        src.sendSuccess(() -> Component.literal("配置：" + AiConfig.getFilePath()), false);
        return 1;
    }

    /** /jiuwei anvil：在脚边放一个九尾铁砧（发光描边、挖不走，右键开锻造台） */
    private static int placeAnvil(CommandContext<CommandSourceStack> ctx) {
        var p = ctx.getSource().getPlayer();
        if (p == null) {
            ctx.getSource().sendFailure(Component.literal("这个指令只能由玩家在游戏里执行"));
            return 0;
        }
        var level = p.level();
        net.minecraft.core.BlockPos base = p.blockPosition();
        net.minecraft.core.BlockPos pos = null;
        // 优先放正前方 2 格，方便一眼看到发光描边
        net.minecraft.core.BlockPos front = base.relative(p.getDirection(), 2);
        if (level.isEmptyBlock(front) && !level.isEmptyBlock(front.below())) {
            pos = front;
        }
        for (int dx = -2; dx <= 2 && pos == null; dx++) {
            for (int dz = -2; dz <= 2 && pos == null; dz++) {
                net.minecraft.core.BlockPos c = base.offset(dx, 0, dz);
                if (level.isEmptyBlock(c) && !level.isEmptyBlock(c.below())) {
                    pos = c;
                }
            }
        }
        if (pos == null) {
            return ok(ctx, "脚边没有空地，换个地方再试");
        }
        level.setBlockAndUpdate(pos, com.ziyete.jiuwei.JiuweiMod.JIUWEI_ANVIL.get().defaultBlockState());
        return ok(ctx, "九尾铁砧已放在 " + pos.getX() + " / " + pos.getY() + " / " + pos.getZ()
                + "（发光描边那只，右键开锻造台，挖不走）");
    }

    /** /jiuwei spawn [village|default]：不带参数就把选择界面再弹一次 */
    private static int spawnChoice(CommandContext<CommandSourceStack> ctx, int choice) {
        var p = ctx.getSource().getPlayer();
        if (p == null) {
            ctx.getSource().sendFailure(Component.literal("这个指令只能由玩家在游戏里执行"));
            return 0;
        }
        if (choice < 0) {
            p.getPersistentData().remove(com.ziyete.jiuwei.link.SpawnChoice.TAG);
            com.ziyete.jiuwei.network.JiuweiNetwork.sendSpawnChoice(p);
            return ok(ctx, "出生方式选择界面已重新弹出");
        }
        com.ziyete.jiuwei.link.SpawnChoice.apply(p, choice, true);
        return 1;
    }

    /** /jiuwei screen：打印当前界面归属，看是不是别的模组抢了死亡界面 */
    private static int screenStatus(net.minecraft.commands.CommandSourceStack src) {
        String text = "（专用服务端没有界面信息，请到客户端执行）";
        if (net.minecraftforge.fml.loading.FMLEnvironment.dist
                == net.minecraftforge.api.distmarker.Dist.CLIENT) {
            text = com.ziyete.jiuwei.client.JiuweiScreenGuard.statusText();
        }
        final String out = text;
        src.sendSuccess(() -> Component.literal("[界面守卫] " + out), false);
        return 1;
    }
    private static int chatMode(CommandContext<CommandSourceStack> ctx, String mode) {
        com.ziyete.jiuwei.dialogue.TalkRate.setMode(mode);
        return ok(ctx, "九尾话痨档位：" + com.ziyete.jiuwei.dialogue.TalkRate.describe());
    }

    private static int chatStatus(CommandContext<CommandSourceStack> ctx) {
        return ok(ctx, "九尾话痨档位：" + com.ziyete.jiuwei.dialogue.TalkRate.describe()
                + " · 可改 /jiuwei chat chatty|normal|quiet|off");
    }

    private static int ok(CommandContext<CommandSourceStack> ctx, String msg) {
        ctx.getSource().sendSuccess(() -> Component.literal(msg).withStyle(ChatFormatting.GREEN), false);
        return 1;
    }

    /** /jiuwei radshop helmet|pill：界面上的聊天按钮点下来就走这里 */
    private static int radShopBuy(CommandContext<CommandSourceStack> ctx, String kind) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) {
            ctx.getSource().sendFailure(Component.literal("这个指令只能由玩家在游戏里执行"));
            return 0;
        }
        boolean traded = switch (kind) {
            case "helmet" -> com.ziyete.jiuwei.economy.RadShop.buyBasicHelmet(player);
            case "pill" -> com.ziyete.jiuwei.economy.RadShop.buyRadPill(player);
            default -> false;
        };
        return traded ? 1 : 0;
    }

    /** /jiuwei foxshop helmet|adv|pill|refill：九尾狐货架按钮点下来走这里 */
    private static int foxShopBuy(CommandContext<CommandSourceStack> ctx, String kind) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) {
            ctx.getSource().sendFailure(Component.literal("这个指令只能由玩家在游戏里执行"));
            return 0;
        }
        return com.ziyete.jiuwei.economy.RadShop.buyFromFox(player, kind) ? 1 : 0;
    }

    /** /jiuwei radstatus：把防护池、头盔防毒剩余、辐射阶段一次列清楚（实机自查用） */
    private static int radStatus(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) {
            ctx.getSource().sendFailure(Component.literal("这个指令只能由玩家在游戏里执行"));
            return 0;
        }
        int pool = com.ziyete.jiuwei.worldgen.RadiationProtection.getPool(player);
        int helm = com.ziyete.jiuwei.worldgen.RadiationProtection.helmetCharge(player);
        boolean inside = player.level().dimension().equals(RAD_DIM);
        String where = inside ? "§b辐射维度" : "§7其它维度";
        StringBuilder sb = new StringBuilder("§5☢ 辐射状态 §7· " + where + "\n");
        sb.append("§7药剂池：§b").append(pool).append("§7/300 秒\n");
        sb.append("§7头盔防毒：§b").append(helm).append("§7 秒\n");
        if (inside) {
            sb.append("§7阶段：§b").append(com.ziyete.jiuwei.worldgen.RadiationZone.phaseName())
                    .append("§7 · 剩余 §b")
                    .append(com.ziyete.jiuwei.worldgen.RadiationZone.remainSeconds(player.serverLevel()))
                    .append("§7 秒\n");
            boolean inZone = com.ziyete.jiuwei.worldgen.RadiationZone
                    .isInZone(player.getX(), player.getZ());
            sb.append("§7你当前位置：").append(inZone ? "§c在辐射区内（每秒被侵蚀）" : "§a在安全区");
        }
        player.displayClientMessage(Component.literal(sb.toString()), false);
        return 1;
    }

    /** /jiuwei radenter yes|no：紫信标进场确认按钮点下来走这里 */
    private static int radEnterAnswer(CommandContext<CommandSourceStack> ctx, boolean yes) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) {
            ctx.getSource().sendFailure(Component.literal("这个指令只能由玩家在游戏里执行"));
            return 0;
        }
        return com.ziyete.jiuwei.worldgen.RadEntry.answer(player, yes) ? 1 : 0;
    }

    // ------------------------------------------------------------ 霜风狼（0.6.19）

    /** /jiuwei wolf spawn：召唤一只认主的霜风狼并绑定 */
    private static int wolfSpawn(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) {
            ctx.getSource().sendFailure(Component.literal("这个指令只能由玩家在游戏里执行"));
            return 0;
        }
        var existing = com.ziyete.jiuwei.link.FrostwolfLink.findBound(player);
        if (existing != null) {
            existing.moveTo(player.getX() + 1.5D, player.getY(), player.getZ(), player.getYRot(), 0F);
            ctx.getSource().sendSuccess(() -> Component.literal("§b霜风狼已经在身边了（坐标已拉过来）"), false);
            return 1;
        }
        var wolf = com.ziyete.jiuwei.JiuweiMod.FROSTWOLF.get().create(player.serverLevel());
        if (wolf == null) {
            ctx.getSource().sendFailure(Component.literal("霜风狼召唤失败（实体创建返回 null）"));
            return 0;
        }
        wolf.moveTo(player.getX() + 1.5D, player.getY(), player.getZ(), player.getYRot(), 0F);
        wolf.tameTo(player, false);
        player.serverLevel().addFreshEntity(wolf);
        com.ziyete.jiuwei.link.FrostwolfLink.bind(player, wolf);
        ctx.getSource().sendSuccess(() -> Component.literal(
                "§b霜风狼已召唤并绑定 §7· 宠物态（只能放 X 冰封龙卷，Q/E 要先合体）§f · §b/jiuwei wolf link §7切合体态，"
                        + "合体后可放 Q 冰刃 / E 尾击 / X 冰封龙卷"), false);
        return 1;
    }

    /** /jiuwei wolf link：合体态开关 */
    private static int wolfLink(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) {
            ctx.getSource().sendFailure(Component.literal("这个指令只能由玩家在游戏里执行"));
            return 0;
        }
        if (!com.ziyete.jiuwei.link.FrostwolfLink.hasBound(player)) {
            ctx.getSource().sendFailure(Component.literal("还没有绑定的霜风狼，先 /jiuwei wolf spawn"));
            return 0;
        }
        boolean linked = com.ziyete.jiuwei.link.FrostwolfLink.toggle(player);
        ctx.getSource().sendSuccess(() -> Component.literal(linked
                ? "§b已进入合体态：Q 冰刃 / E 霜刺尾击 / X 冰封龙卷"
                : "§7已退出合体态：只剩 Q 冰刃可用（8 秒 1 次）"), false);
        return 1;
    }

    /** /jiuwei wolf status */
    private static int wolfStatus(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) {
            ctx.getSource().sendFailure(Component.literal("这个指令只能由玩家在游戏里执行"));
            return 0;
        }
        var wolf = com.ziyete.jiuwei.link.FrostwolfLink.findBound(player);
        boolean bound = com.ziyete.jiuwei.link.FrostwolfLink.hasBound(player);
        boolean linked = com.ziyete.jiuwei.link.FrostwolfLink.isLinked(player);
        int pack = player.level() instanceof net.minecraft.server.level.ServerLevel level
                ? com.ziyete.jiuwei.link.FrostwolfLink.packSize(level, player) : 0;
        StringBuilder sb = new StringBuilder("§b霜风狼状态\n");
        sb.append("§7绑定：").append(bound ? "§a有" : "§c无");
        if (wolf != null) {
            sb.append("§7 · 血量 §b").append((int) wolf.getHealth()).append("§7/")
                    .append((int) wolf.getMaxHealth())
                    .append("§7 · 距离 §b").append((int) wolf.distanceTo(player)).append("§7 格");
        }
        sb.append("\n§7形态：").append(linked ? "§b合体态" : "§7宠物态");
        sb.append("\n§7霜狼群：§b").append(pack).append("§7/")
                .append(com.ziyete.jiuwei.link.FrostwolfLink.PACK_MAX).append(" 只");
        sb.append("\n§7技能栏：").append(linked
                ? "§bQ 冰刃 / E 尾击 / X 冰封龙卷"
                : "§bQ 冰刃（8 秒）§7 · E/X 需合体态");
        player.displayClientMessage(Component.literal(sb.toString()), false);
        return 1;
    }

    /**
     * /jiuwei pet &lt;fox|wolf&gt;
     * 换上场伙伴：wolf = 九尾收起、霜风狼上场；fox = 霜风狼收起、九尾放回。
     */
    private static int petSwitch(CommandContext<CommandSourceStack> ctx, boolean toWolf) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) {
            ctx.getSource().sendFailure(Component.literal("这个指令只能由玩家在游戏里执行"));
            return 0;
        }
        boolean ok = toWolf
                ? com.ziyete.jiuwei.link.Companions.switchToWolf(player)
                : com.ziyete.jiuwei.link.Companions.switchToFox(player);
        return ok ? 1 : 0;
    }

    /** /jiuwei pet status：现在上场的是谁、两只各自的处境 */
    private static int petStatus(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) {
            ctx.getSource().sendFailure(Component.literal("这个指令只能由玩家在游戏里执行"));
            return 0;
        }
        boolean wolfOn = com.ziyete.jiuwei.link.Companions.isWolf(player);
        var fox = com.ziyete.jiuwei.link.FoxBinding.getBound(player);
        var wolf = com.ziyete.jiuwei.link.FrostwolfLink.findBound(player);
        StringBuilder sb = new StringBuilder("§b伙伴状态\n");
        sb.append("§7上场：").append(wolfOn ? "§b霜风狼" : "§b九尾");
        sb.append("\n§7九尾：").append(fox != null ? "§a在场" : "§7收起/无")
                .append("§7 · 快照肤色 §b").append(com.ziyete.jiuwei.link.FoxFollow.savedVariant(player))
                .append("§7 · 链接 ").append(com.ziyete.jiuwei.link.LinkState.isLinked(player) ? "§a是" : "§7否");
        sb.append("\n§7霜风狼：").append(wolf != null ? "§a在场" : "§7收起/无")
                .append(com.ziyete.jiuwei.link.FrostwolfLink.hasBound(player)
                        ? "§7 · 绑定 §a有" : "§7 · 绑定 §c无");
        player.displayClientMessage(Component.literal(sb.toString()), false);
        return 1;
    }

    /**
     * /jiuwei wolf say &lt;文本&gt;
     * 让霜风狼发一条字幕台词：格式固定「霜风狼（蓝色）：文本（白色）」。
     * 既做台词试播，也给以后狼的随机台词/剧情台词复用同一个出口。
     */
    private static int wolfSay(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) {
            return 0;
        }
        String text = StringArgumentType.getString(ctx, "文本");
        com.ziyete.jiuwei.network.JiuweiNetwork.sendWolfDialogue(player, text);
        return 1;
    }

    /**
     * /jiuwei wolf cast &lt;blade|tail|tornado|summon&gt;
     * 实机验收用：直接调 FrostwolfSkills，不经过 Q/E/X 按键、不查冷却和充能。
     * blade = 回旋冰刃 / tail = 霜刺尾击 / tornado = 合体态冰封龙卷 / summon = 未链接召唤龙卷
     */
    private static int wolfCast(CommandContext<CommandSourceStack> ctx, int which) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) {
            ctx.getSource().sendFailure(Component.literal("这个指令只能由玩家在游戏里执行"));
            return 0;
        }
        if (!com.ziyete.jiuwei.link.FrostwolfLink.hasBound(player)) {
            ctx.getSource().sendFailure(Component.literal("还没有绑定的霜风狼，先 /jiuwei wolf spawn"));
            return 0;
        }
        boolean ok = switch (which) {
            case 0 -> com.ziyete.jiuwei.skill.FrostwolfSkills.blade(player);
            case 1 -> com.ziyete.jiuwei.skill.FrostwolfSkills.tailSmash(player);
            case 2 -> com.ziyete.jiuwei.skill.FrostwolfSkills.tornado(player);
            default -> com.ziyete.jiuwei.skill.FrostwolfSkills.summonTornado(player);
        };
        String name = switch (which) {
            case 0 -> "回旋冰刃";
            case 1 -> "霜刺尾击";
            case 2 -> "冰封龙卷（合体态）";
            default -> "冰封龙卷（召唤）";
        };
        if (ok) {
            ctx.getSource().sendSuccess(() -> Component.literal("§b已释放：" + name), false);
            return 1;
        }
        ctx.getSource().sendFailure(Component.literal("释放失败：" + name + "（可能没有目标或状态不允许）"));
        return 0;
    }

    /** 0.6.41：天降巨狼验收 —— 把终极充能直接顶满，再选"究极巨化"（真实 10 秒读秒后落地） */
    private static int wolfUltDrop(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) {
            ctx.getSource().sendFailure(Component.literal("这个指令只能由玩家在游戏里执行"));
            return 0;
        }
        player.getPersistentData().putInt("jiuwei:ult_kills", com.ziyete.jiuwei.link.Ultimate.NEED_KILLS);
        boolean ok = com.ziyete.jiuwei.link.Ultimate.cast(player, com.ziyete.jiuwei.link.Ultimate.KIND_GIANT);
        if (ok) {
            ctx.getSource().sendSuccess(() -> Component.literal(
                    "§b终极已充满并选择究极巨化：10 秒后落天降巨狼（霜风狼上场时）"), false);
            return 1;
        }
        ctx.getSource().sendFailure(Component.literal("选择失败：终极轮盘可能还在读秒"));
        return 0;
    }
}
