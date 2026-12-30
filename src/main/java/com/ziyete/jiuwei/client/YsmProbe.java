package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.io.File;
import java.nio.file.Files;

/**
 * 调试探针：游戏目录里放一个 {@code jiuwei_ysm_push.txt}，内容写模型 ID，
 * 客户端下一帧就执行一次上传（等价于手敲 {@code /jiuwei ysm push <模型ID>}），然后把文件删掉。
 * <p>
 * 为什么需要它：这个测试实例里键盘注入进不了 Minecraft（GLFW 只认真实按键），
 * 想验证"上传→auth 落盘→授权→reload"整条链路，只能靠文件触发。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class YsmProbe {

    private static final File FLAG = new File("jiuwei_ysm_push.txt");
    private static int cooldown = 0;

    private YsmProbe() {
    }

    @SubscribeEvent
    public static void onRender(RenderGuiEvent.Post event) {
        if (cooldown-- > 0) {
            return;
        }
        if (!FLAG.isFile()) {
            return;
        }
        cooldown = 60;
        String text;
        try {
            text = Files.readString(FLAG.toPath()).trim();
            Files.deleteIfExists(FLAG.toPath());
        } catch (Exception e) {
            return;
        }
        if (text.isEmpty()) {
            return;
        }
        String err = YsmUploader.push(text);
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.player.displayClientMessage(Component.literal(err != null
                    ? "[YSM探针] " + err
                    : "[YSM探针] 已提交 " + text), false);
        }
    }
}
