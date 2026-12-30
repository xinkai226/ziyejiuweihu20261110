package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 准星对准自己的九尾 / 倒地的队友时，在准星下方浮一条半透明小提示（不刷聊天栏）。
 * 每 5 tick 才算一次，避免每帧遍历实体。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class JiuweiAimHint {

    /** 自己涨的计数器：不能用 player.tickCount —— 换维度/重生后客户端会换一个新的
     *  LocalPlayer，tickCount 从 0 重新开始，缓存里还记着旧的大值，差值成负数，
     *  结果就是"每 5 tick 重算"再也不触发，准星提示从此永远不出现。 */
    private static int hintTick;
    private static boolean aiming;
    private static boolean panelReady;
    private static boolean aimingDowned;
    private static boolean aimingAnvil;
    private static boolean gunInHand;

    private JiuweiAimHint() {}

    @SubscribeEvent
    public static void register(RegisterGuiOverlaysEvent event) {
        event.registerAbove(VanillaGuiOverlay.HOTBAR.id(), "jiuwei_aim_hint",
                (gui, g, partialTick, width, height) -> render(g, width, height));
    }

    private static void render(GuiGraphics g, int width, int height) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.options.hideGui || mc.screen != null) {
            return;
        }
        hintTick++;
        if (hintTick % 5 == 0) {
            // 准星对着自己的伙伴：九尾 / 霜风狼（0.6.31 补狼，之前只认九尾 →
            // 对准霜风狼不弹提示、也不出长按进度条）
            aiming = JiuweiKeyHandler.aimedFox() != null || JiuweiKeyHandler.aimedWolf() != null;
            panelReady = aiming || JiuweiClientState.isLinked();
            aimingDowned = !aiming && JiuweiKeyHandler.aimedDownedPlayer() != null;
            // 准星指着铁砧：持 TACZ 枪时右键会被枪吃掉，提示改成 F + 右键
            aimingAnvil = false;
            gunInHand = com.ziyete.jiuwei.item.TaczLink.gunIdOf(mc.player.getMainHandItem()) != null
                    || com.ziyete.jiuwei.item.TaczLink.gunIdOf(mc.player.getOffhandItem()) != null;
            if (!aiming && !aimingDowned && mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult) {
                net.minecraft.world.phys.BlockHitResult hitResult =
                        (net.minecraft.world.phys.BlockHitResult) mc.hitResult;
                net.minecraft.world.level.block.state.BlockState st = mc.level.getBlockState(hitResult.getBlockPos());
                // 只认九尾铁砧（jiuwei:jiuwei_anvil），原版铁砧不管
                aimingAnvil = st.is(com.ziyete.jiuwei.JiuweiMod.JIUWEI_ANVIL.get());
            }
        }
        // 自救读条（按 X 后 5 秒，蓝色）——和准星提示无关，倒地按了 X 就画
        float self = JiuweiClientState.selfRescueProgress();
        if (self > 0.0F) {
            int selfBarW = 96;
            int selfBarX = width / 2 - selfBarW / 2;
            int selfBarY = height / 2 + 46;
            g.fill(selfBarX - 1, selfBarY - 1, selfBarX + selfBarW + 1, selfBarY + 5, 0x8C0B0A14);
            g.fill(selfBarX, selfBarY, selfBarX + (int) (selfBarW * self), selfBarY + 4, 0xFF4FA3FF);
            Component selfLabel = Component.literal("自救中… " + (int) (self * 100) + "%");
            g.drawString(mc.font, selfLabel, width / 2 - mc.font.width(selfLabel) / 2, selfBarY + 9, 0xFFCFE8FF, false);
        }
        Component line1;        int accent;
        if (aimingDowned) {
            // 和九尾一样的手感：准星对着人 + 3 格内才能救
            if (JiuweiKeyHandler.isRescueHolding()) {
                line1 = Component.literal("救援中… 按住 F 别松开");
                accent = 0x80FF5A4A;
            } else {
                line1 = Component.literal("长按 F 救援队友（3 格内）");
                accent = 0x80FF9E3D;
            }
        } else if (panelReady) {
            if (JiuweiKeyHandler.isPanelHolding()) {
                line1 = Component.literal("松手就取消 · 读完条开伙伴面板");
                accent = 0x80A46BFF;
            } else if (aiming) {
                line1 = Component.literal("准星瞄准 4 格内：长按 F 打开面板 · 单击 F 补给");
                accent = 0x80A46BFF;
            } else {
                // 已链接（自己就是九尾/霜风狼，本体隐身拴在脚边）：不用对不准的准星，直接长按开
                line1 = Component.literal(JiuweiClientState.isWolfForm()
                        ? "长按 F 打开霜风狼面板 · 单击 F 补给"
                        : "长按 F 打开九尾面板 · 单击 F 补给");
                accent = 0x80A46BFF;
            }
        } else if (aimingAnvil) {
            if (gunInHand) {
                line1 = Component.literal("九尾铁砧 · 按住 F + 右键 开锻造台（持枪时右键被枪占着）");
            } else {
                line1 = Component.literal("九尾铁砧 · 右键 开九尾锻造台（锻造页里可开原版铁砧界面）");
            }
            accent = 0x80FFD35A;
        } else {
            return;
        }
        int w = mc.font.width(line1);
        int x = width / 2 - w / 2;
        int y = height / 2 + 26;
        g.fill(x - 6, y - 4, x + w + 6, y + mc.font.lineHeight + 3, 0x8C0B0A14);
        g.fill(x - 6, y - 4, x + w + 6, y - 3, accent);
        g.drawString(mc.font, line1, x, y, 0xFFE7DCFF, false);

        // 长按 F 的读条（准星对着九尾、或已链接合体，按住没松时出现）
        if (panelReady && JiuweiKeyHandler.isPanelHolding()) {
            float progress = JiuweiKeyHandler.panelProgress();
            int barW = 96;
            int barX = width / 2 - barW / 2;
            int barY = y + mc.font.lineHeight + 7;
            g.fill(barX - 1, barY - 1, barX + barW + 1, barY + 5, 0x8C0B0A14);
            g.fill(barX, barY, barX + (int) (barW * progress), barY + 4, 0xFFA46BFF);
        }

    }

    /** 备用：别的界面要判断"是不是正对着九尾" */
    public static boolean isAimingFox() {
        return aiming;
    }

    /** 只为让编译器保留引用（九尾名字后续要显示时用） */
    static String foxName(JiuweiFoxEntity fox) {
        return fox.getDisplayName().getString();
    }
}
