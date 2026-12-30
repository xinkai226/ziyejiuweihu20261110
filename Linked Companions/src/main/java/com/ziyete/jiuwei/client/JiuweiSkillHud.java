package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.skill.SkillDefs;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 右下角技能栏（位置照用户标注的那块：快捷栏右侧上方）。
 *
 * 一排三个方槽（小技能 1/2/3 = 吟唱 / 形态技能 / 冰锥）+ 右侧一个圆（大技能）。
 * 冰九尾用青色，紫夜用紫色；冷却按百分比从下往上盖一层暗色并写剩余秒数；
 * 大技能画一圈环形能量（满 100 换一次储存），旁边写储存数。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class JiuweiSkillHud {

    private static final int SLOT = 26;
    private static final int GAP = 3;
    private static final int RADIUS = 24;

    private static final ResourceLocation ICON_CHANT =
            new ResourceLocation("jiuwei", "textures/gui/skill/chant.png");
    private static final ResourceLocation ICON_BLIZZARD =
            new ResourceLocation("jiuwei", "textures/gui/skill/blizzard.png");
    private static final ResourceLocation ICON_ICECONE =
            new ResourceLocation("jiuwei", "textures/gui/skill/icecone.png");
    private static final ResourceLocation ICON_BIGCONE =
            new ResourceLocation("jiuwei", "textures/gui/skill/bigcone.png");
    private static final ResourceLocation ICON_SHOCK =
            new ResourceLocation("jiuwei", "textures/gui/skill/shock.png");
    private static final ResourceLocation ICON_SMITE =
            new ResourceLocation("jiuwei", "textures/gui/skill/smite.png");
    // 0.6.19 霜风狼
    private static final ResourceLocation ICON_BLADE =
            new ResourceLocation("jiuwei", "textures/gui/skill/blade.png");
    private static final ResourceLocation ICON_TAILSMASH =
            new ResourceLocation("jiuwei", "textures/gui/skill/tailsmash.png");
    private static final ResourceLocation ICON_TORNADO =
            new ResourceLocation("jiuwei", "textures/gui/skill/icetornado.png");

    private JiuweiSkillHud() {}

    /** variant → 链接态种类（0 = 九尾形态，1 = 霜风狼形态），与服务端 sendLinkSync 的 kind 对齐 */
    public static int linkKindOf(int variant) {
        return variant == 2 ? 1 : 0;
    }

    /** 技能池条目 / 大技能 用哪张图 */
    /** 技能 → 图标贴图。0.6.79 起给 TacticalHud 的合体态 Q/E 格复用，改成 public */
    public static ResourceLocation iconOfSkill(int variant, int skill) {
        return switch (skill) {
            case SkillDefs.SKILL_CHANT -> ICON_CHANT;
            case SkillDefs.SKILL_BLIZZARD -> ICON_BLIZZARD;
            case SkillDefs.SKILL_BLIZZARD_AREA -> ICON_BLIZZARD;
            case SkillDefs.SKILL_ICECONE -> ICON_ICECONE;
            case SkillDefs.SKILL_SHOCK -> ICON_SHOCK;
            case SkillDefs.SKILL_THUNDERZONE -> ICON_SHOCK;
            case SkillDefs.SKILL_BLADE -> ICON_BLADE;
            case SkillDefs.SKILL_TAILSMASH -> ICON_TAILSMASH;
            default -> variant == 1 ? ICON_SMITE : (variant == 2 ? ICON_TORNADO : ICON_BIGCONE);
        };
    }

    @SubscribeEvent
    public static void register(RegisterGuiOverlaysEvent event) {
        event.registerAboveAll("jiuwei_skillbar", JiuweiSkillHud::render);
    }

    private static void render(ForgeGui gui, GuiGraphics g, float partialTick, int width, int height) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.player == null || mc.level == null) {
            return;
        }
        // 连杀模组占着输入时，技能条也停画（炮艇/遥控/平板视角用不着我们的技能条）
        if (com.ziyete.jiuwei.compat.KillstreakCompat.busyWithInput()) {
            return;
        }
        int variant = SkillClientState.variant();
        int ice = variant == 0 ? 0xFF5CC8FF : 0xFFB36CFF;
        int iceDeep = variant == 0 ? 0xFF1C4A66 : 0xFF4A2270;
        // 0.6.30：链接态一律以服务端推下来的真实链接标记为准。
        // 之前这里写成 isLinked() || variant == 2，等于"只要上场是霜风狼就永远算合体"，
        // 于是解链回到宠物态后 Q/E 图标照样画出来（玩家看到的就是"没隐藏 QE"）。
        boolean linked = JiuweiClientState.isLinked() && JiuweiClientState.linkedKind() == linkKindOf(variant);

        // 整组右对齐到快捷栏右边；往上抬 44px，避开 TACZ 右下角的枪械 / 弹药面板
        int cy = height - 82;
        int cxCircle = width - 26 - RADIUS;
        // 只装备两个小技能（吟唱 Q + 形态技能 E），冰锥那一格已退役
        int rowLeft = cxCircle - RADIUS - 10 - (SLOT * 2 + GAP);

        Font font = mc.font;
        // 0.6.85：战术 HUD 此刻真的在画那两格时，这边让位、只留大技能圆槽。
        // 起因是合体态两套 Q/E 格子画在同一坐标（左边界差 3px、上边界差 1px），叠成"格子套格子"。
        // 战术 HUD 被关掉 / 槽数据没同步 / 开着界面 时 ownsQeSlots() 为 false，这里照旧兜底画。
        boolean tacticalOwns = TacticalHud.ownsQeSlots(mc);
        // 非链接（没骑上九尾）：只留大技能圆槽，两个小技能直接不画
        if (linked && !tacticalOwns) {
            for (int slot = 0; slot < 2; slot++) {
                int x = rowLeft + slot * (SLOT + GAP);
                int y = cy - SLOT / 2;
                // 槽里装的什么，就画什么（面板里可以随时换）
                drawSlot(g, font, x, y, slot, variant, ice, iceDeep, true, false,
                        SkillClientState.equipped(slot));
            }
        }
        // 大技能圆槽：未链接也能放，所以始终按"可用"的样子画（亮边框），不跟着小技能一起压暗
        drawSlot(g, font, cxCircle - RADIUS, cy - RADIUS, SkillDefs.SLOT_ULT, variant,
                ice, iceDeep, true, true, -1);
    }

    private static void drawSlot(GuiGraphics g, Font font, int x, int y, int slot, int variant,
                                 int color, int colorDeep, boolean linked, boolean round, int skill) {
        int size = round ? RADIUS * 2 : SLOT;
        // 底
        if (round) {
            fillCircle(g, x + RADIUS, y + RADIUS, RADIUS, linked ? 0xCC101418 : 0x88101418);
            drawRing(g, x + RADIUS, y + RADIUS, RADIUS - 1, RADIUS, linked ? color : 0xFF3A4048);
        } else {
            g.fill(x, y, x + size, y + size, linked ? 0xCC101418 : 0x88101418);
            frame(g, x, y, size, size, linked ? color : 0xFF3A4048);
        }

        int charges = SkillClientState.charges(slot);
        int cd = SkillClientState.cd(slot);
        int energy = SkillClientState.energy(slot);
        boolean ready = charges > 0;

        // 名（两字以内）
        String name = round ? SkillDefs.ultName(variant) : SkillDefs.skillName(variant, skill);
        if (name.length() > 3) {
            name = name.substring(0, 3);
        }
        // 图标（32×32 贴图缩到槽内）
        ResourceLocation icon = iconOfSkill(variant, round ? -1 : skill);
        int iconSize = round ? 34 : 20;
        int ix = x + (size - iconSize) / 2;
        int iy = y + (round ? 4 : 2);
        GuiScale.blit(g, icon, ix, iy, iconSize, iconSize, 0, 0, 32, 32, 32, 32);
        if (!ready) {
            // 没储存：图标压暗，一眼看出不可用
            g.fill(ix, iy, ix + iconSize, iy + iconSize, 0x80101418);
        }
        if (!linked) {
            g.fill(ix, iy, ix + iconSize, iy + iconSize, 0x60000000);
        }

        float nameScale = round ? 0.72F : 0.6F;
        int nameW = (int) (font.width(name) * nameScale);
        // 名字放到槽下方，别压图标
        drawScaled(g, font, name, x + size / 2 - nameW / 2, y + size - 8,
                nameScale, ready ? 0xFFFFFFFF : 0xFF7A8088, true);

        // 大技能：环形能量
        if (round) {
            int pct = Math.min(100, Math.max(0, energy));
            // 常显暗色轨道：能量为 0 时也看得见这一圈，玩家知道"这里在充能"
            drawArc(g, x + RADIUS, y + RADIUS, RADIUS - 4, RADIUS - 1,
                    -90.0F, 270.0F, 0xFF2E353C, 2);
            if (pct > 0) {
                drawArc(g, x + RADIUS, y + RADIUS, RADIUS - 4, RADIUS - 1,
                        -90.0F, -90.0F + 360.0F * pct / 100.0F, color, 2);
            }
            String hot = SkillDefs.hotkey(slot);
            drawScaled(g, font, hot, x + size - 9, y + 2, 0.7F, 0xFFE8EDF2, true);
            // 大技能固定存 2 次：显示"当前/2"，满 2 就是能连放两发
            drawScaled(g, font, charges + "/2", x + 2, y + 2, 0.7F, color, true);
            // 百分比始终显示（放在圆槽上方，不压名字和图标），满 100% 时换金色提示可放
            String p = pct + "%";
            int pw = (int) (font.width(p) * 0.7F);
            drawScaled(g, font, p, x + size / 2 - pw / 2, y - 10, 0.7F,
                    pct >= 100 ? 0xFFFFD77A : 0xFFB8C2CC, true);
        } else {
            // 冷却遮罩（从下往上盖）
            int max = SkillDefs.skillRechargeTicks(variant, skill);
            if (cd > 0 && max > 0) {
                float k = Math.min(1.0F, cd / (float) max);
                int h = (int) (size * k);
                g.fill(x + 1, y + size - h, x + size - 1, y + size - 1, 0xAA000000);
                String sec = String.valueOf((cd + 19) / 20);
                drawScaled(g, font, sec, x + size / 2 - (int) (font.width(sec) * 0.7F) / 2,
                        y + size / 2 + 2, 0.7F, 0xFFFFE1A8, true);
            }
            // 储存数：能存 2 次的技能显示"当前/上限"，一眼看出是两次充能、可以连着放两次
            int maxCharges = SkillDefs.skillMaxCharges(variant, skill);
            if (maxCharges > 1) {
                drawScaled(g, font, charges + "/" + maxCharges, x + 1, y + 1, 0.6F, color, true);
            }
            drawScaled(g, font, SkillDefs.hotkey(slot), x + size - 7, y + 1, 0.6F, 0xFFE8EDF2, true);
        }
    }

    // ------------------------------------------------------------------ 画图小工具

    private static void frame(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y, x + 1, y + h, color);
        g.fill(x + w - 1, y, x + w, y + h, color);
    }

    private static void fillCircle(GuiGraphics g, int cx, int cy, int r, int color) {
        // 每两行合并成一块，填充次数直接砍半；边缘按较小的半宽走，不会多出锯齿
        for (int dy = -r; dy < r; dy += 2) {
            int h1 = (int) Math.sqrt(Math.max(0, r * r - dy * dy));
            int h2 = (int) Math.sqrt(Math.max(0, r * r - (dy + 1) * (dy + 1)));
            int half = Math.min(h1, h2);
            if (half <= 0) {
                continue;
            }
            g.fill(cx - half, cy + dy, cx + half, cy + dy + 2, color);
        }
    }

    private static void drawRing(GuiGraphics g, int cx, int cy, int rIn, int rOut, int color) {
        drawArc(g, cx, cy, rIn, rOut, -90.0F, 270.0F, color, 2);
    }

    /**
     * 圆弧：沿圆周每 stepDeg 打一块 thick×thick 的实心方块，靠方块本身的重叠连成线。
     * 原来这里用 Bresenham 逐像素画，一圈要几千上万次 fill，是 HUD 最主要的帧开销。
     */
    private static void drawArc(GuiGraphics g, int cx, int cy, int rIn, int rOut,
                                float fromDeg, float toDeg, int color, int stepDeg) {
        int thick = Math.max(1, rOut - rIn + 1);
        double mid = (rIn + rOut) / 2.0D + 0.5D;
        float step = Math.max(1.0F, stepDeg);
        float span = toDeg - fromDeg;
        if (span <= 0.0F) {
            return;
        }
        int segs = Math.max(1, (int) Math.ceil(span / step));
        int off = thick / 2;
        for (int i = 0; i <= segs; i++) {
            double rad = Math.toRadians(fromDeg + span * i / segs);
            int x = cx + (int) Math.round(Math.cos(rad) * mid);
            int y = cy + (int) Math.round(Math.sin(rad) * mid);
            g.fill(x - off, y - off, x - off + thick, y - off + thick, color);
        }
    }

    private static void drawScaled(GuiGraphics g, Font font, String text, int x, int y,
                                   float scale, int color, boolean shadow) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0.0F);
        g.pose().scale(scale, scale, 1.0F);
        g.drawString(font, text, 0, 0, color, shadow);
        g.pose().popPose();
    }
}
