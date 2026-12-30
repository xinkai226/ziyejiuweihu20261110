package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.Config;
import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.language.I18n;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 0.6.87：屏幕左上角一行模组名。
 *
 * <p>文字不写死在代码里，走语言键 {@code hud.jiuwei.mod_name}：
 * <ul>
 *   <li>简体中文 → 链接伙伴</li>
 *   <li>英文 → Linked Companions</li>
 *   <li>其他语言没翻译时自动回退英文</li>
 * </ul>
 * 玩家在选项里换语言，这一行立刻跟着变，不需要重启。
 *
 * <p>风格沿用 Q/E HUD 那套紫金：深紫半透明底、顶边一条紫线、浅紫字带阴影，不抢画面。
 * 开关是 {@link Config#hudModName}。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class JiuweiNameHud {

    /** 左上角第一行；第二行留给「游玩天数：N」，两行不叠 */
    private static final int X = 4;
    private static final int Y = 4;

    private static final int BG = 0x600B0814;
    private static final int EDGE = 0x906D45A8;
    private static final int TEXT = 0xD8B79CE0;

    private JiuweiNameHud() {}

    @SubscribeEvent
    public static void onRender(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (!Config.hudModName || mc.player == null || mc.options.hideGui) {
            return;
        }
        // 开着任何界面时不画：会跟背包/面板标题挤在一起
        if (mc.screen != null) {
            return;
        }
        String name = I18n.get("hud.jiuwei.mod_name");
        if (name == null || name.isBlank()) {
            return;
        }
        Font font = mc.font;
        GuiGraphics g = event.getGuiGraphics();
        int w = font.width(name);
        g.fill(X - 3, Y - 3, X + w + 3, Y + 10, BG);
        g.fill(X - 3, Y - 3, X + w + 3, Y - 2, EDGE);
        g.drawString(font, name, X, Y, TEXT, true);
    }
}
