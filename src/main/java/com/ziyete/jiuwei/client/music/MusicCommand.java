package com.ziyete.jiuwei.client.music;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * /jiuwei music ...
 *
 * 全部是纯客户端命令：只影响本机播放器和面板显示，不发给服务器。
 */
public final class MusicCommand {

    private MusicCommand() {}

    private static void ok(CommandSourceStack src, String msg) {
        src.sendSuccess(() -> Component.literal(msg), false);
    }

    public static LiteralArgumentBuilder<CommandSourceStack> build() {
        return Commands.literal("music")
                .executes(ctx -> {
                    MusicEngine e = MusicEngine.get();
                    MusicTrack t = e.current();
                    ok(ctx.getSource(), "音源=" + MusicConfig.get().defaultSource
                            + " | 面板=" + (MusicConfig.get().panelEnabled ? "开" : "关")
                            + " | " + (t == null ? "未播放" : t.toString() + (e.isPaused() ? "（暂停）" : e.isPlaying() ? "（播放中）" : "")));
                    return 1;
                })
                .then(Commands.literal("panel")
                        .executes(ctx -> {
                            MusicConfig c = MusicConfig.get();
                            c.panelEnabled = !c.panelEnabled;
                            c.save();
                            ok(ctx.getSource(), "聊天音乐面板：" + (c.panelEnabled ? "开" : "关"));
                            return 1;
                        })
                        .then(Commands.literal("on").executes(ctx -> {
                            MusicConfig c = MusicConfig.get();
                            c.panelEnabled = true;
                            c.save();
                            ok(ctx.getSource(), "聊天音乐面板：开");
                            return 1;
                        }))
                        .then(Commands.literal("off").executes(ctx -> {
                            MusicConfig c = MusicConfig.get();
                            c.panelEnabled = false;
                            c.save();
                            ok(ctx.getSource(), "聊天音乐面板：关");
                            return 1;
                        }))
                        // 面板停靠位置：压住别的 HUD（队友列表、多人信息等）就换一个
                        .then(Commands.literal("corner")
                                .then(Commands.argument("c", StringArgumentType.word())
                                        .suggests((c, b) -> {
                                            b.suggest("mid");
                                            b.suggest("left");
                                            b.suggest("right");
                                            b.suggest("top");
                                            return b.buildFuture();
                                        })
                                        .executes(ctx -> {
                                            String v = StringArgumentType.getString(ctx, "c").toLowerCase();
                                            MusicConfig c = MusicConfig.get();
                                            c.panelCorner = switch (v) {
                                                case "mid", "middle", "center", "right-mid", "右中" -> 3;
                                                case "right", "右下" -> 1;
                                                case "top", "左上" -> 2;
                                                default -> 0;
                                            };
                                            c.cornerMigrated = true;
                                            c.save();
                                            String label = switch (c.panelCorner) {
                                                case 1 -> "右下";
                                                case 2 -> "左上";
                                                case 3 -> "右中";
                                                default -> "左下";
                                            };
                                            ok(ctx.getSource(), "面板位置：" + label);
                                            return 1;
                                        }))))
                .then(Commands.literal("pause").executes(ctx -> {
                    MusicEngine.get().togglePause();
                    ok(ctx.getSource(), MusicEngine.get().isPaused() ? "已暂停" : "继续播放");
                    return 1;
                }))
                .then(Commands.literal("next").executes(ctx -> {
                    MusicEngine.get().playNext();
                    ok(ctx.getSource(), "下一首");
                    return 1;
                }))
                .then(Commands.literal("prev").executes(ctx -> {
                    MusicEngine.get().playPrev();
                    ok(ctx.getSource(), "上一首");
                    return 1;
                }))
                .then(Commands.literal("stop").executes(ctx -> {
                    MusicEngine.get().stop();
                    ok(ctx.getSource(), "已停止");
                    return 1;
                }))
                .then(Commands.literal("volume")
                        .then(Commands.argument("v", IntegerArgumentType.integer(0, 100)).executes(ctx -> {
                            int v = IntegerArgumentType.getInteger(ctx, "v");
                            MusicEngine.get().setVolume(v);
                            MusicConfig.get().save();
                            ok(ctx.getSource(), "音量 " + v);
                            return 1;
                        })))
                .then(Commands.literal("radio")
                        .executes(ctx -> radio(ctx.getSource(), ""))
                        .then(Commands.argument("kw", StringArgumentType.greedyString())
                                .executes(ctx -> radio(ctx.getSource(), StringArgumentType.getString(ctx, "kw")))))
                .then(Commands.literal("search")
                        .then(Commands.argument("kw", StringArgumentType.greedyString())
                                .executes(ctx -> {
                                    String kw = StringArgumentType.getString(ctx, "kw");
                                    ok(ctx.getSource(), "搜索网易云：" + kw);
                                    async(() -> NeteaseWeb.search(kw, 20), "网易云", ctx.getSource());
                                    return 1;
                                })))
                .then(Commands.literal("local").executes(ctx -> {
                    List<MusicTrack> list = LocalMusicLibrary.scan();
                    ok(ctx.getSource(), "本地曲目 " + list.size() + " 首（" + LocalMusicLibrary.ensureFolder() + "）");
                    if (!list.isEmpty()) {
                        MusicEngine.get().setQueue(list, 0);
                        MusicEngine.get().playIndex(0);
                    }
                    return 1;
                }))
                .then(Commands.literal("folder").executes(ctx -> {
                    ok(ctx.getSource(), "本地音乐目录：" + LocalMusicLibrary.ensureFolder());
                    return 1;
                }))
                .then(Commands.literal("reload").executes(ctx -> {
                    MusicConfig.reload();
                    MusicEngine.get().setVolume(MusicConfig.get().volume);
                    ok(ctx.getSource(), "已重载 config/jiuwei/music.json");
                    return 1;
                }))
                .then(Commands.literal("source")
                        .then(Commands.argument("name", StringArgumentType.word())
                                .suggests((c, b) -> {
                                    b.suggest("local");
                                    b.suggest("radio");
                                    b.suggest("netease");
                                    return b.buildFuture();
                                })
                                .executes(ctx -> {
                                    String n = StringArgumentType.getString(ctx, "name");
                                    MusicConfig c = MusicConfig.get();
                                    c.defaultSource = n;
                                    c.save();
                                    ok(ctx.getSource(), "默认音源：" + n);
                                    return 1;
                                })))
                // ---- 网易云凭据：只保留玩家自己扫码/粘贴的 Cookie，其余一概没有
                .then(Commands.literal("api")
                        .executes(ctx -> {
                            MusicConfig.Netease n = MusicConfig.get().netease;
                            ok(ctx.getSource(), "网易云登录状态：cookie=" + (n.cookie == null || n.cookie.isEmpty() ? "未填" : "已填（" + n.cookie.length() + " 字符）"));
                            ok(ctx.getSource(), "填写：/jiuwei music api cookie <网页 Cookie>  ·  /jiuwei music api clear");
                            return 1;
                        })
                        .then(Commands.literal("cookie")
                                .then(Commands.argument("v", StringArgumentType.greedyString())
                                        .executes(ctx -> {
                                            MusicConfig.Netease n = MusicConfig.get().netease;
                                            n.cookie = StringArgumentType.getString(ctx, "v").trim();
                                            MusicConfig.get().save();
                                            ok(ctx.getSource(), "网易云 Cookie 已保存（长度 " + n.cookie.length() + "），现在可以取 VIP/版权歌直链");
                                            return 1;
                                        })))
                        .then(Commands.literal("clear").executes(ctx -> {
                            MusicConfig.Netease n = MusicConfig.get().netease;
                            n.cookie = "";
                            n.allowVip = false;
                            MusicConfig.get().save();
                            ok(ctx.getSource(), "网易云 Cookie 已清空");
                            return 1;
                        })));
    }

    private static int radio(CommandSourceStack src, String kw) {
        final String q = kw == null ? "" : kw.trim();
        if (q.equals("clearbad")) {
            int n = RadioBlacklist.clear();
            ok(src, "已清空坏台屏蔽名单（原 " + n + " 条），下次拉列表会重新出现");
            return 1;
        }
        if (q.equals("bad")) {
            ok(src, "坏台屏蔽名单：" + RadioBlacklist.size() + " 条（文件 config/jiuwei/radio-bad.txt）");
            return 1;
        }
        ok(src, q.isEmpty() ? "电台：按国家热门取台" : "电台：搜索 " + q);
        async(() -> RadioBrowser.search(q, 25), "电台", src);
        return 1;
    }

    private static void async(java.util.function.Supplier<List<MusicTrack>> supplier, String label, CommandSourceStack src) {
        CompletableFuture.supplyAsync(supplier).thenAccept(list ->
                Minecraft.getInstance().execute(() -> {
                    if (list == null || list.isEmpty()) {
                        ok(src, label + "：没有结果");
                        return;
                    }
                    ok(src, label + "：" + list.size() + " 条，开始播放 " + list.get(0));
                    MusicEngine.get().setQueue(list, 0);
                    MusicEngine.get().playIndex(0);
                }));
    }
}
