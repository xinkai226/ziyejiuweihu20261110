package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.Config;
import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.skill.SkillDefs;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 游戏内常驻的 Q/E 槽 HUD（纯客户端绘制，不发包）。
 *
 * <p>0.6.76：锚在屏幕右下两块空区。0.6.79 按玩家标注上移一档（离右 98、离下 74 GUI 像素），
 * 与效果/铭刻那一行同高。
 *
 * <p>0.6.79 两态：同一个位置、同一套紫金格子，原地换内容，不整块隐藏、也不画状态标题小字——
 * <ul>
 *   <li>未链接（战术装备）：画 Q/E 战术槽里的物品，带数量角标；</li>
 *   <li>已链接（伙伴技能）：画合体后 Q/E 实际会触发的那两个技能（Q 吟唱 / E 形态技能），
 *       图标与右下技能环同源，带冷却灰罩和读秒，不显示数量。</li>
 * </ul>
 *
 * <p>只读：HUD 不能点着装东西，换装备一律走背包里那个「战术装备」按钮开独立界面。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class TacticalHud {

    private static final int CELL = 20;
    private static final int GAP = 4;
    private static final int TOTAL_W = CELL * 2 + GAP;

    private TacticalHud() {}

    @SubscribeEvent
    public static void onRender(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (!ownsQeSlots(mc)) {
            return;
        }
        draw(event.getGuiGraphics(), mc);
    }

    /**
     * 0.6.85：这一刻 Q/E 那两格是不是由本类在画。
     *
     * <p>起因：{@link JiuweiSkillHud} 在合体态也画 Q/E 两格，两套坐标几乎重合（左边界差 3px、
     * 上边界差 1px），玩家看到的就是"格子套格子、右边还多一格重复的霜击"。
     * 现在改成"谁真的在画谁独占"：本类成立时，技能环那边让出两格、只留大技能圆槽。
     *
     * <p>返回 false 的场景（技能环那边会兜底照旧画）：
     * 战术 HUD 被配置关掉、槽数据还没同步下来、开着任何界面、隐藏 HUD、连杀模组占着输入。
     */
    public static boolean ownsQeSlots(Minecraft mc) {
        if (!Config.tacticalHud) {
            return false;
        }
        if (mc == null || mc.player == null || mc.level == null) {
            return false;
        }
        if (mc.screen != null || mc.options.hideGui) {
            return false;
        }
        if (!TacticalClientState.ready()) {
            return false;
        }
        // 连杀模组占着输入时两套 HUD 都停画，技能环那边也一样，保持一致
        return !com.ziyete.jiuwei.compat.KillstreakCompat.busyWithInput();
    }

    /** 左上角坐标（给拖动 / 点击命中判定共用） */
    public static int left(Minecraft mc) {
        return Math.max(2, mc.getWindow().getGuiScaledWidth() - Config.tacticalHudX - TOTAL_W);
    }

    public static int top(Minecraft mc) {
        return Math.max(2, mc.getWindow().getGuiScaledHeight() - Config.tacticalHudY - CELL);
    }

    private static void draw(GuiGraphics g, Minecraft mc) {
        int x = left(mc);
        int y = top(mc);
        // 0.6.80：两态判断改成客户端本地的合体态（和按键分流、右下技能环同一口径）。
        // 以前读的是服务端下发的那份 linked，而那份只在登录/重生/装备/触发时推，
        // 合体、解链那一刻不推 —— 结果合体了 HUD 还画着战术装备里的锤子（玩家截图就是这么复现的）。
        boolean linked = JiuweiClientState.isLinked()
                && JiuweiClientState.linkedKind() == JiuweiSkillHud.linkKindOf(SkillClientState.variant());

        // 底板（跟铭刻 HUD 一套紫金视觉，两态共用，只换格子内容）
        g.fill(x - 2, y - 2, x + TOTAL_W + 2, y + CELL + 2, 0xB00B0814);
        g.fill(x - 2, y - 2, x + TOTAL_W + 2, y - 1, 0xFF6D45A8);

        for (int i = 0; i < 2; i++) {
            int cx = x + i * (CELL + GAP);
            if (linked) {
                drawPartnerCell(g, mc, i, cx, y);
            } else {
                drawTacticalCell(g, mc, i, cx, y);
            }
        }
    }

    // ---------------------------------------------------------------- 未链接：战术装备

    private static void drawTacticalCell(GuiGraphics g, Minecraft mc, int which, int cx, int y) {
        boolean empty = TacticalClientState.isEmpty(which);

        if (empty) {
            drawEmptyCell(g, cx, y);
            keyTag(g, mc, which, cx, y, 0xFFB79CE0);
            return;
        }

        drawFrame(g, cx, y, 0xE0140C22);

        if (TacticalClientState.isSkill(which)) {
            // SSC 技能：画我们自己补的 16×16 技能图标（缺图才回落名字首字）
            String iconKey = com.ziyete.jiuwei.client.ui.SscSkillView.iconKey(TacticalClientState.skillId(which));
            boolean drew = false;
            try {
                ResourceLocation rl = new ResourceLocation(
                        "jiuwei", "textures/gui/ssc_skill/" + iconKey + ".png");
                g.blit(rl, cx + 2, y + 2, 0, 0, 16, 16, 16, 16);
                drew = true;
            } catch (Throwable ignored) {
                drew = false;
            }
            if (!drew) {
                String name = TacticalClientState.skillName(which);
                String head = name.isEmpty() ? "技" : name.substring(0, 1);
                g.drawString(mc.font, head, cx + 6, y + 4, 0xFFEADCF8, false);
            }
            keyTag(g, mc, which, cx, y, 0xFFE8D8FF);
            return;
        }

        ItemStack stack = TacticalClientState.stackOf(which);
        if (stack.isEmpty()) {
            // 槽引用的物品已经不在背包：画问号 + 红边，不凭空显示
            g.fill(cx, y, cx + CELL, y + CELL, 0xE02A0A14);
            g.drawString(mc.font, "?", cx + 7, y + 5, 0xFFFF7070, false);
            g.fill(cx, y + CELL - 1, cx + CELL, y + CELL, 0xFFFF4040);
            keyTag(g, mc, which, cx, y, 0xFFFF9C9C);
            return;
        }

        g.renderItem(stack, cx + 2, y + 2);
        g.renderItemDecorations(mc.font, stack, cx + 2, y + 2);
        // 数量角标：右下角小字（仅战术态，伙伴技能不显示数量）
        if (stack.getCount() > 1) {
            String n = String.valueOf(stack.getCount());
            int w = mc.font.width(n);
            g.drawString(mc.font, n, cx + CELL - w - 1, y + CELL - 8, 0xFFFFFFFF, true);
        }
        keyTag(g, mc, which, cx, y, 0xFFE8D8FF);
    }

    // ---------------------------------------------------------------- 已链接：伙伴技能

    private static void drawPartnerCell(GuiGraphics g, Minecraft mc, int slot, int cx, int y) {
        int variant = SkillClientState.variant();
        // 注意：吟唱的技能 id 就是 0，只有越界才会是 -1，不能拿 "<=0" 当空槽
        int skill = SkillClientState.equipped(slot);
        if (skill < 0 || !SkillClientState.hasData()) {
            drawEmptyCell(g, cx, y);
            keyTag(g, mc, slot, cx, y, 0xFFCFE4FF);
            return;
        }

        drawFrame(g, cx, y, 0xE0140C22);

        int cd = SkillClientState.cd(slot);
        int charges = SkillClientState.charges(slot);

        ResourceLocation icon = JiuweiSkillHud.iconOfSkill(variant, skill);
        GuiScale.blit(g, icon, cx + 2, y + 2, 16, 16, 0, 0, 32, 32, 32, 32);

        // 没储存：整格压暗，一眼看出不可用（和技能环一致）
        if (charges <= 0) {
            g.fill(cx + 2, y + 2, cx + 18, y + 18, 0x80101418);
        }

        // 冷却：从下往上盖，中间读秒
        int max = SkillDefs.skillRechargeTicks(variant, skill);
        if (cd > 0 && max > 0) {
            float k = Math.min(1.0F, cd / (float) max);
            int h = (int) (CELL * k);
            g.fill(cx + 1, y + CELL - h, cx + CELL - 1, y + CELL - 1, 0xAA000000);
            String sec = String.valueOf((cd + 19) / 20);
            int w = (int) (mc.font.width(sec) * 0.6F);
            small(g, mc, sec, cx + (CELL - w) / 2, y + CELL - 9, 0.6F, 0xFFFFE1A8);
        }

        keyTag(g, mc, slot, cx, y, 0xFFCFE4FF);
    }

    // ---------------------------------------------------------------- 画图小工具

    private static void drawFrame(GuiGraphics g, int cx, int y, int bg) {
        g.fill(cx, y, cx + CELL, y + CELL, bg);
        g.fill(cx, y, cx + CELL, y + 1, 0xFFA07BD8);
        g.fill(cx, y + CELL - 1, cx + CELL, y + CELL, 0x66A07BD8);
        g.fill(cx, y, cx + 1, y + CELL, 0xFF7A55B8);
        g.fill(cx + CELL - 1, y, cx + CELL, y + CELL, 0x667A55B8);
    }

    private static void drawEmptyCell(GuiGraphics g, int cx, int y) {
        g.fill(cx, y, cx + CELL, y + CELL, 0x55140C22);
        g.fill(cx, y, cx + CELL, y + 1, 0x557A55B8);
        g.fill(cx, y + CELL - 1, cx + CELL, y + CELL, 0x337A55B8);
        g.fill(cx, y, cx + 1, y + CELL, 0x557A55B8);
        g.fill(cx + CELL - 1, y, cx + CELL, y + CELL, 0x337A55B8);
    }

    /** 右上角 Q/E 角标 */
    private static void keyTag(GuiGraphics g, Minecraft mc, int which, int cx, int y, int color) {
        String k = which == 0 ? "Q" : "E";
        int w = (int) (mc.font.width(k) * 0.6F);
        small(g, mc, k, cx + CELL - w - 1, y + 1, 0.6F, color);
    }

    private static void small(GuiGraphics g, Minecraft mc, String s, int x, int y, float scale, int color) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0.0F);
        g.pose().scale(scale, scale, 1.0F);
        g.drawString(mc.font, s, 0, 0, color, true);
        g.pose().popPose();
    }
}
