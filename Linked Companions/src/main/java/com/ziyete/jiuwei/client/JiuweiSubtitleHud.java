package com.ziyete.jiuwei.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 字幕条：屏幕下方居中，显示「名字：台词」，带淡出。
 * 名字按角色分色：紫夜（紫）、冰九尾（深蓝）、玩家（浅蓝）；台词统一白色。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class JiuweiSubtitleHud {

    private static final int FOX_COLOR = 0xB36CFF;
    /** 冰九尾：浅蓝（比玩家色更冷更亮一点） */
    private static final int ICE_COLOR = 0x8FD4FF;
    private static final int PLAYER_COLOR = 0x8FDBFF;
    private static final int ANIMAL_COLOR = 0xD9BE86;
    private static final int TEXT_COLOR = 0xFFFFFF;
    private static final float SCALE = 1.0F;

    private JiuweiSubtitleHud() {}

    @SubscribeEvent
    public static void register(RegisterGuiOverlaysEvent event) {
        event.registerAboveAll("jiuwei_subtitle", JiuweiSubtitleHud::render);
    }

    private static void render(ForgeGui gui, GuiGraphics graphics, float partialTick, int width, int height) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || !JiuweiSubtitle.isVisible()) {
            return;
        }
        Font font = mc.font;
        int a = (int) (JiuweiSubtitle.alpha() * 255.0F);
        if (a <= 4) {
            return;
        }

        String name = JiuweiSubtitle.getSpeaker();
        String body = JiuweiSubtitle.getText();
        String head = name.isEmpty() ? "" : (name + "：");
        String full = head + body;

        // 底部中央这块要跟 actionbar（原版在 height-59 上下）和撤离提示（height-84）错开，
        // 三条以前挤在 57~78 这二十几像素里，字会叠成一团
        int y = height - 108;
        int x = (width - (int) (font.width(full) * SCALE)) / 2;

        int nameColor;
        switch (JiuweiSubtitle.getKind()) {
            case JiuweiSubtitle.KIND_ICE -> nameColor = ICE_COLOR;
            // 霜风狼跟冰九尾同一支蓝，冒号同色，正文仍是白色
            case JiuweiSubtitle.KIND_WOLF -> nameColor = ICE_COLOR;
            case JiuweiSubtitle.KIND_PLAYER -> nameColor = PLAYER_COLOR;
            case JiuweiSubtitle.KIND_ANIMAL -> nameColor = ANIMAL_COLOR;
            default -> nameColor = FOX_COLOR;
        }

        PoseStack pose = graphics.pose();
        pose.pushPose();
        pose.translate(x, y, 0.0F);
        pose.scale(SCALE, SCALE, 1.0F);

        if (!head.isEmpty()) {
            graphics.drawString(font, head, 0, 0, (a << 24) | nameColor, true);
        }
        graphics.drawString(font, body, font.width(head), 0, (a << 24) | TEXT_COLOR, true);

        pose.popPose();
    }
}
