package com.ziyete.jiuwei.client.compat;

/**
 * 统一的"退出到启动器"入口。
 * 各映射下的正常退出方法不同，按顺序找第一个存在的：Fabric(yarn)=scheduleStop，mojmap=stop。
 * 模组没法真重启进程，退出后由启动器再拉起才生效。
 */
public final class CompatQuit {

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("jiuwei-compat");

    private CompatQuit() {
    }

    public static void quitToLauncher() {
        CompatAutoOpen.markHandled();
        Object mc = net.minecraft.client.Minecraft.getInstance();
        for (String name : new String[]{"scheduleStop", "stop", "close"}) {
            try {
                mc.getClass().getMethod(name).invoke(mc);
                return;
            } catch (NoSuchMethodException ignored) {
                // 换下一个
            } catch (Throwable t) {
                LOG.warn("[兼容界面] 退出失败({}): {}", name, t.toString());
                return;
            }
        }
        LOG.warn("[兼容界面] 没有找到可用的退出方法，请手动退游戏");
    }
}