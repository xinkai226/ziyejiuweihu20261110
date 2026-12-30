package com.ziyete.jiuwei.client.chat;

import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 接管聊天显示层：
 *  - 收消息只做缓存，不拦包
 *  - 原版聊天 HUD（overlay id = "chat"）整体取消，换成左下角自绘面板
 *  - 原版 ChatScreen 打开时替换成 JiuweiChatScreen（输入/频道/音乐都在这里）
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class ChatEvents {

    private static final org.slf4j.Logger LOG = com.mojang.logging.LogUtils.getLogger();

    private ChatEvents() {}

    @SubscribeEvent
    public static void onChatReceived(ClientChatReceivedEvent event) {
        ChatStore.onChat(event);
    }

    /** 原版聊天栏不再自己画，避免和面板重叠 */
    @SubscribeEvent
    public static void onChatOverlay(RenderGuiOverlayEvent.Pre event) {
        // 面板关掉时把原版聊天还回去，别让人看不到聊天
        if (!com.ziyete.jiuwei.client.music.MusicConfig.get().panelEnabled) return;
        if (event.getOverlay() != null && "chat".equals(event.getOverlay().id().getPath())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onScreenOpening(ScreenEvent.Opening event) {
        // 回到主菜单（不管是保存退出、断线、还是被踢）：立刻停播，别让主菜单还响着
        if (event.getNewScreen() instanceof net.minecraft.client.gui.screens.TitleScreen) {
            com.ziyete.jiuwei.client.music.MusicEngine.get().stop();
        }
        if (!com.ziyete.jiuwei.client.music.MusicConfig.get().panelEnabled) return;
        if (event.getNewScreen() instanceof ChatScreen) {
            event.setNewScreen(new JiuweiChatScreen());
        }
    }

    @SubscribeEvent
    public static void onRenderPost(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof JiuweiChatScreen) return;
        ChatPanelHud.render(event.getGuiGraphics());
    }

    /** 退出世界 / 断线回主菜单：立刻停播，别让主菜单还响着电台 */
    @SubscribeEvent
    public static void onLoggingOut(net.minecraftforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) {
        com.ziyete.jiuwei.client.music.MusicEngine.get().stop();
    }

    /** 兜底：已经不在世界里却还在出声（任何退出路径），一律停掉 */
    @SubscribeEvent
    public static void onTickStopGuard(net.minecraftforge.event.TickEvent.ClientTickEvent event) {
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        com.ziyete.jiuwei.client.music.MusicEngine eng = com.ziyete.jiuwei.client.music.MusicEngine.get();
        if (mc.level == null && eng.isPlaying()) {
            eng.stop();
        }
    }

    // ---------------------------------------------------------------- 自测截图
    // 只有启动参数带 -Djiuwei.chatshot=true 才会走这里：
    // 进世界后依次截「常驻条 / 聊天页 / 音乐页 / 扫码层」，用来到实机上核对布局。
    private static final boolean SHOT = Boolean.getBoolean("jiuwei.chatshot");
    private static int shotTick;
    private static int shotStage;

    @SubscribeEvent
    public static void onClientTick(net.minecraftforge.event.TickEvent.ClientTickEvent event) {
        if (!SHOT || event.phase != net.minecraftforge.event.TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            // 已经退出世界：继续走 7 号阶段，抓一张主菜单截图并报告是否还在播
            if (shotStage == 7) {
                shotTick++;
                if (shotTick == 40) {
                    LOG.info("[chatshot] 主菜单 仍在播={}", com.ziyete.jiuwei.client.music.MusicEngine.get().isPlaying());
                    grab(mc, "7-menu");
                    shotStage = 8; shotTick = 0;
                }
            }
            return;
        }
        shotTick++;
        switch (shotStage) {
            case 0 -> {
                if (shotTick == 45) { grab(mc, "0-hud"); shotStage = 1; shotTick = 0; }
            }
            case 1 -> {
                if (shotTick == 1) {
                    ChatScreenState.musicPanelOpen(false);
                    mc.setScreen(new JiuweiChatScreen());
                } else if (shotTick == 25) { grab(mc, "1-chat"); shotStage = 2; shotTick = 0; }
            }
            case 2 -> {
                if (shotTick == 1) {
                    if (mc.screen instanceof JiuweiChatScreen s) s.openMusic();
                } else if (shotTick == 150) {
                    grab(mc, "2-music");
                    // 先验 HLS：直接播一个 m3u8（CNR-3 音乐之声），要能解出声音
                    try {
                        if (mc.screen instanceof JiuweiChatScreen s) s.playHlsTest();
                    } catch (Throwable t) {
                        LOG.warn("[chatshot] HLS 试播失败 {}", t.toString());
                    }
                    shotStage = 3; shotTick = 0;
                }
            }
            case 3 -> {
                // 等 18 秒让 HLS 把分片拉下来、缓冲起来，再截一张"HLS 在播"
                if (shotTick == 360) {
                    grab(mc, "3-hls");
                    // 再切回内置 MP3 台，验证常规电台链路没被影响
                    try {
                        if (mc.screen instanceof JiuweiChatScreen s) s.playFirst();
                    } catch (Throwable t) {
                        LOG.warn("[chatshot] MP3 试播失败 {}", t.toString());
                    }
                    shotStage = 33; shotTick = 0;
                }
            }
            case 33 -> {
                if (shotTick == 200) {
                    grab(mc, "3-play");
                    // 再验国内 qtfm 台：这类是玩家最常点的，以前被 mp3spi 卡到"播放失败"
                    try {
                        if (mc.screen instanceof JiuweiChatScreen s) s.playQtfmTest();
                    } catch (Throwable t) {
                        LOG.warn("[chatshot] qtfm 试播失败 {}", t.toString());
                    }
                    shotStage = 34; shotTick = 0;
                }
            }
            case 34 -> {
                if (shotTick == 260) { grab(mc, "4-mp3"); shotStage = 4; shotTick = 0; }
            }
            case 4 -> {
                if (shotTick == 1) {
                    if (mc.screen instanceof JiuweiChatScreen s) s.openQr();
                } else if (shotTick == 40) { grab(mc, "5-qr"); shotStage = 5; shotTick = 0; }
            }
            case 5 -> {
                if (shotTick == 40) { mc.setScreen(null); shotStage = 6; shotTick = 0; }
            }
            case 6 -> {
                // 切到主菜单界面（世界还在后台），验证"回主菜单即停播"
                if (shotTick == 20) {
                    LOG.info("[chatshot] 切主菜单前 仍在播={}", com.ziyete.jiuwei.client.music.MusicEngine.get().isPlaying());
                    mc.setScreen(new net.minecraft.client.gui.screens.TitleScreen());
                    shotStage = 7; shotTick = 0;
                }
            }
            case 7 -> {
                if (shotTick == 40) {
                    LOG.info("[chatshot] 主菜单 仍在播={}", com.ziyete.jiuwei.client.music.MusicEngine.get().isPlaying());
                    grab(mc, "7-menu");
                    shotStage = 8; shotTick = 0;
                }
            }
            default -> { }
        }
    }

    private static void grab(Minecraft mc, String tag) {
        LOG.info("[chatshot] 截图阶段 {}", tag);
        net.minecraft.client.Screenshot.grab(mc.gameDirectory, mc.getMainRenderTarget(), msg -> { });
    }
}
