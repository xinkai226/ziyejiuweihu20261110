package com.ziyete.jiuwei.client.ui;

import com.ziyete.jiuwei.network.JiuweiNetwork;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * 九尾蛋的"？？？"对话界面 —— 字幕式。
 *
 * 不铺大面板，台词一句一句从屏幕底部冒出来（像游戏字幕），
 * 底部只留一条输入框回「能 / 不能」「确认 / 不确认」。
 *
 * stage 0：输入 能 / 不能
 * stage 1：输入 确认 / 不确认
 * stage 2：只读，点「关闭」收场
 */
public class JiuweiEggTalkScreen extends Screen {

    private static final int PURPLE = 0xFFC08BFF;
    private static final int PLAYER_BLUE = 0xFF8FC8FF;
    /** 每句字幕之间的间隔（tick） */
    private static final int LINE_TICKS = 12;

    private final List<String> lines;
    private final int stage;

    private EditBox box;
    private int revealTicks;

    public JiuweiEggTalkScreen(List<String> lines, int stage) {
        super(Component.literal("九尾蛋"));
        this.lines = lines;
        this.stage = stage;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        super.init();
        this.revealTicks = 0;
        int barY = this.height - 44;
        int barW = 260;
        int x = (this.width - barW) / 2;
        if (this.stage >= 2) {
            this.box = null;
            addRenderableWidget(Button.builder(Component.literal("关闭"), b -> this.minecraft.setScreen(null))
                    .bounds(x + barW - 60, barY, 60, 18).build());
            return;
        }
        this.box = new EditBox(this.font, x, barY, barW - 64, 18,
                Component.literal(stage == 0 ? "能 / 不能" : "确认 / 不确认"));
        this.box.setMaxLength(32);
        addRenderableWidget(this.box);
        addRenderableWidget(Button.builder(Component.literal("发送"), b -> submit())
                .bounds(x + barW - 58, barY, 58, 18).build());
        this.setInitialFocus(this.box);
    }

    @Override
    public void tick() {
        super.tick();
        this.revealTicks++;
    }

    private int shownLines() {
        if (this.stage >= 2) {
            return this.lines.size();
        }
        return Math.min(this.lines.size(), 1 + this.revealTicks / LINE_TICKS);
    }

    private void submit() {
        if (this.box == null) {
            return;
        }
        String text = this.box.getValue().trim();
        if (text.isEmpty()) {
            return;
        }
        JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.EggTalkReplyPacket(text));
        this.box.setValue("");
        // 回复之后下一句立刻冒出来，不用再等节奏
        this.revealTicks = this.lines.size() * LINE_TICKS;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (this.box != null && this.box.isFocused() && (keyCode == 257 || keyCode == 335)) {
            submit();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        int n = shownLines();
        int lastY = this.height - 84;

        // 字幕：从下往上摞，最后一句贴着输入条上方
        for (int i = n - 1, row = 0; i >= 0; i--, row++) {
            String line = this.lines.get(i);
            boolean fromPlayer = this.minecraft.player != null
                    && line.startsWith(this.minecraft.player.getName().getString() + "：");
            int color = fromPlayer ? PLAYER_BLUE : PURPLE;
            int textW = this.font.width(line);
            int y = lastY - row * 14;
            int padX = 6;
            int bx = (this.width - textW) / 2 - padX;
            // 半透明黑底条，字幕式读起来才不糊在地形上
            g.fill(bx, y - 3, bx + textW + padX * 2, y + 10, 0xB0000000);
            g.drawString(this.font, line, (this.width - textW) / 2, y, color, false);
        }

        if (this.box != null) {
            int barY = this.height - 44;
            g.fill(0, barY - 16, this.width, this.height, 0x70000000);
            String tip = stage == 0 ? "回车发送 · 能 / 不能" : "回车发送 · 确认 / 不确认";
            g.drawString(this.font, tip, (this.width - this.font.width(tip)) / 2, barY - 13,
                    0xFF9C8FB8, false);
        } else {
            g.fill(0, this.height - 60, this.width, this.height, 0x70000000);
            String tip = "对话结束 · 点「关闭」";
            g.drawString(this.font, tip, (this.width - this.font.width(tip)) / 2, this.height - 44,
                    0xFF9C8FB8, false);
        }

        super.render(g, mouseX, mouseY, partialTick);
    }
}
