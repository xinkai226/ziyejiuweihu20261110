package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.Config;
import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.client.chat.ChatPanelHud;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffectUtil;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 右下角状态格：把「原版药水效果 + 九尾自己的冷冻值 / 辐射防护 / 辐射侵蚀」压成正方形格子网格。
 *
 * <p>一格 {@link #CELL}×{@link #CELL}（内侧 18×18 原版图标），一行最多 6 个，HUD 最多 6 行（36 格），
 * 再多的折成右下角 {@code +N}；完整明细进背包页看。
 *
 * <p>本类同时兼任「背包界面也要画」的调度：屏幕是容器界面时转给
 * {@link InventoryEffectsScope#drawInScreen} 贴着背包面板右缘画同一套格子。
 * 挂在 RenderGuiEvent.Post（所有 GUI 层之后），所以压在别的模组（含旅行地图）的效果显示之上。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class BuffStripHud {

    public static final int CELL = 20;
    public static final int ICON = 18;
    public static final int COLS = 6;
    public static final int MAX_ROWS = 6;

    private BuffStripHud() {}

    /** 调试探针：存在该文件时自动打开背包界面（用完删除即可），仅用于截图验收 */
    private static boolean openInvProbe() {
        return new java.io.File("D:/min/hHySElw8_Release 2.8.3/.minecraft/jiuwei_open_inventory.flag").exists();
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui) {
            return;
        }
        if (mc.screen == null && openInvProbe()) {
            mc.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
        }
        if (!Config.marksHud || JiuweiClientState.isDowned()) {
            return;
        }
        GuiGraphics g = event.getGuiGraphics();
        if (mc.screen instanceof AbstractContainerScreen<?> acs) {
            InventoryEffectsScope.drawInScreen(g, mc, acs);
            return;
        }
        if (mc.screen != null) {
            return;
        }
        render(g, mc);
    }

    /** HUD 上的正方形格子网格（Forge / Fabric 共用同一套排版） */
    public static void render(GuiGraphics g, Minecraft mc) {
        int width = mc.getWindow().getGuiScaledWidth();
        int height = mc.getWindow().getGuiScaledHeight();
        if (width < 220 || height < 120) {
            return;
        }
        List<Row> rows = collect(mc);
        if (rows.isEmpty()) {
            MarksHud.renderInto(g, mc, width - 8, height - 24);
            return;
        }

        int cols = Math.max(1, Math.min(COLS, (width - 12) / CELL));
        int perRow = Math.max(1, Math.min(cols, rows.size()));   // 只有几个效果时底板跟着收窄

        // 横向跟旅行地图走（它把效果栏拖到哪，我们就在哪一列）；纵向一律贴快捷栏上沿往上，
        // 不许压聊天 / 音乐面板 —— 这里保持上一版已经确认好的位置，不再改。
        int right = width - 8;
        JmHudProbe.Config cfg = JmHudProbe.read(mc);
        if (cfg != null) {
            right += (int) cfg.effectTranslateX;
        }
        right = Math.max(perRow * CELL + 2, Math.min(width - 2, right));

        int hotbarTop = height - 22;
        int rowsAll = (rows.size() + perRow - 1) / perRow;
        int shownRows = Math.min(rowsAll, MAX_ROWS);
        int gw = perRow * CELL;
        int gh = shownRows * CELL;
        int left = right - gw;

        int startY = Math.max(2, hotbarTop - 2 - gh);
        // 不许压到聊天 / 音乐面板（它被摆到右下时就是这块）
        startY = avoidChat(mc, left, startY, gw, gh, hotbarTop, height);

        g.fill(left - 1, startY - 1, left + gw + 1, startY + gh + 1, 0xF00A0614);
        g.fill(left - 1, startY - 1, left + gw + 1, startY, 0xFF6D45A8);
        g.fill(left - 1, startY + gh, left + gw + 1, startY + gh + 1, 0xFF3A2560);

        int shownCells = Math.min(rows.size(), shownRows * perRow);
        for (int i = 0; i < shownCells; i++) {
            int cx = left + (i % perRow) * CELL;
            int cy = startY + (i / perRow) * CELL;
            drawCell(g, mc, rows.get(i), cx, cy);
        }
        if (rows.size() > shownCells) {
            drawOverflow(g, mc, right, startY + gh, rows.size() - shownCells);
        }

        // 铭刻行：贴在网格正上方（上方空间不够就往下贴着网格底边）
        int mh = MarksHud.rowHeight(mc);
        if (mh > 0) {
            int aboveBottom = startY - 3;
            if (aboveBottom - mh >= 2) {
                MarksHud.renderInto(g, mc, right, aboveBottom);
            } else {
                MarksHud.renderInto(g, mc, right, Math.min(height - 2, startY + gh + 3 + mh));
            }
        }
    }

    /** 与聊天 / 音乐面板相交时往下躲，躲不开再往左挪一个格宽 */
    private static int avoidChat(Minecraft mc, int left, int y, int w, int h, int hotbarTop, int height) {
        if (!ChatPanelHud.visible()) {
            return y;
        }
        int[] cb = ChatPanelHud.bounds(mc);
        if (!overlaps(left, y, w, h, cb)) {
            return y;
        }
        int fallback = Math.max(2, hotbarTop - 2 - h);
        if (!overlaps(left, fallback, w, h, cb)) {
            return fallback;
        }
        int lower = Math.min(height - h - 2, Math.max(fallback, cb[1] + cb[3] + 2));
        if (lower >= 2 && !overlaps(left, lower, w, h, cb)) {
            return lower;
        }
        return fallback;
    }

    private static boolean overlaps(int x, int y, int w, int h, int[] r) {
        return x < r[0] + r[2] && x + w > r[0] && y < r[1] + r[3] && y + h > r[1];
    }

    /** 一格：暗底 + 亮紫描边 + 18×18 原版图标 */
    static void drawCell(GuiGraphics g, Minecraft mc, Row row, int x, int y) {
        g.fill(x, y, x + CELL, y + CELL, 0xB00B0814);
        g.fill(x, y, x + CELL, y + 1, 0xFF6D45A8);
        g.fill(x, y + CELL - 1, x + CELL, y + CELL, 0x663A2560);
        g.fill(x, y, x + 1, y + CELL, 0x663A2560);
        g.fill(x + CELL - 1, y, x + CELL, y + CELL, 0x663A2560);

        if (row.mark >= 0) {
            MarksHud.drawIcon(g, row.mark, x + 2, y + 2, 16);
            return;
        }
        if (row.effect != null) {
            MobEffectInstance inst = row.effect;
            ResourceLocation id = BuiltInRegistries.MOB_EFFECT.getKey(inst.getEffect());
            if (id != null) {
                ResourceLocation tex = new ResourceLocation(id.getNamespace(),
                        "textures/mob_effect/" + id.getPath() + ".png");
                g.blit(tex, x + 1, y + 1, 0, 0, ICON, ICON, ICON, ICON);
            }
            return;
        }
        int ix = x + 4;
        int iy = y + 4;
        switch (row.kind) {
            case FROST -> drawSnow(g, ix, iy);
            case SHIELD -> drawFoil(g, ix, iy);
            case ERODE -> drawWarn(g, ix, iy);
            case I_FROST -> drawNoFreeze(g, ix, iy);
            case B_SNOW -> drawFloat(g, ix, iy);
            case S_SNOW -> drawSnowSpeed(g, ix, iy);
            case SLIDE -> drawSlide(g, ix, iy);
            case FLY -> drawWings(g, ix, iy);
            case I_THUNDER -> drawNoThunder(g, ix, iy);
            case AURA -> drawAura(g, ix, iy);
            case FISH -> drawFish(g, ix, iy);
            case W_FROST -> drawNoFreeze(g, ix, iy);
            case W_WALK -> drawSnow(g, ix, iy);
            case W_RUN -> drawSnowSpeed(g, ix, iy);
            case W_PACK -> drawPack(g, ix, iy);
            default -> {
            }
        }
        // 霜狼群：数量画在格子右下角的小标（和铭刻等级小标同一套画法）
        if (row.kind == Kind.W_PACK && row.value > 0) {
            String n = String.valueOf(row.value);
            int tw = (int) Math.ceil(mc.font.width(n) * 0.5F);
            g.pose().pushPose();
            g.pose().translate(x + CELL - tw - 2, y + CELL - 7, 0);
            g.pose().scale(0.5F, 0.5F, 1.0F);
            g.drawString(mc.font, n, 0, 0, 0xFF9FE8FF, false);
            g.pose().popPose();
        }
    }

    /** 霜狼群图标：一个狼爪印（掌 + 三趾） */
    private static void drawPack(GuiGraphics g, int x, int y) {
        int c = 0xFFB9E9FF;
        int dark = 0xFF6FA8C4;
        // 掌
        g.fill(x + 3, y + 5, x + 9, y + 12, c);
        g.fill(x + 4, y + 11, x + 8, y + 12, dark);
        // 三趾
        g.fill(x + 2, y + 2, x + 4, y + 5, c);
        g.fill(x + 5, y + 1, x + 7, y + 4, c);
        g.fill(x + 8, y + 2, x + 10, y + 5, c);
    }

    static void drawOverflow(GuiGraphics g, Minecraft mc, int right, int bottom, int n) {
        String tag = "+" + n;
        int tw = (int) Math.ceil(mc.font.width(tag) * 0.5F) + 3;
        int bx = right - tw - 2;
        int by = bottom - 9;
        g.fill(bx, by, bx + tw, by + 8, 0xFF120A20);
        g.pose().pushPose();
        g.pose().translate(bx + 1, by + 1, 0);
        g.pose().scale(0.5F, 0.5F, 1.0F);
        g.drawString(mc.font, tag, 0, 0, 0xFFFFD98A, false);
        g.pose().popPose();
    }

    private static final int ROMAN_MAX = 5;

    enum Kind {
        /** 冷冻值（暴风雪域） */
        FROST,
        /** 辐射防护池 */
        SHIELD,
        /** 辐射侵蚀 */
        ERODE,
        /** 冰形态：免疫冰冻 */
        I_FROST,
        /** 冰形态：细雪浮游 */
        B_SNOW,
        /** 冰形态：雪地/冰面加速 */
        S_SNOW,
        /** 冰形态：滑铲加成（非链接） */
        SLIDE,
        /** 冰形态：链接飞行 */
        FLY,
        /** 紫夜：免疫雷伤 */
        I_THUNDER,
        /** 紫夜：麻痹光环（链接） */
        AURA,
        /** 紫夜：钓鱼加速（非链接） */
        FISH,
        /** 霜风狼：免疫冰冻（常驻） */
        W_FROST,
        /** 霜风狼：冰霜行者（水面结霜冰、不陷细雪） */
        W_WALK,
        /** 霜风狼：疾跑加成（value = 宠物态 25 / 合体态 30） */
        W_RUN,
        /** 霜风狼：霜狼群（value = 当前吸到几只，格子上画数量小标） */
        W_PACK;

        /** 形态被动（右侧不是百分比，而是「常驻 / 生效中」） */
        boolean passive() {
            return this != FROST && this != SHIELD && this != ERODE;
        }
    }

    public static final class Row {
        final MobEffectInstance effect;
        final Kind kind;
        final int value;
        /** 铭刻图集索引（0..12），-1 表示不是铭刻 */
        final int mark;

        Row(MobEffectInstance effect, Kind kind, int value) {
            this(effect, kind, value, -1);
        }

        Row(MobEffectInstance effect, Kind kind, int value, int mark) {
            this.effect = effect;
            this.kind = kind;
            this.value = value;
            this.mark = mark;
        }
    }

    /** 模组状态行（背包详情栏没激活时也要列出来，用 0 表示未激活） */
    static Row modRow(Kind kind, int value) {
        return new Row(null, kind, value);
    }

    /** 铭刻行：图标取自 marks.png 图集，右侧显示等级 */
    static Row markRow(int idx) {
        return new Row(null, null, 0, idx);
    }

    /** 效果名字（背包详情栏用） */
    static String label(Row row) {
        if (row.mark >= 0) {
            return Component.translatable(row.mark < MarksHud.KEYS.length
                    ? MarksHud.KEYS[row.mark] : "jiuwei.buff.mark").getString();
        }
        if (row.effect != null) {
            return row.effect.getEffect().getDisplayName().getString();
        }
        return Component.translatable("jiuwei.buff." + row.kind.name().toLowerCase(java.util.Locale.ROOT)).getString();
    }

    /** 剩余时间 / 数值（背包详情栏用） */
    static String amount(Row row) {
        if (row.mark >= 0) {
            return "Lv" + MarksHud.levelOf(row.mark);
        }
        if (row.effect != null) {
            return MobEffectUtil.formatDuration(row.effect, 1.0F).getString();
        }
        if (row.kind == Kind.W_RUN) {
            return "+" + row.value + "%";
        }
        if (row.kind == Kind.W_PACK) {
            return "×" + row.value;
        }
        if (row.kind != null && row.kind.passive()) {
            return Component.translatable(row.value == 2 ? "jiuwei.buff.active" : "jiuwei.buff.always").getString();
        }
        return row.value > 0 ? row.value + "%" : "";
    }

    /** HUD 只列有时限/当前打起来的状态，常驻被动放背包详情栏 */
    static List<Row> collect(Minecraft mc) {
        return collect(mc, false);
    }

    static List<Row> collect(Minecraft mc, boolean withPassives) {
        List<Row> rows = new ArrayList<>();
        List<MobEffectInstance> effects = new ArrayList<>(mc.player.getActiveEffects());
        effects.sort(Comparator
                .comparing((MobEffectInstance e) -> !e.getEffect().isBeneficial())
                .thenComparing(e -> e.getEffect().getDisplayName().getString()));
        for (MobEffectInstance e : effects) {
            rows.add(new Row(e, null, 0));
        }
        int frost = AreaZoneClient.frost();
        if (frost > 0) {
            rows.add(new Row(null, Kind.FROST, frost));
        }
        if (RadiationHud.active() && RadiationHud.shield() > 0) {
            rows.add(new Row(null, Kind.SHIELD, RadiationHud.shield()));
        }
        if (RadiationHud.active() && RadiationHud.inZone()) {
            rows.add(new Row(null, Kind.ERODE, 0));
        }
        // 形态被动：九尾在场时按形态列（常驻=1，此刻生效=2）；霜风狼（variant 2）列狼自己的被动
        // 0.6.50：狼走散/倒下时 state=0，但只要上场伙伴仍是霜风狼（variant 2）被动条目就照列，
        //         不能因为头像那格不画了就把整段被动一起吞掉
        if (withPassives && (JiuweiClientState.getFoxHudState() > 0
                || JiuweiClientState.getFoxHudVariant() >= 2)) {
            int hudVariant = JiuweiClientState.getFoxHudVariant();
            if (hudVariant >= 2) {
                // 霜风狼：免疫冰冻 / 冰霜行者 / 疾跑加成（宠物态 +25%，合体 +30%）/ 霜狼群 ×N
                rows.add(new Row(null, Kind.W_FROST, 1));
                rows.add(new Row(null, Kind.W_WALK, 1));
                rows.add(new Row(null, Kind.W_RUN, JiuweiClientState.isLinked() ? 30 : 25));
                int pack = JiuweiClientState.wolfPackCount();
                if (pack > 0) {
                    rows.add(new Row(null, Kind.W_PACK, pack));
                }
            } else if (hudVariant == 1) {
                rows.add(new Row(null, Kind.I_THUNDER, 1));
                rows.add(new Row(null, JiuweiClientState.isLinked() ? Kind.AURA : Kind.FISH, 2));
            } else {
                rows.add(new Row(null, Kind.I_FROST, 1));
                rows.add(new Row(null, Kind.B_SNOW, 1));
                if (onSnowOrIce(mc)) {
                    rows.add(new Row(null, Kind.S_SNOW, 2));
                }
                rows.add(new Row(null, JiuweiClientState.isLinked() ? Kind.FLY : Kind.SLIDE, 2));
            }
        }
        return rows;
    }

    /** 脚下是不是雪 / 冰（雪地加速的判断条件） */
    private static boolean onSnowOrIce(Minecraft mc) {
        if (mc.player == null) {
            return false;
        }
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(mc.player.getBlockStateOn().getBlock());
        String path = id == null ? "" : id.getPath();
        return path.contains("snow") || path.contains("ice");
    }

    private static void drawSnow(GuiGraphics g, int x, int y) {
        int c = 0xFFBFE9FF;
        for (int i = 0; i < 12; i++) {
            int dy = (int) Math.round(i * 0.75);
            if (dy < 12) {
                g.fill(x + i, y + dy, x + i + 1, y + dy + 1, c);
                g.fill(x + i, y + 11 - dy, x + i + 1, y + 11 - dy + 1, c);
            }
        }
        g.fill(x + 5, y, x + 7, y + 12, c);
    }

    private static void drawFoil(GuiGraphics g, int x, int y) {
        int c = 0xFFB47BFF;
        g.fill(x + 5, y + 5, x + 7, y + 7, c);
        g.fill(x + 5, y, x + 7, y + 2, c);
        g.fill(x + 1, y + 6, x + 4, y + 7, c);
        g.fill(x + 8, y + 6, x + 11, y + 7, c);
        g.fill(x + 2, y + 9, x + 5, y + 11, c);
        g.fill(x + 7, y + 9, x + 10, y + 11, c);
        g.fill(x, y + 5, x + 12, y + 6, c);
        g.fill(x + 5, y + 11, x + 7, y + 12, c);
    }

    private static void drawWarn(GuiGraphics g, int x, int y) {
        g.fill(x + 5, y + 1, x + 7, y + 2, 0xFFFF5A5A);
        g.fill(x + 4, y + 2, x + 8, y + 3, 0xFFFF5A5A);
        g.fill(x + 2, y + 3, x + 10, y + 11, 0xFF3A0A10);
        g.fill(x + 3, y + 11, x + 9, y + 12, 0xFFFF5A5A);
        g.fill(x + 5, y + 4, x + 7, y + 8, 0xFFFF5A5A);
        g.fill(x + 5, y + 9, x + 7, y + 10, 0xFFFF5A5A);
    }

    // ---- 形态被动图标（12×12，全部用代码点阵画，不依赖贴图） ----

    /** 免疫冰冻：雪花 + 红斜杠 */
    private static void drawNoFreeze(GuiGraphics g, int x, int y) {
        int c = 0xFFBFE9FF;
        g.fill(x + 5, y, x + 7, y + 12, c);
        g.fill(x, y + 5, x + 12, y + 7, c);
        g.fill(x + 2, y + 2, x + 4, y + 4, c);
        g.fill(x + 2, y + 8, x + 4, y + 10, c);
        g.fill(x + 8, y + 2, x + 10, y + 4, c);
        g.fill(x + 8, y + 8, x + 10, y + 10, c);
        for (int i = 0; i < 10; i++) {
            g.fill(x + i + 1, y + 9 - i, x + i + 3, y + 11 - i, 0xFFFF4A4A);
        }
    }

    /** 细雪浮游：三个上浮箭头 + 雪面 */
    private static void drawFloat(GuiGraphics g, int x, int y) {
        int c = 0xFFBFE9FF;
        g.fill(x, y + 10, x + 12, y + 11, c);
        for (int bx : new int[]{2, 5, 8}) {
            g.fill(x + bx, y + 4, x + bx + 2, y + 9, c);
            g.fill(x + bx - 1, y + 4, x + bx + 3, y + 5, c);
        }
    }

    /** 雪地加速：雪点 + 右向箭头 */
    private static void drawSnowSpeed(GuiGraphics g, int x, int y) {
        int s = 0xFFBFE9FF;
        g.fill(x, y + 9, x + 4, y + 10, s);
        g.fill(x + 1, y + 6, x + 5, y + 7, s);
        int a = 0xFFFFD98A;
        g.fill(x + 4, y + 4, x + 11, y + 6, a);
        g.fill(x + 9, y + 1, x + 12, y + 9, a);
    }

    /** 滑铲加成：斜冲的轨迹 + 地面 */
    private static void drawSlide(GuiGraphics g, int x, int y) {
        int c = 0xFFFFD98A;
        for (int i = 0; i < 7; i++) {
            g.fill(x + i + 2, y + 8 - i, x + i + 4, y + 9 - i, c);
        }
        g.fill(x + 8, y + 1, x + 11, y + 2, c);
        g.fill(x, y + 9, x + 12, y + 10, 0xFF6D45A8);
    }

    /** 链接飞行：双翼 + 身 */
    private static void drawWings(GuiGraphics g, int x, int y) {
        int c = 0xFFFFD98A;
        g.fill(x + 5, y + 4, x + 7, y + 10, c);
        g.fill(x, y + 3, x + 5, y + 5, c);
        g.fill(x + 1, y + 5, x + 4, y + 7, c);
        g.fill(x + 7, y + 3, x + 12, y + 5, c);
        g.fill(x + 8, y + 5, x + 11, y + 7, c);
    }

    /** 免疫雷伤：闪电 + 红斜杠 */
    private static void drawNoThunder(GuiGraphics g, int x, int y) {
        int c = 0xFFFFE066;
        g.fill(x + 5, y, x + 7, y + 5, c);
        g.fill(x + 3, y + 4, x + 7, y + 6, c);
        g.fill(x + 6, y + 5, x + 8, y + 10, c);
        g.fill(x + 3, y + 9, x + 6, y + 11, c);
        for (int i = 0; i < 10; i++) {
            g.fill(x + i + 1, y + 9 - i, x + i + 3, y + 11 - i, 0xFFFF4A4A);
        }
    }

    /** 麻痹光环：一圈环 + 中心点 */
    private static void drawAura(GuiGraphics g, int x, int y) {
        int c = 0xFFCBA6FF;
        g.fill(x + 2, y, x + 10, y + 1, c);
        g.fill(x + 2, y + 11, x + 10, y + 12, c);
        g.fill(x, y + 2, x + 1, y + 10, c);
        g.fill(x + 11, y + 2, x + 12, y + 10, c);
        g.fill(x + 1, y + 1, x + 2, y + 2, c);
        g.fill(x + 10, y + 1, x + 11, y + 2, c);
        g.fill(x + 1, y + 10, x + 2, y + 11, c);
        g.fill(x + 10, y + 10, x + 11, y + 11, c);
        g.fill(x + 4, y + 5, x + 8, y + 7, c);
    }

    /** 钓鱼加速：鱼 + 钓线 */
    private static void drawFish(GuiGraphics g, int x, int y) {
        int c = 0xFF7FE3A0;
        g.fill(x + 3, y + 2, x + 10, y + 5, c);
        g.fill(x + 2, y + 3, x + 3, y + 4, c);
        g.fill(x + 10, y, x + 12, y + 2, c);
        g.fill(x + 11, y + 2, x + 12, y + 3, c);
        g.fill(x + 5, y + 3, x + 6, y + 4, 0xFF102030);
        g.fill(x + 6, y + 6, x + 7, y + 11, 0xFF9FB6C8);
        g.fill(x + 7, y + 10, x + 8, y + 11, 0xFF9FB6C8);
    }
}
