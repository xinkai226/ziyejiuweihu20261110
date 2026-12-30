package com.ziyete.jiuwei.client.chat;

/** 频道选择这类纯客户端状态，不落盘也不同步服务端。 */
public class ChatScreenState {

    private static ChatStore.Channel channel = ChatStore.Channel.ALL;
    /** 音乐/设置子面板是否展开（交互态内部用） */
    private static boolean musicPanelOpen = false;

    public static ChatStore.Channel channel() { return channel; }

    public static void channel(ChatStore.Channel c) { channel = c == null ? ChatStore.Channel.ALL : c; }

    public static void toggleChannel() {
        channel = channel == ChatStore.Channel.ALL ? ChatStore.Channel.TEAM : ChatStore.Channel.ALL;
    }

    public static boolean musicPanelOpen() { return musicPanelOpen; }

    public static void musicPanelOpen(boolean b) { musicPanelOpen = b; }
}
