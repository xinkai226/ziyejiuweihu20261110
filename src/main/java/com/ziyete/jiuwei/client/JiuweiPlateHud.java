package com.ziyete.jiuwei.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.client.ui.JiuweiUiState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 左下角状态面板：头像 + 生命条 + 护甲板条（每格 150 点）。
 * 原版的血心与护甲图标由 JiuweiHudHider 关掉，避免重复。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class JiuweiPlateHud {

    private static final int PER_PLATE = 150;
    private static final int PANEL_W = 152;
    private static final int PANEL_H = 64;
    private static final ResourceLocation COIN_ICON =
            new ResourceLocation(JiuweiMod.MODID, "textures/gui/coin.png");
    private static final ResourceLocation REVIVE_BUTTON =
            new ResourceLocation(JiuweiMod.MODID, "textures/gui/revive_button.png");
    private static final ResourceLocation REVIVE_PLUS =
            new ResourceLocation(JiuweiMod.MODID, "textures/gui/revive_plus.png");
    /** 整体缩小，避免挡视野（0.8 = 原尺寸的八成） */
    private static final float SCALE = 0.8F;

    private JiuweiPlateHud() {}

    @SubscribeEvent
    public static void register(RegisterGuiOverlaysEvent event) {
        event.registerAbove(VanillaGuiOverlay.PLAYER_HEALTH.id(), "jiuwei_status",
                (gui, g, partialTick, width, height) -> render(g, width, height));
    }

    private static void render(GuiGraphics g, int width, int height) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || mc.screen != null) {
            return;
        }
        // 连杀模组占着输入（炮艇 / 遥控 / 平板瞄准 / 进场演出）时，我们的常驻 HUD 整块停画：
        // 那几种视角它自己有 HUD，我们这套每帧几十条文字叠上去只添帧耗
        if (com.ziyete.jiuwei.compat.KillstreakCompat.busyWithInput()) {
            return;
        }
        // 在虚拟坐标里画，再整体缩放
        // 倒地：所有常驻 UI 都不画（原版 HUD 由 JiuweiHudHider 全部关掉），只留底部救援条
        if (JiuweiClientState.isDowned()) {
            drawDowned(g, mc, width, height);
            return;
        }
        // 正在救队友（救人者视角）：屏幕下方一条绿条，显示真实进度（快速救援 2 秒、普通 5 秒）
        float rb = JiuweiClientState.rescueBarProgress();
        if (rb > 0.0F) {
            drawProgressBar(g, mc, width, height - 40, Math.max(0.02F, rb), 0xFF28C46A, 0xFF9BFFC4,
                    0xFF8FFFC0, (JiuweiClientState.rescueBarFast() ? "快速救援 " : "救援 ")
                            + JiuweiClientState.rescueBarName() + " " + (int) (rb * 100.0F) + "% · 按住 F 别松开");
        }
        g.pose().pushPose();
        g.pose().scale(SCALE, SCALE, 1.0F);
        drawPanel(g, mc, (int) (width / SCALE), (int) (height / SCALE));
        g.pose().popPose();
        // 队伍名单：贴在状态面板正上方，最多 4 个，队长排第一
        drawSquadStrip(g, mc, width, height);
    }

    /** 队伍条宽度 / 每行高度（一行一张成员卡：序号 + 头像 + 名字 + 生命条 + 护甲条） */
    private static final int SQUAD_W = 214;
    private static final int ROW_H = 34;

    /** 左下角队伍条：最多 4 行，一行一个队员，队长排第一（第 5 个人起只能靠蓝框认） */
    private static void drawSquadStrip(GuiGraphics g, Minecraft mc, int width, int height) {
        if (mc.player == null || !com.ziyete.jiuwei.client.SquadClientState.hasSquad()) {
            return;
        }
        java.util.List<String> members = com.ziyete.jiuwei.client.SquadClientState.hudMembers();
        if (members.isEmpty()) {
            return;
        }
        String leader = com.ziyete.jiuwei.client.SquadClientState.leader();
        java.util.List<com.ziyete.jiuwei.network.JiuweiNetwork.SquadRow> rows =
                com.ziyete.jiuwei.client.SquadClientState.hudRows();
        // 只剩自己一个人（队友全退了 / 队长掉线被清掉）时不画：一个人不叫队伍，
        // 留着那条 "队伍 1/4" 只会一直占着左下角，看着像有人在队里
        if (rows.size() < 2) {
            return;
        }
        int n = Math.min(4, rows.size());
        int x = 6;
        int h = 15 + n * ROW_H;
        int y = height - PANEL_H - 6 - h - 3;
        g.fill(x, y, x + SQUAD_W, y + h, 0xB20A0C14);
        g.fill(x, y, x + SQUAD_W, y + 1, 0xCC3A2266);
        g.fill(x, y + h - 1, x + SQUAD_W, y + h, 0xCC1B2130);
        g.drawString(mc.font, "队伍 " + com.ziyete.jiuwei.client.SquadClientState.members().size()
                + "/" + com.ziyete.jiuwei.client.SquadClientState.max(),
                x + 6, y + 3, 0xFF9AD9FF, false);
        for (int i = 0; i < n; i++) {
            com.ziyete.jiuwei.network.JiuweiNetwork.SquadRow row = rows.get(i);
            drawMemberCard(g, mc, x + 4, y + 14 + i * ROW_H, SQUAD_W - 8, i + 1, row,
                    row.name.equalsIgnoreCase(leader));
        }
    }

    /** 一张成员卡：序号角标 / 头像 / 名字 / 生命条 + 生命数字 / 护甲板条 + 护甲数字 */
    private static void drawMemberCard(GuiGraphics g, Minecraft mc, int cx, int cy, int cw,
                                       int index, com.ziyete.jiuwei.network.JiuweiNetwork.SquadRow row,
                                       boolean leader) {
        String name = row.name;
        g.fill(cx, cy, cx + cw, cy + ROW_H - 2, 0x59141A28);
        g.fill(cx, cy, cx + 1, cy + ROW_H - 2, leader ? 0xFF7CE0A0 : 0x66304A6E);
        // 序号角标
        int bx = cx + 3;
        int by = cy + 8;
        g.fill(bx, by, bx + 13, by + 13, 0xCC1B2740);
        String idx = String.valueOf(index);
        g.drawString(mc.font, idx, bx + 6 - mc.font.width(idx) / 2, by + 3, 0xFF9AD9FF, false);

        net.minecraft.client.player.AbstractClientPlayer p = findPlayer(mc, name);
        int ax = cx + 20;
        int ay = cy + 7;
        if (p != null) {
            drawMemberFace(g, p, ax, ay, 18);
        } else {
            g.fill(ax, ay, ax + 18, ay + 18, 0xFF1B2740);
        }

        int barL = cx + 44;
        int barR = cx + cw - 4;
        String label = (leader ? "★ " : "") + name;
        while (mc.font.width(label) > 92 && label.length() > 2) {
            label = label.substring(0, label.length() - 1);
        }
        g.drawString(mc.font, label, barL, cy + 3, leader ? 0xFF7CE0A0 : 0xFFDCE6F2, false);

        float hp = Math.max(0.0F, row.hp);
        float max = Math.max(1.0F, row.maxHp);
        float hpFrac = Math.min(1.0F, hp / max);
        int plate = Math.max(0, row.plate);
        int plateMax = Math.max(1, row.plateMax);

        if (!row.alive || row.maxHp <= 0.0F) {
            String off = row.maxHp <= 0.0F ? "离线" : "倒地";
            g.drawString(mc.font, off, barR - mc.font.width(off), cy + 3, 0xFF6E7687, false);
            drawBar(g, barL, cy + 15, barR - barL, 5, 0.0F, 0xFFE24C4C, 0xFF2A0C10);
            drawBar(g, barL, cy + 23, barR - barL, 5, 0.0F, 0xFF3FA9F5, 0xFF0C1A2A);
            return;
        }

        // 生命：数字右对齐 + 血条
        String hpText = (int) Math.ceil(hp) + "/" + (int) max;
        int hpColor = hpFrac > 0.6F ? 0xFF7CE0A0 : (hpFrac > 0.3F ? 0xFFF0D070 : 0xFFFF6B6B);
        g.drawString(mc.font, hpText, barR - mc.font.width(hpText), cy + 3, hpColor, false);
        drawBar(g, barL, cy + 15, barR - barL, 5, hpFrac, 0xFFE24C4C, 0xFF2A0C10);

        // 护甲板：数字右对齐 + 蓝条（格数 = 护甲板上限，当前几格满就亮几格）
        String plateText = "护 " + plate + "/" + plateMax;
        int plateR = barR - mc.font.width(plateText) - 4;
        drawBar(g, barL, cy + 23, plateR - barL, 5, (float) plate / plateMax,
                plate > 0 ? 0xFF3FA9F5 : 0xFF1B3350, 0xFF0C1A2A);
        for (int t = 1; t < plateMax; t++) {
            int tx = barL + (plateR - barL) * t / plateMax;
            g.fill(tx, cy + 23, tx + 1, cy + 28, 0x66090C14);
        }
        g.drawString(mc.font, plateText, barR - mc.font.width(plateText), cy + 22,
                plate > 0 ? 0xFF9AD9FF : 0xFF6E7687, false);
    }

    /** 画某个队员的皮肤正脸（按 64x64 皮肤图的 (8,8) 脸 + 帽子层） */
    private static void drawMemberFace(GuiGraphics g, net.minecraft.client.player.AbstractClientPlayer p,
                                       int x, int y, int size) {
        ResourceLocation skin = p.getSkinTextureLocation();
        float scale = size / 8.0F;
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(scale, scale, 1.0F);
        RenderSystem.enableBlend();
        g.blit(skin, 0, 0, 8, 8, 8, 8, 64, 64);
        g.blit(skin, 0, 0, 40, 8, 8, 8, 64, 64);
        RenderSystem.disableBlend();
        g.pose().popPose();
    }

    /** 按名字在客户端找这个玩家（别的维度 / 走远了就是 null） */
    private static net.minecraft.client.player.AbstractClientPlayer findPlayer(Minecraft mc, String name) {
        if (mc.level == null || name == null) {
            return null;
        }
        for (net.minecraft.client.player.AbstractClientPlayer p : mc.level.players()) {
            if (p != null && name.equalsIgnoreCase(p.getName().getString())) {
                return p;
            }
        }
        return null;
    }

    /** 倒地整屏：轻微压暗 + 电影黑边 + COD 式底部救援条 */
    private static void drawDowned(GuiGraphics g, Minecraft mc, int width, int height) {
        g.fill(0, 0, width, height, 0x66000000);
        g.fill(0, 0, width, 10, 0xEE000000);
        g.fill(0, height - 10, width, height, 0xEE000000);
        drawDownedBar(g, mc, width, height);
    }

    /**
     * 底部救援条（照 COD 参考图）：
     * 左边深色长条「求救 Q」，右边深色长条「放弃 C」，正中间一颗红色圆钮，
     * 背包里有自救包时圆钮里是白色加号，没有就是空的红钮；圆钮下方一行小字提示。
     */
    private static void drawDownedBar(GuiGraphics g, Minecraft mc, int width, int height) {
        int cy = height - 66;
        int bw = Math.min(190, (int) (width * 0.26F));
        int bh = 22;
        int cd = 42;
        int gap = 12;
        int total = bw * 2 + cd + gap * 2;
        int left = (width - total) / 2;

        drawBarBox(g, mc, left, cy, bw, bh, "求救", "Q");
        drawBarBox(g, mc, left + bw + gap + cd + gap, cy, bw, bh, "放弃", "C");

        // 中间红钮：外亮内暗，做一点立体
        int rx = left + bw + gap;
        int ry = cy - 10;
        g.fill(rx, ry + 4, rx + cd, ry + cd - 4, 0xFF3A0A0A);
        fillCircle(g, rx + cd / 2, ry + cd / 2, cd / 2, 0xFF4A0C0C);
        fillCircle(g, rx + cd / 2, ry + cd / 2, cd / 2 - 2, 0xFFB01E1E);
        fillCircle(g, rx + cd / 2, ry + cd / 2, cd / 2 - 5, 0xFF7A1212);
        // 上沿高光
        g.fill(rx + 10, ry + 5, rx + cd - 10, ry + 6, 0x88FF6B6B);

        boolean kit = JiuweiClientState.hasSelfRescueKit();
        if (kit) {
            int px = rx + cd / 2;
            int py = ry + cd / 2;
            g.fill(px - 2, py - 9, px + 2, py + 9, 0xFFFFFFFF);
            g.fill(px - 9, py - 2, px + 9, py + 2, 0xFFFFFFFF);
            g.fill(px - 1, py - 8, px + 1, py + 8, 0xFFFFDADA);
        }

        int free = JiuweiClientState.getFreeRescue();
        int kits = JiuweiClientState.getKitCount();
        String hint;
        if (free > 0) {
            hint = "长按 X 自救（免费 " + free + " 次） · 长按 C 放弃";
        } else if (kits > 0) {
            hint = "长按 X 自救（自救包 ×" + kits + "） · 长按 C 放弃";
        } else {
            hint = "长按 C 放弃（没有自救次数）";
        }
        int tw = mc.font.width(hint);
        g.drawString(mc.font, hint, (width - tw) / 2, ry + cd + 2,
                (free > 0 || kits > 0) ? 0xFFFFA0A0 : 0xFFB0B0B0, true);
        // 倒计时放条上方，别跟提示挤在一起
        String left2 = "倒地 " + JiuweiClientState.getDownedSeconds() + " s";
        int lw = mc.font.width(left2);
        g.drawString(mc.font, left2, (width - lw) / 2, cy - 26, 0xFFFF8080, true);

        // 读条：长按 C 放弃 = 红条；按 X 自救 = 蓝条。两条共用同一位置，放弃优先
        if (JiuweiClientState.isGivingUp()) {
            float prog = Math.max(0.02F, Math.min(1.0F, JiuweiClientState.giveUpProgress()));
            drawProgressBar(g, mc, width, cy, prog, 0xFFE8403A, 0xFFFF9B95,
                    0xFFFF9B95, "放弃中 " + (int) (prog * 100) + "% · 松手取消");
        } else if (JiuweiClientState.isSelfRescuing()) {
            float prog = Math.max(0.02F, Math.min(1.0F, JiuweiClientState.selfRescueProgress()));
            drawProgressBar(g, mc, width, cy, prog, 0xFF2FBEE8, 0xFF9BE8FF,
                    0xFF8FE3FF, "自救中 " + (int) (prog * 100) + "% · 别被打断");
        } else {
            // 被霜风狼扶起：倒地的人自己也要看见绿条（服务端每 5 tick 推一次进度）
            float wolf = JiuweiClientState.rescueBarProgress();
            if (wolf > 0.0F) {
                float prog = Math.max(0.02F, Math.min(1.0F, wolf));
                drawProgressBar(g, mc, width, cy, prog, 0xFF28C46A, 0xFF9BFFC4,
                        0xFF8FFFC0, "霜风狼救援中 " + (int) (prog * 100) + "% · 别乱动");
            }
        }
    }

    /** 倒地读条：深槽 + 纯色填充 + 顶部高光 + 每 10% 一道刻度，条上方写进度文字 */
    private static void drawProgressBar(GuiGraphics g, Minecraft mc, int width, int cy,
                                        float prog, int fillColor, int highlight, int textColor, String txt) {
        int barW = Math.min(360, (int) (width * 0.5F));
        int barH = 12;
        int bx = (width - barW) / 2;
        int by = cy - 50;
        // 外框：深底 + 上沿一点紫边，和整体风格统一
        g.fill(bx - 3, by - 3, bx + barW + 3, by + barH + 3, 0xCC0B0A14);
        g.fill(bx - 3, by - 3, bx + barW + 3, by - 2, 0x803A2266);
        // 槽
        g.fill(bx, by, bx + barW, by + barH, 0xFF10202C);
        // 填充 + 顶部高光
        int fillW = (int) (barW * prog);
        g.fill(bx, by, bx + fillW, by + barH, fillColor);
        g.fill(bx, by, bx + fillW, by + 3, highlight);
        // 进度刻度：每 10% 一道细线，让读条看得出"在走"
        for (int i = 1; i < 10; i++) {
            int tx = bx + barW * i / 10;
            g.fill(tx, by, tx + 1, by + barH, 0x66000000);
        }
        int tw = mc.font.width(txt);
        g.drawString(mc.font, txt, (width - tw) / 2, by - 13, textColor, true);
    }

    /** 用横线一层层叠出个近似圆形（GuiGraphics 没有圆） */
    private static void fillCircle(GuiGraphics g, int cx, int cy, int r, int color) {
        for (int dy = -r; dy <= r; dy++) {
            int dx = (int) Math.sqrt((double) (r * r - dy * dy));
            g.fill(cx - dx, cy + dy, cx + dx, cy + dy + 1, color);
        }
    }

    private static void drawBarBox(GuiGraphics g, Minecraft mc, int x, int y, int w, int h,
                                   String label, String key) {
        g.fill(x, y, x + w, y + h, 0xE6100E12);
        g.fill(x, y, x + w, y + 1, 0x55FFFFFF);
        g.fill(x, y + h - 1, x + w, y + h, 0x44000000);
        int lw = mc.font.width(label);
        g.drawString(mc.font, label, x + (w - lw) / 2, y + 3, 0xFFF2F2F2, false);
        int kw = mc.font.width(key);
        g.drawString(mc.font, key, x + (w - kw) / 2, y + 12, 0xFFCCCCCC, false);
    }

    private static void drawPanel(GuiGraphics g, Minecraft mc, int width, int height) {
        int x = 6;
        int y = height - PANEL_H - 6;
        int right = x + PANEL_W;

        // 背板：半透明，尽量不挡画面
        g.fill(x, y, right, y + PANEL_H, 0x5A0B0A14);
        g.fill(x, y, right, y + 1, 0x803A2266);
        g.fill(x, y + PANEL_H - 1, right, y + PANEL_H, 0x803A2266);
        g.fill(x, y, x + 1, y + PANEL_H, 0x803A2266);
        g.fill(right - 1, y, right, y + PANEL_H, 0x803A2266);

        // 头像（8x8 皮肤脸放大 2.5 倍）
        int ax = x + 4;
        int ay = y + 5;
        g.fill(ax - 1, ay - 1, ax + 21, ay + 21, 0xFF2A1B4A);
        drawFace(g, mc, ax, ay, 20);
        // 宠物头像：玩家头像正下方那一格（活跃彩色 / 阵亡灰脸 + 倒计时 / 走散整格不画）
        drawPetCell(g, mc, ax, ay + 22);

        int barX = ax + 26;
        int barW = right - barX - 6;

        // 生命条
        float hp = mc.player.getHealth();
        float hpMax = Math.max(1.0F, mc.player.getMaxHealth());
        drawBar(g, barX, y + 6, barW, 7, hp / hpMax, 0xFFE23B4E, 0xFF3A0E16);
        // 冷冻值：直接叠在生命条上（半透明白蓝渐变，0 时不画，满 100 边框闪）
        drawFrostBar(g, mc, barX, y + 6, barW, 7);
        // 护甲板条
        int maxLen = JiuweiUiState.getPlateMax();
        int cur = JiuweiUiState.getPlateCur();
        int total = maxLen * PER_PLATE;
        int py = y + 17;
        if (total > 0) {
            int px = barX;
            int gap = 2;
            int segW = maxLen <= 3 ? (barW - gap * (maxLen - 1)) / maxLen : barW;
            if (maxLen <= 3) {
                for (int i = 0; i < maxLen; i++) {
                    int filled = Math.max(0, Math.min(PER_PLATE, cur - i * PER_PLATE));
                    int sx = px + i * (segW + gap);
                    g.fill(sx, py, sx + segW, py + 7, 0xFF10202C);
                    if (filled > 0) {
                        int w = (int) (segW * (filled / (float) PER_PLATE));
                        g.fill(sx, py, sx + w, py + 7, 0xFF2FBEE8);
                        g.fill(sx, py, sx + w, py + 2, 0xFF9BE8FF);
                    }
                }
            } else {
                g.fill(px, py, px + barW, py + 7, 0xFF10202C);
                int w = (int) (barW * (Math.min(cur, total) / (float) total));
                g.fill(px, py, px + w, py + 7, 0xFF2FBEE8);
                g.fill(px, py, px + w, py + 2, 0xFF9BE8FF);
                for (int i = 1; i < maxLen; i++) {
                    int lx = px + barW * i / maxLen;
                    g.fill(lx, py, lx + 1, py + 7, 0xFF0B0A14);
                }
            }
        }

        // 辐射防护条：紧贴护甲板条下面那条细蓝条（满格 300 秒；头盔和药池都算在里面）
        int shieldSec = RadiationHud.shield();
        int sy = py + 8;
        g.fill(barX, sy, barX + barW, sy + 3, 0xFF10202C);
        if (shieldSec > 0) {
            int sw = (int) (barW * Math.min(1.0F, shieldSec / 300.0F));
            g.fill(barX, sy, barX + sw, sy + 3, 0xFF4FC3FF);
        }

        // 文本
        g.drawString(mc.font, "生命 " + (int) Math.ceil(hp) + "/" + (int) hpMax,
                barX, y + 29, 0xFFFF9AA4, false);
        String plateText = total > 0 ? "护甲 " + Math.min(cur, total) + "/" + total : "护甲 —";
        g.drawString(mc.font, plateText, barX, y + 40, 0xFF9BE8FF, false);
        int armor = mc.player.getArmorValue();
        String armText = "甲 " + armor;
        g.drawString(mc.font, armText, right - 6 - mc.font.width(armText), y + 40, 0xFFB9B2CC, false);

        // 金币：图标 + 数字
        int coins = JiuweiClientState.getCoins();
        if (mc.getResourceManager().getResource(COIN_ICON).isPresent()) {
            g.blit(COIN_ICON, barX, y + 47, 0, 0, 16, 16, 16, 16);
        } else {
            g.fill(barX, y + 47, barX + 10, y + 57, 0xFFF2C14E);
            g.fill(barX + 2, y + 49, barX + 8, y + 55, 0xFF8A5A12);
        }
        g.drawString(mc.font, "$" + coins, barX + 20, y + 51, 0xFFF2C14E, false);
    }

    /** 冷冻条：直接叠在生命条上（半透明白蓝渐变）；冷冻值 0 不画；满 100 边框闪一下 */
    private static void drawFrostBar(GuiGraphics g, Minecraft mc, int x, int y, int w, int h) {
        int frost = AreaZoneClient.frost();
        if (frost <= 0) {
            return;
        }
        int fw = (int) (w * Math.min(1.0F, frost / 100.0F));
        if (fw <= 0) {
            return;
        }
        // 下浓上淡的白蓝渐变：读得出是"冷"，又压得住下面的红血条
        g.fill(x, y, x + fw, y + h, 0x554FD3FF);
        g.fill(x, y, x + fw, y + h - 2, 0x66BFE9FF);
        g.fill(x, y, x + fw, y + 2, 0x88EAF8FF);
        if (frost >= 100) {
            long t = mc.level == null ? 0L : mc.level.getGameTime();
            boolean on = (t / 8L) % 2L == 0L;
            int col = on ? 0xFFEAF8FF : 0x99BFE9FF;
            g.fill(x - 1, y - 1, x + w + 1, y, col);
            g.fill(x - 1, y + h, x + w + 1, y + h + 1, col);
            g.fill(x - 1, y - 1, x, y + h + 1, col);
            g.fill(x + w, y - 1, x + w + 1, y + h + 1, col);
        }
    }

    private static void drawBar(GuiGraphics g, int x, int y, int w, int h, float ratio, int color, int bg) {
        g.fill(x, y, x + w, y + h, bg);
        int fill = (int) (w * Math.max(0.0F, Math.min(1.0F, ratio)));
        if (fill > 0) {
            g.fill(x, y, x + fill, y + h, color);
            g.fill(x, y, x + fill, y + 2, 0xFFFFB9BE);
        }
    }

    /**
     * 宠物头像格（22×22）：活跃画彩色狐脸头像；阵亡压灰 + 叠剩余秒数；走散/没绑整格不画。
     * 0.6.18 起改用画好的头像贴图（128×128 缩到 22），阵亡走 setShaderColor 压灰。
     */
    private static void drawPetCell(GuiGraphics g, Minecraft mc, int x, int y) {
        byte state = com.ziyete.jiuwei.client.JiuweiClientState.getFoxHudState();
        if (state == 0) {
            return;
        }
        boolean dead = state == 2;
        g.fill(x - 1, y - 1, x + 23, y + 23, dead ? 0xFF1A1A22 : 0xFF2A1B4A);
        g.fill(x, y, x + 22, y + 22, dead ? 0xFF26262E : 0xFF0D1424);
        int variant = com.ziyete.jiuwei.client.JiuweiClientState.getFoxHudVariant();
        if (dead) {
            RenderSystem.setShaderColor(0.42F, 0.42F, 0.5F, 1.0F);
        }
        GuiScale.blit(g, portraitOf(variant), x, y, 22, 22, 0, 0, 128, 128, 128, 128);
        if (dead) {
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            int sec = com.ziyete.jiuwei.client.JiuweiClientState.getFoxHudSeconds();
            String txt = sec + "s";
            int tw = mc.font.width(txt);
            g.fill(x + 2, y + 14, x + 20, y + 21, 0xCC000000);
            g.drawString(mc.font, txt, x + 11 - tw / 2, y + 15, 0xFFD9D9E6, false);
        }
    }

    /** 宠物头像贴图：冰 / 紫 各一张，霜风狼上场时用狼那张（0.6.26） */
    private static net.minecraft.resources.ResourceLocation portraitOf(int variant) {
        String file = switch (variant) {
            case 1 -> "portrait_purple.png";
            case 2 -> "portrait_frostwolf.png";
            default -> "portrait_ice.png";
        };
        return new net.minecraft.resources.ResourceLocation("jiuwei", "textures/gui/" + file);
    }

    /** 像素狐脸（正面）：22×22 个色块按坐标拼 */
    private static void drawFoxFace(GuiGraphics g, int x, int y, int variant, boolean gray) {
        int fur = variant == 1 ? 0xFFB79BE8 : 0xFF9BD8F5;
        int dark = variant == 1 ? 0xFF5B3F96 : 0xFF3E7FA8;
        int light = variant == 1 ? 0xFFF1EAFF : 0xFFEAF8FF;
        int eye = variant == 1 ? 0xFF221440 : 0xFF152238;
        if (gray) {
            fur = grayOf(fur);
            dark = grayOf(dark);
            light = grayOf(light);
            eye = grayOf(eye);
        }
        // 底：耳朵 + 头 + 下巴（先铺毛色）
        fillRects(g, x, y, fur, FUR_BASE);
        // 耳朵内侧阴影
        fillRects(g, x, y, dark, EAR_DARK);
        // 白脸（口鼻区）
        fillRects(g, x, y, light, MUZZLE);
        // 眼睛 + 鼻子
        fillRects(g, x, y, eye, EYES);
        // 眼神高光
        fillRects(g, x, y, gray ? grayOf(0xFFEAEAEA) : 0xFFFFFFFF, GLINT);
    }

    /** 毛色（头 / 耳朵外框 / 下巴） */
    private static final int[][] FUR_BASE = {
            {3, 0, 3, 1}, {2, 1, 4, 1}, {1, 2, 5, 1}, {1, 3, 6, 1},
            {16, 0, 3, 1}, {16, 1, 4, 1}, {16, 2, 5, 1}, {15, 3, 6, 1},
            {1, 4, 20, 3}, {0, 7, 22, 9}, {1, 16, 20, 2}, {3, 18, 16, 2}, {5, 20, 12, 1}
    };
    /** 耳朵内侧深色 */
    private static final int[][] EAR_DARK = {
            {3, 0, 3, 1}, {2, 1, 4, 1}, {1, 2, 5, 1},
            {16, 0, 3, 1}, {16, 1, 4, 1}, {16, 2, 5, 1},
            {0, 11, 2, 4}, {20, 11, 2, 4}
    };
    /** 口鼻白区 */
    private static final int[][] MUZZLE = {
            {8, 10, 6, 2}, {7, 12, 8, 7}, {6, 14, 10, 5}, {10, 17, 3, 1}
    };
    /** 眼睛 + 鼻子 */
    private static final int[][] EYES = {
            {4, 7, 5, 4}, {13, 7, 5, 4}, {10, 14, 3, 3}
    };
    /** 眼神高光 */
    private static final int[][] GLINT = {
            {5, 8, 2, 1}, {14, 8, 2, 1}
    };

    private static void fillRects(GuiGraphics g, int x, int y, int color, int[][] rects) {
        for (int[] r : rects) {
            g.fill(x + r[0], y + r[1], x + r[0] + r[2], y + r[1] + r[3], color);
        }
    }

    /** 压暗成灰（保留 alpha）：阵亡状态用 */
    private static int grayOf(int argb) {
        int a = (argb >>> 24) & 0xFF;
        int r = (argb >>> 16) & 0xFF;
        int gg = (argb >>> 8) & 0xFF;
        int b = argb & 0xFF;
        int lum = (int) (0.30 * r + 0.59 * gg + 0.11 * b) / 2;
        return (a << 24) | (lum << 16) | (lum << 8) | lum;
    }

    /** 画玩家皮肤正脸：皮肤图里脸在 (8,8)，8x8 像素放大到 size */
    private static void drawFace(GuiGraphics g, Minecraft mc, int x, int y, int size) {
        ResourceLocation skin = mc.player.getSkinTextureLocation();
        float scale = size / 8.0F;
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(scale, scale, 1.0F);
        RenderSystem.enableBlend();
        g.blit(skin, 0, 0, 8, 8, 8, 8, 64, 64);
        g.blit(skin, 0, 0, 40, 8, 8, 8, 64, 64);
        RenderSystem.disableBlend();
        g.pose().popPose();
    }
}
