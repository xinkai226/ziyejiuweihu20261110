package com.ziyete.jiuwei.network;

/**
 * 服务端→客户端"开个界面"的桥（Forge 版，与 Fabric 的 port.ClientBridge 同构）。
 *
 * <p>为什么要有它：网络层在专用服务器上也会被加载并注册，包 handler 里只要出现
 * {@code net.minecraft.client.*}（Screen 及其子类），Forge 的 RuntimeDistCleaner 就会抛
 * 「Attempted to load class net/minecraft/client/gui/screens/Screen for invalid dist DEDICATED_SERVER」，
 * 整台服务器起不来（网络包注册阶段就崩在 {@code JiuweiNetwork.register}）。
 * 所以网络层里只出现本接口，客户端自己在 setup 时把实现塞进来；服务端拿到 NONE，调用即无操作。
 */
public interface ClientUiBridge {

    void openStreakLoadout();

    void openSpawnChoice();

    void openForge(net.minecraft.core.BlockPos anvilPos);

    void openEggTalk(java.util.List<String> lines, int stage);

    void openShop(boolean eggRestock);

    void quickBookResult(String title, String target, String detail, boolean ok);

    /** YSM 临时模型被服务端撤下：客户端只在聊天栏提一句 */
    void ysmEvicted(String modelId);

    /** 服务端用的空实现：什么都不做 */
    ClientUiBridge NONE = new ClientUiBridge() {
        @Override
        public void openStreakLoadout() {
        }

        @Override
        public void openSpawnChoice() {
        }

        @Override
        public void openForge(net.minecraft.core.BlockPos anvilPos) {
        }

        @Override
        public void openEggTalk(java.util.List<String> lines, int stage) {
        }

        @Override
        public void openShop(boolean eggRestock) {
        }

        @Override
        public void quickBookResult(String title, String target, String detail, boolean ok) {
        }

        @Override
        public void ysmEvicted(String modelId) {
        }
    };

    final class Holder {
        private Holder() {
        }

        static volatile ClientUiBridge bridge = NONE;
    }

    static ClientUiBridge get() {
        return Holder.bridge;
    }

    /** 只在客户端初始化时调用一次 */
    static void install(ClientUiBridge impl) {
        Holder.bridge = impl == null ? NONE : impl;
    }
}
