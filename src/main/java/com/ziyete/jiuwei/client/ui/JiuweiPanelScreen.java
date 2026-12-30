package com.ziyete.jiuwei.client.ui;

import com.ziyete.jiuwei.client.GuiScale;
import com.ziyete.jiuwei.client.JiuweiClientState;
import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import com.ziyete.jiuwei.item.WeaponUpgrade;
import com.ziyete.jiuwei.link.BagStore;
import com.ziyete.jiuwei.link.LinkState;
import com.ziyete.jiuwei.network.JiuweiNetwork;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * 九尾面板：行囊（独立存储）/ 装扮（换形态 + 冰弹属性）/ 武器（铁砧式强化）/ 技能配装。
 */
public class JiuweiPanelScreen extends Screen {

    public enum Tab {
        BAG("行囊"), DRESS("装扮"), WEAPON("武器"), SHOP("商店"), SKILL("技能"), MARK("铭刻"), AI("AI 对话"),
        STREAK("连杀"), SQUAD("队伍"), COMPAT("优化");

        public final String label;

        Tab(String label) {
            this.label = label;
        }
    }

    private static final int W = 340;
    private static final int H = 300;
    private static final int SLOT = 20;
    private static final int BAG_SLOTS = 20;

    /** 配件 / 枪名缓存：tacz 物品自带的名字就是中文名，别再把 grip_troy 这种 ID 摊给玩家看 */
    private static final java.util.Map<String, String> NAME_CACHE = new java.util.HashMap<>();

    /** 用 tacz 物品自己的名字（跟玩家在改枪界面看到的一致），查不到再退回短名 */
    private static String itemName(boolean gun, String id, String key) {
        if (key != null && !key.isBlank()) {
            String tr = Component.translatable(key).getString();
            if (!tr.equals(key)) {
                return tr;
            }
        }
        if (id != null && !id.isBlank()) {
            String cached = NAME_CACHE.get(id);
            if (cached != null) {
                return cached;
            }
            try {
                net.minecraft.resources.ResourceLocation rl =
                        net.minecraft.resources.ResourceLocation.tryParse(id);
                ItemStack st = gun
                        ? com.ziyete.jiuwei.item.TaczShop.buildGun(rl)
                        : com.ziyete.jiuwei.item.TaczShop.buildAttachment(rl);
                if (st != null && !st.isEmpty()) {
                    String n = st.getHoverName().getString();
                    if (!n.isBlank()) {
                        NAME_CACHE.put(id, n);
                        return n;
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return JiuweiClientState.translate(key == null ? "" : key);
    }

    /** 标题里夹着 "tacz.gun.xxx.name · 2" 这种键，也翻成人话 */
    private static String prettyTitle(String title) {
        if (title == null || title.isBlank() || !title.contains(".")) {
            return title == null ? "" : title;
        }
        int sep = title.lastIndexOf(" · ");
        String head = sep > 0 ? title.substring(0, sep) : title;
        return itemName(true, null, head) + (sep > 0 ? title.substring(sep) : "");
    }

    private Tab tab;
    /** solo 单页模式（特殊流浪商人商店 / 铁砧弹出的锻造台）：不带左侧菜单栏 */
    private boolean shopOnly = false;
    /** 从铁砧进来时记下铁砧位置：面板上的"修复与命名"按钮要拿它去开原版铁砧界面 */
    private net.minecraft.core.BlockPos anvilPos;
    /** 锻造台页签：0=锻造（材料） 1=升级（经验） */
    private int weaponTab = 0;
    /** 0.4.136：锻造页直接画原版铁砧容器（左槽 / 材料槽 / 结果槽 + 玩家背包） */
    private net.minecraft.client.gui.components.EditBox anvilNameBox;
    private boolean anvilNameSilent = false;
    private int bagIndex = 0;
    private int bagPage = 0;
    private int outfitIndex = 0;
    /** 技能页：当前选中的小技能槽（0 = Q，1 = E），点池子里的技能就装到这里 */
    private int equipSel = 0;
    /** 0.6.18：技能激活闸——正在长按的技能 id（-1 = 没在按）、目标槽、开始时间（毫秒） */
    private int holdSkill = -1;
    private int holdSlot = 0;
    private long holdStartMs = 0L;

    // AI 设置页的输入框（打开页签时才显示）
    private net.minecraft.client.gui.components.EditBox aiBaseBox;
    private net.minecraft.client.gui.components.EditBox aiKeyBox;
    private net.minecraft.client.gui.components.EditBox aiModelBox;
    private net.minecraft.client.gui.components.EditBox aiPersonaBox;
    private int aiVersion = -1;

    private final String[] skillNames = {"天罚", "冰弹", "改变天气", "吟唱复活"};
    private final String[] skillKeys = {"Q", "E", "X", "R"};
    private final String[] skillBits = {"01", "02", "08", "10"};
    private final ItemStack[] skillIcons = {
            new ItemStack(Items.LIGHTNING_ROD),
            new ItemStack(Items.SNOWBALL),
            new ItemStack(Items.WATER_BUCKET),
            new ItemStack(Items.TOTEM_OF_UNDYING)
    };
    // 旧的固定按键表（0.4.02 起技能页改成装配式，保留字段只为兼容别处引用）

    public JiuweiPanelScreen(Tab tab) {
        this(tab, false);
    }

    /** 0.4.135：从铁砧容器界面点左侧导航回到面板时，直接落到锻造台的「升级」子页 */
    public void setWeaponTab(int tab) {
        this.weaponTab = tab;
    }

    /** solo = 单页界面（特殊流浪商人的商店 / 铁砧换成的锻造台）：没有左侧菜单，关了就关 */
    public JiuweiPanelScreen(Tab tab, boolean solo) {
        this(tab, solo, null);
    }

    /** 从铁砧进来：额外记下铁砧位置，面板底部会多一个"修复与命名"按钮回到原版界面 */
    public JiuweiPanelScreen(Tab tab, boolean solo, net.minecraft.core.BlockPos anvilPos) {
        super(Component.literal(solo
                ? (tab == Tab.WEAPON ? "九尾锻造台" : "九尾行商")
                : "九尾面板"));
        this.tab = tab;
        this.shopOnly = solo;
        this.anvilPos = anvilPos;
    }

    /**
     * 队友九尾的"借用面板"：主人名不为空 = 这次是瞄着队友的九尾开的面板。
     * 面板里所有设置/技能/补给/升级/连杀配置全都作用在"我自己的九尾"上，
     * 只有行囊不能打开（那是队友的私人物品）。默认落到技能页，避免一进来就是行囊。
     */
    public JiuweiPanelScreen(Tab tab, String guestFoxOwner) {
        super(Component.literal("九尾面板"));
        this.tab = guestFoxOwner == null || guestFoxOwner.isEmpty() || tab == Tab.BAG ? Tab.SKILL : tab;
        this.guestOwner = guestFoxOwner == null ? "" : guestFoxOwner;
    }

    /** 队友九尾主人名（空 = 正常打开自己的面板） */
    private String guestOwner = "";

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        super.init();
        int cx = x0() + 76;
        int cy = y0() + 36;

        this.aiBaseBox = new net.minecraft.client.gui.components.EditBox(
                this.font, cx + 2, cy + 40, 240, 16, Component.literal("接口地址"));
        this.aiBaseBox.setMaxLength(200);
        this.aiBaseBox.setHint(Component.literal("https://api.openai.com/v1"));

        this.aiKeyBox = new net.minecraft.client.gui.components.EditBox(
                this.font, cx + 2, cy + 72, 240, 16, Component.literal("密钥"));
        this.aiKeyBox.setMaxLength(200);
        this.aiKeyBox.setHint(Component.literal("sk-..."));

        this.aiModelBox = new net.minecraft.client.gui.components.EditBox(
                this.font, cx + 2, cy + 104, 240, 16, Component.literal("模型"));
        this.aiModelBox.setMaxLength(80);
        this.aiModelBox.setHint(Component.literal("gpt-4o-mini"));

        this.aiPersonaBox = new net.minecraft.client.gui.components.EditBox(
                this.font, cx + 2, cy + 136, 240, 16, Component.literal("人设"));
        this.aiPersonaBox.setMaxLength(300);

        this.addRenderableWidget(this.aiBaseBox);
        this.addRenderableWidget(this.aiKeyBox);
        this.addRenderableWidget(this.aiModelBox);
        this.addRenderableWidget(this.aiPersonaBox);

        // 锻造页的改名框（原版铁砧那条输入栏）：没挂容器时藏起来
        int ax = this.shopOnly ? x0() + 12 : cx;
        this.anvilNameBox = new net.minecraft.client.gui.components.EditBox(
                this.font, ax + 32, cy + 30, 200, 12, Component.literal("名字"));
        this.anvilNameBox.setMaxLength(50);
        this.anvilNameBox.setHint(Component.literal("输入名字（改名会花经验）"));
        this.anvilNameBox.setResponder(this::sendAnvilRename);
        this.anvilNameBox.setVisible(false);
        this.addRenderableWidget(this.anvilNameBox);

        refreshAiBoxes();
        setAiVisible(this.tab == Tab.AI);
        if (this.tab == Tab.AI) {
            requestAiSync();
        }
    }

    private void refreshAiBoxes() {
        if (this.aiBaseBox == null) {
            return;
        }
        this.aiBaseBox.setValue(com.ziyete.jiuwei.client.JiuweiAiState.baseUrl);
        this.aiKeyBox.setValue("");
        this.aiModelBox.setValue(com.ziyete.jiuwei.client.JiuweiAiState.model);
        this.aiPersonaBox.setValue(com.ziyete.jiuwei.client.JiuweiAiState.persona);
        // 长文本默认停在开头，别一打开就只剩尾巴
        this.aiPersonaBox.setCursorPosition(0);
        this.aiPersonaBox.setHighlightPos(0);
    }

    private boolean aiTyping() {
        return this.aiBaseBox != null && (this.aiBaseBox.isFocused() || this.aiKeyBox.isFocused()
                || this.aiModelBox.isFocused() || this.aiPersonaBox.isFocused());
    }

    private void setAiVisible(boolean visible) {
        if (this.aiBaseBox == null) {
            return;
        }
        this.aiBaseBox.setVisible(visible);
        this.aiKeyBox.setVisible(visible);
        this.aiModelBox.setVisible(visible);
        this.aiPersonaBox.setVisible(visible);
        if (!visible) {
            this.aiBaseBox.setFocused(false);
            this.aiKeyBox.setFocused(false);
            this.aiModelBox.setFocused(false);
            this.aiPersonaBox.setFocused(false);
        }
    }

    private void requestAiSync() {
        JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.AiRequestPacket());
    }

    /** 切页签：AI 页要重新拉一次配置并刷新输入框 */
    private void selectTab(Tab target) {
        this.tab = target;
        setAiVisible(target == Tab.AI);
        if (target == Tab.DRESS) {
            // 换回装扮页时收掉占位详情，回到形态列表
            this.soonDetail = -1;
        }
        if (target == Tab.AI) {
            requestAiSync();
            refreshAiBoxes();
        }
        if (target == Tab.SHOP) {            this.shopView = 0;
            this.shopPage = 0;
            requestShopCatalog((byte) 0);
        }
        if (target == Tab.WEAPON) {
            // 进武器页时补一次锻造台状态（防止打开面板时同步包漏掉）
            JiuweiNetwork.sendAnvilAction(ANVIL_REQUEST, 0, 0, "");
        }
    }

    private void requestShopCatalog(byte kind) {
        JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.ShopCatalogRequestPacket(kind));
    }

    private void saveAi() {
        JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.AiSavePacket(
                com.ziyete.jiuwei.client.JiuweiAiState.enabled,
                this.aiBaseBox.getValue(),
                this.aiKeyBox.getValue(),
                this.aiModelBox.getValue(),
                this.aiPersonaBox.getValue()));
        this.aiKeyBox.setValue("");
    }

    private int x0() {
        return (this.width - W) / 2;
    }

    private int y0() {
        return (this.height - H) / 2;
    }

    // ===== 渲染 =====

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, this.width, this.height, 0x99000000);

        // 改名框只在「武器 · 锻造」页、且真的挂上了铁砧容器时才露出来
        if (this.anvilNameBox != null) {
            // 锻造页的改名框一直可编辑：服务端没建引擎时会自动补一个，不再依赖容器
            this.anvilNameBox.setVisible(this.tab == Tab.WEAPON && this.weaponTab == 0);
        }
        int x = x0();
        int y = y0();
        UiTheme.panel(g, x, y, W, H);

        int variant = JiuweiClientState.getVariant();
        String formName = JiuweiFoxEntity.VARIANT_NAMES[Math.floorMod(variant, 2)];
        // 标题区只留链接状态，不再显示"九尾契约 · 形态名"
        boolean wolfOn = com.ziyete.jiuwei.client.SkillClientState.variant() == 2;
        UiTheme.chip(g, this.font, x + 10, y + 6,
                wolfOn ? "霜风狼 · 已上场"
                        : (JiuweiClientState.isLinked() ? "已链接 · 30 心" : "未链接"),
                wolfOn || JiuweiClientState.isLinked() ? UiTheme.OK : UiTheme.MUTED);
        if (this.guestOwner == null || this.guestOwner.isEmpty()) {
            UiTheme.right(g, this.font, "瞄准 4 格内：长按 F 开 · 单击 F 补给", x + W - 26, y + 7, UiTheme.MUTED);
        } else {
            // 队友的九尾：说明清楚，这里的按钮都操作"自己的"九尾
            UiTheme.right(g, this.font, "队友 " + this.guestOwner + " 的九尾 · 设置只作用于你自己（行囊不开）",
                    x + W - 26, y + 7, UiTheme.ACCENT);
        }
        boolean closeHover = in(mouseX, mouseY, x + W - 20, y + 4, 14, 14);
        UiTheme.button(g, this.font, x + W - 20, y + 4, 14, 14, "x", closeHover, true);

        int tx = x + 6;
        int ty = y + 36;
        Tab[] tabs = visibleTabs();
        if (!this.shopOnly) {
            for (int i = 0; i < tabs.length; i++) {
                int by = ty + i * 24;
                boolean sel = tabs[i] == this.tab;
                boolean hov = in(mouseX, mouseY, tx, by, 64, 22);
                UiTheme.tab(g, this.font, tx, by, 64, 22, tabs[i].label, sel, hov);
            }
            g.fill(tx + 66, ty, tx + 67, y + H - 14, 0x552F2150);
        }

        int cx = x + 76;
        int cy = y + 36;
        int cw = 258;
        int ch = H - 50;
        if (this.shopOnly) {
            // 行商界面：商店区吃满整个宽度
            cx = x + 12;
            cw = W - 24;
        }

        switch (this.tab) {
            case BAG -> renderBag(g, cx, cy, cw, ch, mouseX, mouseY);
            case DRESS -> renderDress(g, cx, cy, cw, ch, mouseX, mouseY);
            case WEAPON -> renderWeapon(g, cx, cy, cw, ch, mouseX, mouseY);
            case SHOP -> renderShop(g, cx, cy, cw, ch, mouseX, mouseY);
            case SKILL -> renderSkill(g, cx, cy, cw, ch, mouseX, mouseY);
            case MARK -> renderMarks(g, cx, cy, cw, ch, mouseX, mouseY);
            case AI -> renderAi(g, cx, cy, cw, ch, mouseX, mouseY);
            case STREAK -> renderStreak(g, cx, cy, cw, ch, mouseX, mouseY);
            case SQUAD -> renderSquad(g, cx, cy, cw, ch, mouseX, mouseY);
            case COMPAT -> renderCompat(g, cx, cy, cw, ch, mouseX, mouseY);
        }

        // 输入框是真正的控件，画在面板之上
        for (net.minecraft.client.gui.components.Renderable widget : this.renderables) {
            widget.render(g, mouseX, mouseY, partialTick);
        }

        // 任务卡（含「取消任务」）：行囊页 / 队伍页都贴一块在左边，队友从这儿点取消投票
        if (!this.shopOnly && (this.tab == Tab.BAG || this.tab == Tab.SQUAD)
                && com.ziyete.jiuwei.client.QuestClientState.isActive()) {
            com.ziyete.jiuwei.client.JiuweiQuestPanel.renderAt(g, Math.max(4, x - 152), y + 36);
        }
    }

    private void renderAi(GuiGraphics g, int cx, int cy, int cw, int ch, int mx, int my) {
        // 服务端刚推来新配置：没在打字就重铺一次输入框
        if (this.aiVersion != com.ziyete.jiuwei.client.JiuweiAiState.version && !aiTyping()) {
            this.aiVersion = com.ziyete.jiuwei.client.JiuweiAiState.version;
            refreshAiBoxes();
        }
        g.drawString(this.font, "对话 AI 设置", cx + 2, cy, UiTheme.TEXT, false);
        boolean on = com.ziyete.jiuwei.client.JiuweiAiState.enabled;
        boolean usable = on && com.ziyete.jiuwei.client.JiuweiAiState.keySet;
        UiTheme.chip(g, this.font, cx + cw - 128, cy - 2,
                !on ? "未开启" : (usable ? "已开启" : "缺密钥"),
                !on ? UiTheme.MUTED : (usable ? UiTheme.OK : UiTheme.DANGER));
        boolean toggleHover = in(mx, my, cx + cw - 60, cy - 3, 58, 14);
        UiTheme.button(g, this.font, cx + cw - 60, cy - 3, 58, 14, on ? "关闭" : "开启", toggleHover, true);

        g.drawString(this.font, "接口地址", cx + 2, cy + 30, UiTheme.MUTED, false);
        UiTheme.right(g, this.font, "OpenAI 兼容 /chat/completions", cx + cw - 2, cy + 30, UiTheme.MUTED);

        g.drawString(this.font, "密钥", cx + 2, cy + 62, UiTheme.MUTED, false);
        UiTheme.right(g, this.font, com.ziyete.jiuwei.client.JiuweiAiState.keyHint(),
                cx + cw - 2, cy + 62, com.ziyete.jiuwei.client.JiuweiAiState.keySet
                        ? UiTheme.MUTED : UiTheme.DANGER);

        g.drawString(this.font, "模型", cx + 2, cy + 94, UiTheme.MUTED, false);
        UiTheme.right(g, this.font, "超时 " + com.ziyete.jiuwei.client.JiuweiAiState.timeout + " 秒",
                cx + cw - 2, cy + 94, UiTheme.MUTED);

        g.drawString(this.font, "人设提示词", cx + 2, cy + 126, UiTheme.MUTED, false);
        UiTheme.right(g, this.font, "决定它的语气，别写太长", cx + cw - 2, cy + 126, UiTheme.MUTED);

        boolean saveHover = in(mx, my, cx + 2, cy + 158, 64, 16);
        UiTheme.button(g, this.font, cx + 2, cy + 158, 64, 16, "保存设置", saveHover, true);
        boolean testHover = in(mx, my, cx + 72, cy + 158, 64, 16);
        UiTheme.button(g, this.font, cx + 72, cy + 158, 64, 16, "测试接口", testHover, true);

        g.drawString(this.font, "密钥留空＝不改；测试结果看聊天框", cx + 142, cy + 162, UiTheme.MUTED, false);
        g.drawString(this.font, "保存写入 config/jiuwei-ai.properties，不用重启",
                cx + 2, cy + ch - 10, UiTheme.ACCENT, false);
    }

    /** 行囊页：上面是九尾行囊（20 格一页，等级越高页数越多），下面是玩家背包 + 护身黄格 */
    private void renderBag(GuiGraphics g, int cx, int cy, int cw, int ch, int mx, int my) {
        int level = JiuweiUiState.getBagLevel();
        int size = BagStore.size(level);
        int pages = Math.max(1, (size + BAG_SLOTS - 1) / BAG_SLOTS);
        this.bagPage = Math.max(0, Math.min(pages - 1, this.bagPage));

        g.drawString(this.font, "九尾行囊 · Lv." + level, cx + 2, cy, UiTheme.TEXT, false);

        // 右上：翻页（◀ 第 1/2 页 ▶）
        boolean prevHover = this.bagPage > 0 && in(mx, my, cx + cw - 78, cy - 1, 12, 11);
        boolean nextHover = this.bagPage < pages - 1 && in(mx, my, cx + cw - 12, cy - 1, 12, 11);
        g.drawString(this.font, "◀", cx + cw - 78, cy, prevHover ? UiTheme.ACCENT : UiTheme.MUTED, false);
        UiTheme.right(g, this.font, (this.bagPage + 1) + " / " + pages, cx + cw - 16, cy, UiTheme.MUTED);
        g.drawString(this.font, "▶", cx + cw - 12, cy, nextHover ? UiTheme.ACCENT : UiTheme.MUTED, false);

        // ---- 上：行囊 5×4（当前页）----
        int cols = 5;
        int gridX = cx + 2;
        int gridY = cy + 14;
        for (int i = 0; i < BAG_SLOTS; i++) {
            int gx = gridX + (i % cols) * (SLOT + 2);
            int gy = gridY + (i / cols) * (SLOT + 2);
            int index = this.bagPage * BAG_SLOTS + i;
            if (index >= size) {
                // 超过当前容量：画个空槽底，不放东西
                UiTheme.slot(g, gx, gy, SLOT, false, false);
                continue;
            }
            boolean sel = index == this.bagIndex;
            boolean hov = in(mx, my, gx, gy, SLOT, SLOT);
            UiTheme.slot(g, gx, gy, SLOT, sel, hov);
            ItemStack stack = JiuweiUiState.getBagSlot(index);
            if (!stack.isEmpty()) {
                g.renderItem(stack, gx + 2, gy + 2);
                g.renderItemDecorations(this.font, stack, gx + 2, gy + 2);
            }
        }

        // 行囊格右边的信息卡：选中格内容 + 操作说明
        int px = gridX + cols * (SLOT + 2) + 2;
        int pw = cx + cw - px - 2;
        UiTheme.card(g, px, gridY, pw, 86, true);
        ItemStack sel = JiuweiUiState.getBagSlot(this.bagIndex);
        if (sel.isEmpty()) {
            g.drawString(this.font, "空格子", px + 8, gridY + 8, UiTheme.MUTED, false);
            g.drawString(this.font, "点背包格子就能存进来", px + 8, gridY + 22, UiTheme.MUTED, false);
            g.drawString(this.font, "潜行点行囊格 = 存主手", px + 8, gridY + 34, UiTheme.MUTED, false);
        } else {
            g.renderItem(sel, px + 8, gridY + 8);
            g.drawString(this.font, clip(sel.getHoverName().getString(), pw - 34),
                    px + 30, gridY + 8, UiTheme.GOLD, false);
            g.drawString(this.font, "x" + sel.getCount(), px + 30, gridY + 20, UiTheme.MUTED, false);
            g.drawString(this.font, "左键：取出全部", px + 8, gridY + 36, UiTheme.TEXT, false);
            g.drawString(this.font, "右键：只取 1 个", px + 8, gridY + 48, UiTheme.TEXT, false);
            g.drawString(this.font, "潜行左键：存主手", px + 8, gridY + 60, UiTheme.TEXT, false);
        }
        int used = 0;
        for (int i = 0; i < size; i++) {
            if (!JiuweiUiState.getBagSlot(i).isEmpty()) {
                used++;
            }
        }
        g.drawString(this.font, used + " / " + size, px + 8, gridY + 74, UiTheme.MUTED, false);

        // ---- 中：玩家背包（和箱子一样的摆法，9 列居中）----
        g.drawString(this.font, "背包", cx + 2, cy + 104, UiTheme.TEXT, false);
        UiTheme.right(g, this.font, "点格子 = 存进行囊", cx + cw - 2, cy + 104, UiTheme.MUTED);

        int invX = cx + (cw - (9 * (SLOT + 2) - 2)) / 2;
        int invY = cy + 114;
        for (int i = 0; i < 27; i++) {
            int gx = invX + (i % 9) * (SLOT + 2);
            int gy = invY + (i / 9) * (SLOT + 2);
            boolean hov = in(mx, my, gx, gy, SLOT, SLOT);
            UiTheme.slot(g, gx, gy, SLOT, false, hov);
            ItemStack stack = JiuweiUiState.getInvSlot(i);
            if (!stack.isEmpty()) {
                g.renderItem(stack, gx + 2, gy + 2);
                g.renderItemDecorations(this.font, stack, gx + 2, gy + 2);
            }
        }
        int hotY = invY + 3 * (SLOT + 2) + 4;
        for (int i = 0; i < 9; i++) {
            int gx = invX + i * (SLOT + 2);
            boolean hov = in(mx, my, gx, hotY, SLOT, SLOT);
            UiTheme.slot(g, gx, hotY, SLOT, false, hov);
            ItemStack stack = JiuweiUiState.getInvSlot(27 + i);
            if (!stack.isEmpty()) {
                g.renderItem(stack, gx + 2, hotY + 2);
                g.renderItemDecorations(this.font, stack, gx + 2, hotY + 2);
            }
        }

        // ---- 下：护身黄格 + 升级按钮 ----
        int rowY = cy + 208;
        int secureSlots = Math.max(0, Math.min(3, level - 7));
        g.drawString(this.font, "护身黄格", cx + 2, rowY + 6, UiTheme.GOLD, false);
        for (int i = 0; i < 3; i++) {
            int gx = cx + 54 + i * (SLOT + 2);
            boolean unlocked = i < secureSlots;
            boolean hov = unlocked && in(mx, my, gx, rowY, SLOT, SLOT);
            UiTheme.slot(g, gx, rowY, SLOT, false, hov);
            if (!unlocked) {
                g.fill(gx, rowY, gx + SLOT, rowY + SLOT, 0x80101010);
                g.drawString(this.font, "锁", gx + 6, rowY + 6, UiTheme.MUTED, false);
                continue;
            }
            ItemStack stack = JiuweiUiState.getSecureSlot(i);
            if (!stack.isEmpty()) {
                g.renderItem(stack, gx + 2, rowY + 2);
                g.renderItemDecorations(this.font, stack, gx + 2, rowY + 2);
            }
        }

        boolean maxed = level >= BagStore.MAX_LEVEL;
        int btnX = cx + cw - 96;
        boolean upHover = !maxed && in(mx, my, btnX, rowY, 96, 18);
        UiTheme.button(g, this.font, btnX, rowY, 96, 18, maxed ? "行囊已满级" : "升级行囊", upHover, !maxed);
        String cost = BagStore.costText(level);
        g.drawString(this.font, clip((maxed ? "" : "下一级：") + cost, cw - 2),
                cx + 2, rowY + 22, maxed ? UiTheme.MUTED : UiTheme.ACCENT, false);
        g.drawString(this.font, "Shift+点背包格 = 放进黄格（死亡不掉落）",
                cx + 2, rowY + 34, UiTheme.MUTED, false);
    }

    /** 名字太长就按像素宽度截断 */
    private String clip(String text, int maxWidth) {
        if (this.font.width(text) <= maxWidth) {
            return text;
        }
        String t = text;
        while (t.length() > 1 && this.font.width(t + "…") > maxWidth) {
            t = t.substring(0, t.length() - 1);
        }
        return t + "…";
    }

    /** 待开放的四个伙伴：名字 / 标签 / 简介 / 详情若干行（详情为空就只显示简介） */
    private static final String[][] FORMS_SOON = {
            {"月澜", "蓝色 · 冰属性", "敬请期待",
             "被动：僵尸、骷髅不会主动攻击（除非玩家先打）",
             "被动：玩家受伤后，附近部分怪物帮玩家反击",
             "被动：就近范围夜视，夜间行动速度加快",
             "缺点：链接后不能飞行",
             "大技能：月坠",
             "小技能：吟唱治疗 / 蓄能突进 / 横扫突进"},
            {"炎宵", "赤色 · 炎属性", "敬请期待",
             "被动：史莱姆、岩浆史莱姆不会主动攻击",
             "被动：玩家受伤后，附近部分怪物帮玩家反击",
             "被动：就近范围夜视，免疫火焰与岩浆伤害",
             "被动：岩浆、火焰上的移动速度加快",
             "缺点：链接后不能飞行",
             "大技能：图腾空爆",
             "小技能：吟唱治疗 / 蓄能突进 / 炎爆（远程）"},
            {"珑修狐", "伊莫感谢", "敬请期待"},
            {"霜风狼", "伊莫感谢", "敬请期待"}
    };

    private static final int[][] FORMS_SOON_COLORS = {
            {0xFFC7DBFF, 0xFF5F82C9},
            {0xFFFFCF9E, 0xFFBE4E1A},
            {0xFFE6D4FF, 0xFF6D45C7},
            {0xFFD6F0FF, 0xFF36789F}
    };

    /** 形态头像贴图（顺序对齐 FORM_TOTAL）：冰九尾 / 紫夜 / 月澜 / 炎宵 / 珑修狐(无) / 霜风狼 */
    private static final net.minecraft.resources.ResourceLocation[] FORM_PORTRAITS = {
            new net.minecraft.resources.ResourceLocation("jiuwei", "textures/gui/portrait_ice.png"),
            new net.minecraft.resources.ResourceLocation("jiuwei", "textures/gui/portrait_purple.png"),
            new net.minecraft.resources.ResourceLocation("jiuwei", "textures/gui/portrait_moon.png"),
            new net.minecraft.resources.ResourceLocation("jiuwei", "textures/gui/portrait_flame.png"),
            null,
            new net.minecraft.resources.ResourceLocation("jiuwei", "textures/gui/portrait_frostwolf.png")
    };

    /** 六个伙伴：名字 / 属性 / 一句短标签 / 正文（简介、被动、缺点、技能） */
    private static final String[][] FORM_INFO = {
            {"冰九尾", "白 · 冰属性", "冰雪控场",
             "简介：雪原上的白尾九尾狐，链接后与玩家同体作战，主打冰雪控制与高速突进。",
             "被动：免疫冰冻伤害与冻结减速；细雪里能像游泳一样上浮。",
             "被动：站在雪 / 冰上移速 +45%，离开冰雪地形后白给速度 II 15 秒。",
             "被动：绑定即给夜视；九尾每 8 分钟白送一次不死图腾。",
             "被动：未链接时滑铲距离加成；链接时可飞行。",
             "技能：吟唱 / 冰锥 / 暴风雪 / 天罚 / 暴风雪·域（到技能页配装）。"},
            {"紫夜", "紫 · 雷属性", "雷电压制",
             "简介：紫金雷狐，链接后以雷电与麻痹压制战线，正面强攻型伙伴。",
             "被动：免疫雷电伤害，被雷劈到获得临时护体 + 力量。",
             "被动：走路麻痹周围 6 格内敌人（链接时）。",
             "被动：钓鱼上鱼速度 +75%（未链接时）。",
             "被动：绑定即给夜视；九尾每 8 分钟白送一次不死图腾。",
             "技能：吟唱 / 雷击 / 雷爆区（到技能页配装）。"},
            {"月澜", "蓝色 · 冰属性", "冰霜守夜",
             "简介：蓝色冰系伙伴，靠冰霜守夜稳住夜晚战线；未实装 · 敬请期待。",
             "被动：僵尸、骷髅不会主动攻击（除非玩家先动手）。",
             "被动：玩家受伤后，附近部分怪物帮玩家反击。",
             "被动：就近范围夜视，夜间行动速度加快。",
             "缺点：链接后不能飞行。",
             "技能：月坠 / 吟唱治疗 / 蓄能突进 / 横扫突进。"},
            {"炎宵", "赤色 · 炎属性", "火焰免疫",
             "简介：赤色炎系伙伴，能在岩浆地形上自由穿行；未实装 · 敬请期待。",
             "被动：史莱姆、岩浆史莱姆不会主动攻击。",
             "被动：玩家受伤后，附近部分怪物帮玩家反击。",
             "被动：就近范围夜视，免疫火焰与岩浆伤害。",
             "被动：岩浆、火焰上的移动速度加快。",
             "缺点：链接后不能飞行。",
             "技能：图腾空爆 / 吟唱治疗 / 蓄能突进 / 炎爆（远程）。"},
            {"珑修狐", "伊莫感谢", "设定未定",
             "简介：伊莫联动伙伴，设定还没定，先占个位。"},
            {"霜风狼", "伊莫感谢", "形象已定",
             "简介：粉白霜狼，粉毛白腿、头顶虹光刃，Q 回旋冰刃 / E 霜刺尾击 / X 冰封龙卷。",
             "被动：冰霜行者，移动时脚下 2 格半径的水面冻成霜冰；细雪里不会陷下去；免疫冰冻伤害与冻结。",
             "被动：疾跑 +30%（宠物态 +25%）；跳跃初速度加足，能跳 3 格高（可与原版跳跃提升叠加）；常驻夜视。",
             "被动：每 5 秒扫一圈 16 格内的野狼，85% 概率吸 1 只过来（青蓝项圈 + 名字「霜狼」，20 只封顶，超 60 格 10 秒解绑）。",
             "被动：狼群挨打时，攻击它的敌方生物/玩家会吃冷冻值；狼群会替你反击。",
             "救援：主人倒地且 16 格内没有敌人时，走到身边按和玩家一样的读秒把人拉起来。",
             "缺点：不能飞行；尾击 / 龙卷只在合体态能放。"}
    };

    /** 装扮页下半区正在查看哪个形态的简介，-1 = 跟随当前形态 */
    private int formDetail = -1;
    /** 装扮页简介 / 被动滚动偏移（像素） */
    private int formScroll = 0;

    /** 形态每页 2 个：冰九尾/紫夜 → 月澜/炎宵 → 珑修狐/霜风狼 */
    private int formPage = 0;
    /** 占位形态的详情页，-1 = 不在详情页 */
    private int soonDetail = -1;
    private static final int FORMS_PER_PAGE = 2;
    private static final int FORM_TOTAL = 2 + FORMS_SOON.length;

    private void renderDress(GuiGraphics g, int cx, int cy, int cw, int ch, int mx, int my) {
        if (this.soonDetail >= 0) {
            renderSoonDetail(g, cx, cy, cw, ch, mx, my);
            return;
        }

        int pages = (FORM_TOTAL + FORMS_PER_PAGE - 1) / FORMS_PER_PAGE;
        this.formPage = Math.max(0, Math.min(pages - 1, this.formPage));

        g.drawString(this.font, "形态 · 六个伙伴", cx + 2, cy, UiTheme.TEXT, false);
        // 右上翻页，和行囊页同一套样式
        boolean prevHover = this.formPage > 0 && in(mx, my, cx + cw - 78, cy - 1, 12, 11);
        boolean nextHover = this.formPage < pages - 1 && in(mx, my, cx + cw - 12, cy - 1, 12, 11);
        g.drawString(this.font, "◀", cx + cw - 78, cy, prevHover ? UiTheme.ACCENT : UiTheme.MUTED, false);
        UiTheme.right(g, this.font, (this.formPage + 1) + " / " + pages, cx + cw - 16, cy, UiTheme.MUTED);
        g.drawString(this.font, "▶", cx + cw - 12, cy, nextHover ? UiTheme.ACCENT : UiTheme.MUTED, false);

        int cur = JiuweiClientState.getVariant();
        int cardW = 122;
        for (int i = 0; i < FORMS_PER_PAGE; i++) {
            int idx = this.formPage * FORMS_PER_PAGE + i;
            if (idx >= FORM_TOTAL) {
                break;
            }
            int bx = cx + 2 + i * (cardW + 6);
            int by = cy + 14;
            boolean hov = in(mx, my, bx, by, cardW, 82);

            if (idx < 2) {
                boolean wolfOn = com.ziyete.jiuwei.client.SkillClientState.variant() == 2;
                boolean sel = !wolfOn && cur == idx;
                UiTheme.card(g, bx, by, cardW, 82, sel || hov);
                drawFormPortrait(g, bx + 6, by + 6, idx, idx == 0 ? 0xFFF2F6FF : 0xFFB98CFF,
                        idx == 0 ? 0xFFA9C6F0 : 0xFF6A3FB0, idx == 0 ? "冰" : "紫");
                g.drawString(this.font, FORM_INFO[idx][0], bx + 44, by + 8,
                        sel ? UiTheme.GOLD : UiTheme.TEXT, false);
                g.drawString(this.font, FORM_INFO[idx][1], bx + 44, by + 20, UiTheme.MUTED, false);
                g.drawString(this.font, clipText(FORM_INFO[idx][2], cardW - 48), bx + 44, by + 31,
                        UiTheme.ACCENT, false);
                g.drawString(this.font, sel ? "● 当前形态" : (wolfOn ? "○ 换回九尾" : "○ 点击切换"),
                        bx + 44, by + 62, sel ? UiTheme.OK : UiTheme.MUTED, false);
            } else {
                int[] col = FORMS_SOON_COLORS[(idx - 2) % FORMS_SOON_COLORS.length];
                boolean wolfOn = com.ziyete.jiuwei.client.SkillClientState.variant() == 2;
                // 霜风狼是真伙伴：右上角这颗星标"● 当前伙伴"；其余三个只是简介
                boolean sel = idx == 5 ? wolfOn : this.formDetail == idx;
                UiTheme.card(g, bx, by, cardW, 82, sel || hov);
                drawFormPortrait(g, bx + 6, by + 6, idx, col[0], col[1], FORM_INFO[idx][0].substring(0, 1));
                g.drawString(this.font, FORM_INFO[idx][0], bx + 44, by + 8,
                        sel || hov ? UiTheme.GOLD : UiTheme.TEXT, false);
                g.drawString(this.font, FORM_INFO[idx][1], bx + 44, by + 20, UiTheme.MUTED, false);
                g.drawString(this.font, clipText(FORM_INFO[idx][2], cardW - 48), bx + 44, by + 31,
                        UiTheme.ACCENT, false);
                if (idx == 5) {
                    g.drawString(this.font, wolfOn ? "● 当前伙伴" : "○ 换上霜风狼", bx + 44, by + 62,
                            wolfOn ? UiTheme.OK : UiTheme.ACCENT, false);
                } else {
                    g.drawString(this.font, this.formDetail == idx ? "● 正在查看" : "○ 查看详情",
                            bx + 44, by + 62, this.formDetail == idx ? UiTheme.OK : UiTheme.MUTED, false);
                }
            }
        }

        // 0.6.18：服装（YSM 预设）与冰弹属性两块已作废，下半区换成「简介 + 被动」，超出可滚动
        int detail = this.formDetail >= 0 ? this.formDetail : cur;
        g.drawString(this.font, "简介 · 被动（滚轮浏览）", cx + 2, cy + 102, UiTheme.TEXT, false);
        UiTheme.right(g, this.font, FORM_INFO[detail][0], cx + cw - 6, cy + 102, UiTheme.GOLD);

        int top = cy + 114;
        int viewH = Math.max(24, ch - 114 - 14);
        String[] lines = FORM_INFO[detail];
        java.util.List<String> rows = new java.util.ArrayList<>();
        java.util.List<Boolean> heads = new java.util.ArrayList<>();
        for (int i = 3; i < lines.length; i++) {
            wrapLine(lines[i], cw - 14, rows, heads);
        }
        int lineH = 12;
        int contentH = rows.size() * lineH + 4;
        int maxScroll = Math.max(0, contentH - viewH);
        if (this.formScroll > maxScroll) {
            this.formScroll = maxScroll;
        }
        if (this.formScroll < 0) {
            this.formScroll = 0;
        }

        g.fill(cx, top, cx + cw, top + viewH, 0x220E0818);
        g.enableScissor(cx, top, cx + cw - 6, top + viewH);
        int y = top + 3 - this.formScroll;
        for (int i = 0; i < rows.size(); i++) {
            String line = rows.get(i);
            if (y + lineH >= top && y <= top + viewH) {
                if (heads.get(i)) {
                    String key = line.length() >= 2 ? line.substring(0, 2) : "";
                    int keyColor = key.equals("简介") ? UiTheme.GOLD
                            : key.equals("被动") ? UiTheme.OK
                            : key.equals("缺点") ? 0xFFFF9AA4
                            : UiTheme.ACCENT;
                    g.drawString(this.font, key, cx + 4, y, keyColor, false);
                    g.drawString(this.font, line.substring(Math.min(2, line.length())),
                            cx + 4 + this.font.width(key), y, UiTheme.TEXT, false);
                } else {
                    g.drawString(this.font, line, cx + 12, y, UiTheme.TEXT, false);
                }
            }
            y += lineH;
        }
        g.disableScissor();

        if (maxScroll > 0) {
            int sx = cx + cw - 8;
            g.fill(sx, top, sx + 8, top + viewH, 0x442A1B4A);
            g.fill(sx, top, sx + 1, top + viewH, 0x66E8D9FF);
            // 上下三角直接拼像素块（↑↓ 字形在默认字体里常常是空白）
            int upCol = this.formScroll > 0 ? 0xFFFFE08A : 0xFF6A5C8A;
            g.fill(sx + 2, top + 3, sx + 6, top + 4, upCol);
            g.fill(sx + 3, top + 4, sx + 5, top + 5, upCol);
            int dnCol = this.formScroll < maxScroll ? 0xFFFFE08A : 0xFF6A5C8A;
            g.fill(sx + 2, top + viewH - 4, sx + 6, top + viewH - 3, dnCol);
            g.fill(sx + 3, top + viewH - 5, sx + 5, top + viewH - 4, dnCol);
            int trackTop = top + 8;
            int trackH = viewH - 16;
            int thumbH = Math.max(10, trackH * trackH / contentH);
            int thumbY = trackTop + (trackH - thumbH) * this.formScroll / maxScroll;
            g.fill(sx + 1, thumbY, sx + 7, thumbY + thumbH, 0xCCB98CFF);
            g.fill(sx + 1, thumbY, sx + 7, thumbY + 2, 0xFFE8D9FF);
        } else {
            this.formScroll = 0;
        }
    }

    /** 按像素宽度把一行拆成多行（中英混排逐字累加），续行缩进 8px */
    private void wrapLine(String text, int maxW, java.util.List<String> out, java.util.List<Boolean> heads) {
        if (text.isEmpty()) {
            out.add(text);
            heads.add(false);
            return;
        }
        StringBuilder sb = new StringBuilder();
        boolean first = true;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            int avail = maxW - (first ? 0 : 8);
            if (!sb.isEmpty() && this.font.width(sb.toString() + ch) > avail) {
                out.add(sb.toString());
                heads.add(first);
                first = false;
                sb.setLength(0);
            }
            sb.append(ch);
        }
        if (!sb.isEmpty()) {
            out.add(sb.toString());
            heads.add(first);
        }
    }

    /** 形态头像：有画好的贴图就贴图，没有（珑修狐）就用渐变底 + 首字兜底 */
    private void drawFormPortrait(GuiGraphics g, int x, int y, int idx, int c1, int c2, String glyph) {
        net.minecraft.resources.ResourceLocation tex = portraitOf(idx);
        if (tex != null) {
            g.fill(x - 1, y - 1, x + 33, y + 33, 0xFF2A1B4A);
            GuiScale.blit(g, tex, x, y, 32, 32, 0, 0, 128, 128, 128, 128);
            return;
        }
        g.fillGradient(x, y, x + 32, y + 32, c1, c2);
        g.fill(x, y, x + 32, y + 32, 0x22000000);
        g.drawString(this.font, glyph, x + 10, y + 11, 0xFF251436, false);
    }

    private static net.minecraft.resources.ResourceLocation portraitOf(int idx) {
        return idx >= 0 && idx < FORM_PORTRAITS.length ? FORM_PORTRAITS[idx] : null;
    }

    /** 占位形态的详情页：整块内容区换页显示，不再用悬停浮窗压住下面的服装区 */
    private void renderSoonDetail(GuiGraphics g, int cx, int cy, int cw, int ch, int mx, int my) {
        String[] form = FORMS_SOON[this.soonDetail];
        g.drawString(this.font, form[0] + " · " + form[1], cx + 2, cy, UiTheme.GOLD, false);
        UiTheme.right(g, this.font, "未实装 · 敬请期待", cx + cw - 2, cy, UiTheme.MUTED);

        java.util.List<String> lines = new java.util.ArrayList<>();
        for (int i = 3; i < form.length; i++) {
            lines.add(form[i]);
        }
        if (lines.isEmpty()) {
            lines.add("伊莫联动伙伴");
            lines.add("设定还没定，先占个位");
        }

        int y = cy + 24;
        for (String l : lines) {
            g.drawString(this.font, l, cx + 4, y, UiTheme.TEXT, false);
            y += 13;
        }

        boolean hov = in(mx, my, cx + 2, cy + ch - 20, 84, 16);
        UiTheme.button(g, this.font, cx + 2, cy + ch - 20, 84, 16, "← 返回形态", hov, true);
    }

    /** 锻造台（原版锻造台那套界面）：上面「锻造 / 升级」两个页签，三格 + 箭头 + 结果 */
    private void renderWeapon(GuiGraphics g, int cx, int cy, int cw, int ch, int mx, int my) {
        g.drawString(this.font, "锻造台 · 武器", cx + 2, cy, UiTheme.TEXT, false);
        UiTheme.right(g, this.font, "兼容 tacz 枪械", cx + cw - 2, cy, UiTheme.ACCENT);

        // 页签：锻造（材料）/ 升级（经验）
        String[] tabNames = {"锻造", "升级"};
        for (int i = 0; i < tabNames.length; i++) {
            int bx = cx + 2 + i * 50;
            boolean sel = this.weaponTab == i;
            boolean hover = in(mx, my, bx, cy + 12, 46, 14);
            UiTheme.button(g, this.font, bx, cy + 12, 46, 14, tabNames[i], hover || sel, true);
        }
        g.drawString(this.font, this.weaponTab == 0 ? "原版铁砧：左槽 + 材料槽 → 结果槽，背包直接可用"
                        : "经验或金币：不耗材料",
                cx + 108, cy + 15, UiTheme.MUTED, false);

        // 0.4.136：锻造页 = 原版铁砧容器（真格子、真背包、真经验），不再另开界面
        if (this.weaponTab == 0) {
            renderAnvilPage(g, cx, cy, cw, ch, mx, my);
            return;
        }

        ItemStack weapon = this.minecraft == null || this.minecraft.player == null
                ? ItemStack.EMPTY : this.minecraft.player.getMainHandItem();
        int level = WeaponUpgrade.getLevel(weapon);
        int cost = WeaponUpgrade.costToNext(level);
        int moneyCost = WeaponUpgrade.moneyCostToNext(level);
        int coins = com.ziyete.jiuwei.client.JiuweiClientState.getCoins();
        int xp = this.minecraft == null || this.minecraft.player == null ? 0 : this.minecraft.player.experienceLevel;
        int plates = WeaponUpgrade.forgePlates(level);
        int ingots = WeaponUpgrade.forgeIngots(level);
        int havePlates = countOf(com.ziyete.jiuwei.JiuweiMod.IRON_PLATE.get());
        int haveIngots = countOf(Items.IRON_INGOT);
        boolean creative = this.minecraft != null && this.minecraft.player != null
                && this.minecraft.player.getAbilities().instabuild;

        // 锻造台三格：基础（武器）+ 添加（材料）→ 结果（强化后的武器）
        int sy = cy + 36;
        UiTheme.card(g, cx + 2, sy - 8, cw - 4, 92, true);
        UiTheme.slot(g, cx + 8, sy, 26, false, false);
        if (!weapon.isEmpty()) {
            g.renderItem(weapon, cx + 10, sy + 2);
            g.renderItemDecorations(this.font, weapon, cx + 10, sy + 2);
        } else {
            g.drawString(this.font, "?", cx + 17, sy + 9, UiTheme.MUTED, false);
        }
        g.drawString(this.font, "+", cx + 40, sy + 9, UiTheme.MUTED, false);
        UiTheme.slot(g, cx + 52, sy, 26, false, false);
        if (this.weaponTab == 0) {
            g.renderItem(new ItemStack(com.ziyete.jiuwei.JiuweiMod.IRON_PLATE.get()), cx + 54, sy + 2);
            g.renderItemDecorations(this.font, new ItemStack(com.ziyete.jiuwei.JiuweiMod.IRON_PLATE.get()),
                    cx + 54, sy + 2);
            g.drawString(this.font, "片×" + plates, cx + 51, sy + 28, havePlates >= plates ? UiTheme.OK : UiTheme.MUTED, false);
            g.drawString(this.font, "锭×" + ingots, cx + 51, sy + 38, haveIngots >= ingots ? UiTheme.OK : UiTheme.MUTED, false);
        } else {
            g.renderItem(new ItemStack(Items.EXPERIENCE_BOTTLE), cx + 54, sy + 2);
            g.drawString(this.font, "×" + cost + "级", cx + 51, sy + 28, UiTheme.MUTED, false);
        }
        g.drawString(this.font, "→", cx + 84, sy + 9, UiTheme.MUTED, false);
        UiTheme.slot(g, cx + 96, sy, 26, false, false);
        if (!weapon.isEmpty()) {
            g.renderItem(weapon, cx + 98, sy + 2);
            g.renderItemDecorations(this.font, weapon, cx + 98, sy + 2);
            g.drawString(this.font, "+1", cx + 100, sy + 28, UiTheme.OK, false);
        }

        int tx = cx + 132;
        String weaponName = weapon.isEmpty() ? "主手没有武器" : weapon.getHoverName().getString();
        if (this.font.width(weaponName) > 122) {
            weaponName = this.font.plainSubstrByWidth(weaponName, 114) + "…";
        }
        g.drawString(this.font, weaponName, tx, sy - 1, weapon.isEmpty() ? UiTheme.DANGER : UiTheme.TEXT, false);
        g.drawString(this.font, level + " 级 · 伤害 ×" + String.format("%.2f",
                WeaponUpgrade.multiplier(level)), tx, sy + 12, UiTheme.GOLD, false);
        int baseAmmo = com.ziyete.jiuwei.item.TaczLink.baseAmmo(weapon);
        String magLine = "弹匣 " + (baseAmmo > 0 ? baseAmmo + " 发" : "—");
        int dummy = com.ziyete.jiuwei.item.TaczLink.dummyAmmo(weapon);
        if (dummy >= 0) {
            magLine += " · 备弹 " + dummy + "/" + com.ziyete.jiuwei.item.TaczLink.maxDummyAmmo(weapon);
        } else if (!weapon.isEmpty() && baseAmmo <= 0) {
            magLine = "弹匣 —（仅 tacz）";
        }
        g.drawString(this.font, magLine, tx, sy + 25, UiTheme.ACCENT, false);
        String costLine = this.weaponTab == 0
                ? "材料 铁片 " + havePlates + "/" + plates + " · 铁锭 " + haveIngots + "/" + ingots
                : "需要 " + cost + " 级经验 · 你有 " + xp + " 级";
        if (this.font.width(costLine) > 124) {
            costLine = this.weaponTab == 0
                    ? "铁片 " + havePlates + "/" + plates + " · 铁锭 " + haveIngots + "/" + ingots
                    : "需 " + cost + " 级 · 你有 " + xp + " 级";
        }
        boolean enough = this.weaponTab == 0
                ? (havePlates >= plates && haveIngots >= ingots)
                : xp >= cost;
        g.drawString(this.font, costLine, tx, sy + 38, (enough || creative) ? UiTheme.OK : UiTheme.MUTED, false);

        boolean can = !weapon.isEmpty() && (enough || creative);
        int btnW = cw - 4 - 132;
        if (this.weaponTab == 0) {
            boolean hov = in(mx, my, tx, sy + 54, btnW, 16);
            UiTheme.button(g, this.font, tx, sy + 54, btnW, 16,
                    "锻造（铁片 " + plates + " + 铁锭 " + ingots + "）", hov, can);
        } else {
            // 升级页留两条：吃等级经验 / 花金币（1000 起、翻倍、30000 封顶）
            int half = (btnW - 4) / 2;
            boolean hovXp = in(mx, my, tx, sy + 54, half, 16);
            boolean hovMoney = in(mx, my, tx + half + 4, sy + 54, half, 16);
            UiTheme.button(g, this.font, tx, sy + 54, half, 16,
                    "强化（" + cost + " 级经验）", hovXp, can);
            UiTheme.button(g, this.font, tx + half + 4, sy + 54, half, 16,
                    "金币（" + moneyCost + "）", hovMoney,
                    !weapon.isEmpty() && (coins >= moneyCost || creative));
        }

        // 成长曲线 + 三条路线的区别（面板加高后把这半页填满，别留一大块空地）
        int ly = cy + 132;
        UiTheme.card(g, cx + 2, ly, cw - 4, 84, false);
        g.drawString(this.font, "锻造：铁片 ×" + plates + "、铁锭 ×" + ingots + " → +1 级（不花经验）",
                cx + 8, ly + 6, UiTheme.TEXT, false);
        g.drawString(this.font, "升级：花 " + cost + " 级经验 → +1 级（不耗材料）", cx + 8, ly + 18, UiTheme.TEXT, false);
        g.drawString(this.font, "金币：花 " + moneyCost + " 金币 → +1 级（不耗经验、材料）",
                cx + 8, ly + 30, UiTheme.TEXT, false);
        g.drawString(this.font, "最高 " + WeaponUpgrade.MAX_LEVEL + " 级 · 1~" + WeaponUpgrade.STEADY_LEVEL
                + " 级每级 +30%，之后每级 +5%（伤害/弹匣）", cx + 8, ly + 42, UiTheme.ACCENT);
        g.drawString(this.font, "当前：" + level + " 级，伤害 ×" + String.format("%.2f", WeaponUpgrade.multiplier(level))
                + " · 下一级 ×" + String.format("%.2f", WeaponUpgrade.multiplier(level + 1)),
                cx + 8, ly + 54, UiTheme.GOLD, false);
        g.drawString(this.font, "金币 1000 起每级翻倍，30000 封顶（之后都是 30000）",
                cx + 8, ly + 66, UiTheme.MUTED, false);
        if (this.anvilPos == null) {
            g.drawString(this.font, "武器要拿在主手；材料不够就先去挖铁 / 找行商", cx + 2, cy + ch - 10, UiTheme.MUTED, false);
        }
    }

    // ===== 0.4.139 锻造页：服务端 AnvilMenu 结算，客户端只画 =====

    private static final byte ANVIL_INSERT_ALL = 0;
    private static final byte ANVIL_INSERT_ONE = 1;
    private static final byte ANVIL_TAKE_INPUT = 2;
    private static final byte ANVIL_TAKE_RESULT = 3;
    private static final byte ANVIL_RENAME = 4;
    private static final byte ANVIL_CLOSE = 5;
    private static final byte ANVIL_REQUEST = 6;

    private static final int A_SLOT = 18;

    private int aSlot0X(int cx) { return cx + 8; }
    private int aSlot1X(int cx) { return cx + 46; }
    private int aSlot2X(int cx) { return cx + 96; }
    private int aSlotY(int cy) { return cy + 52; }
    private int aInvY(int cy) { return cy + 94; }
    private int aHotY(int cy) { return cy + 94 + 3 * A_SLOT + 8; }

    /** 改名：输入框每变一次就往服务端发一次（服务端调 AnvilMenu.setItemName，按原版规则算代价） */
    private void sendAnvilRename(String name) {
        if (this.anvilNameSilent) {
            return;
        }
        JiuweiNetwork.sendAnvilAction(ANVIL_RENAME, 0, 0, name);
    }

    /** 面板槽位号（0/1 输入、2 结果、3..29 主背包、30..38 快捷栏）→ 要显示的物品 */
    private ItemStack anvilStackAt(int slot) {
        if (slot == 0) {
            return com.ziyete.jiuwei.client.JiuweiAnvilState.slot0;
        }
        if (slot == 1) {
            return com.ziyete.jiuwei.client.JiuweiAnvilState.slot1;
        }
        if (slot == 2) {
            return com.ziyete.jiuwei.client.JiuweiAnvilState.slot2;
        }
        if (this.minecraft == null || this.minecraft.player == null) {
            return ItemStack.EMPTY;
        }
        int invIdx = slot >= 30 ? slot - 30 : 9 + (slot - 3);
        return this.minecraft.player.getInventory().getItem(invIdx);
    }

    /** 鼠标落在哪个槽位上：0/1 输入，2 结果，3..38 玩家背包（和原版 AnvilMenu 的槽位顺序一致） */
    private int anvilSlotAt(int mx, int my, int cx, int cy) {
        int sy = aSlotY(cy);
        if (in(mx, my, aSlot0X(cx), sy, A_SLOT, A_SLOT)) return 0;
        if (in(mx, my, aSlot1X(cx), sy, A_SLOT, A_SLOT)) return 1;
        if (in(mx, my, aSlot2X(cx), sy, A_SLOT, A_SLOT)) return 2;
        int gy = aInvY(cy);
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 9; c++) {
                if (in(mx, my, cx + 2 + c * A_SLOT, gy + r * A_SLOT, A_SLOT, A_SLOT)) {
                    return 3 + r * 9 + c;
                }
            }
        }
        int hy = aHotY(cy);
        for (int c = 0; c < 9; c++) {
            if (in(mx, my, cx + 2 + c * A_SLOT, hy, A_SLOT, A_SLOT)) {
                return 30 + c;
            }
        }
        return -1;
    }

    /**
     * 锻造页点击：
     * 背包格 · 左键 = 整叠加进左槽/材料槽，右键 = 只放 1 个；
     * 左槽/材料槽 · 点一下 = 拿回背包；结果槽 · 点一下 = 取走（服务端按原版扣经验、消耗材料）。
     */
    private void anvilClick(int slot, int button) {
        if (slot >= 3) {
            int invIdx = slot >= 30 ? slot - 30 : 9 + (slot - 3);
            JiuweiNetwork.sendAnvilAction(button == 1 ? ANVIL_INSERT_ONE : ANVIL_INSERT_ALL, invIdx, 0, "");
        } else if (slot == 2) {
            JiuweiNetwork.sendAnvilAction(ANVIL_TAKE_RESULT, 0, 0, "");
        } else {
            JiuweiNetwork.sendAnvilAction(ANVIL_TAKE_INPUT, slot, 0, "");
        }
    }

    private void drawAnvilItem(GuiGraphics g, int slot, int x, int y) {
        ItemStack s = anvilStackAt(slot);
        if (s.isEmpty()) {
            return;
        }
        g.renderItem(s, x + 1, y + 1);
        g.renderItemDecorations(this.font, s, x + 1, y + 1);
    }

    /** 锻造页：原版铁砧的格子 + 改名框 + 玩家背包，全画在面板里，风格和面板一致 */
    private void renderAnvilPage(GuiGraphics g, int cx, int cy, int cw, int ch, int mx, int my) {
        // ---- 名字行（输入框是真正的控件，放在下面 addRenderableWidget 里）----
        g.drawString(this.font, "名字", cx + 2, cy + 32, UiTheme.MUTED, false);
        ItemStack in0 = com.ziyete.jiuwei.client.JiuweiAnvilState.slot0;
        if (this.anvilNameBox != null && !this.anvilNameBox.isFocused()) {
            String cur = com.ziyete.jiuwei.client.JiuweiAnvilState.name;
            if (cur == null) {
                cur = "";
            }
            if (!cur.equals(this.anvilNameBox.getValue())) {
                this.anvilNameSilent = true;
                this.anvilNameBox.setValue(cur);
                this.anvilNameSilent = false;
            }
        }

        // ---- 三格：武器 / 书 → 材料 → 结果 ----
        int sy = aSlotY(cy);
        UiTheme.slot(g, aSlot0X(cx), sy, A_SLOT, false, in(mx, my, aSlot0X(cx), sy, A_SLOT, A_SLOT));
        drawAnvilItem(g, 0, aSlot0X(cx), sy);
        if (in0.isEmpty()) {
            g.drawString(this.font, "?", aSlot0X(cx) + 6, sy + 6, UiTheme.MUTED, false);
        }
        g.drawString(this.font, "+", cx + 30, sy + 6, UiTheme.MUTED, false);
        UiTheme.slot(g, aSlot1X(cx), sy, A_SLOT, false, in(mx, my, aSlot1X(cx), sy, A_SLOT, A_SLOT));
        drawAnvilItem(g, 1, aSlot1X(cx), sy);
        g.drawString(this.font, "→", cx + 68, sy + 6, UiTheme.MUTED, false);
        boolean resultHover = in(mx, my, aSlot2X(cx), sy, A_SLOT, A_SLOT);
        UiTheme.slot(g, aSlot2X(cx), sy, A_SLOT, false, resultHover);
        drawAnvilItem(g, 2, aSlot2X(cx), sy);

        // ---- 右侧信息：左槽物品 / 结果 / 这次要扣多少经验 ----
        int tx = cx + 120;
        int maxW = Math.max(80, cx + cw - 6 - tx);
        String nm = in0.isEmpty() ? "左槽空着" : in0.getHoverName().getString();
        if (this.font.width(nm) > maxW) {
            nm = this.font.plainSubstrByWidth(nm, maxW - 8) + "…";
        }
        g.drawString(this.font, nm, tx, sy - 1, in0.isEmpty() ? UiTheme.MUTED : UiTheme.TEXT, false);
        ItemStack out = com.ziyete.jiuwei.client.JiuweiAnvilState.slot2;
        String outName = out.isEmpty() ? "结果：—（左槽放东西、右槽放材料/同名物品）"
                : "结果：" + out.getHoverName().getString();
        if (this.font.width(outName) > maxW) {
            outName = this.font.plainSubstrByWidth(outName, maxW - 8) + "…";
        }
        g.drawString(this.font, outName, tx, sy + 11, out.isEmpty() ? UiTheme.MUTED : UiTheme.OK, false);
        // 扣除经验：取走结果要扣的等级（原版铁砧代价），不够就红字提示
        int costNow = com.ziyete.jiuwei.client.JiuweiAnvilState.cost;
        int xpNow = this.minecraft == null || this.minecraft.player == null ? 0 : this.minecraft.player.experienceLevel;
        boolean creative = this.minecraft != null && this.minecraft.player != null
                && this.minecraft.player.getAbilities().instabuild;
        String costText;
        int costColor;
        if (costNow <= 0) {
            costText = "扣除经验：—（还没结果）";
            costColor = UiTheme.MUTED;
        } else if (creative) {
            costText = "扣除经验：" + costNow + " 级（创造不扣）";
            costColor = UiTheme.ACCENT;
        } else if (xpNow < costNow) {
            costText = "扣除经验：" + costNow + " 级 · 你只有 " + xpNow + " 级（不够）";
            costColor = UiTheme.DANGER;
        } else {
            costText = "扣除经验：" + costNow + " 级 · 你有 " + xpNow + " 级 · 剩 " + (xpNow - costNow);
            costColor = UiTheme.GOLD;
        }
        if (this.font.width(costText) > maxW) {
            costText = this.font.plainSubstrByWidth(costText, maxW - 8) + "…";
        }
        g.drawString(this.font, costText, tx, sy + 23, costColor, false);

        // ---- 玩家背包（解锁原版铁砧下面那半块，可拖、可点、可 Shift 快速移动）----
        g.drawString(this.font, "背包", cx + 2, aInvY(cy) - 10, UiTheme.MUTED, false);
        int gy = aInvY(cy);
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 9; c++) {
                int sx = cx + 2 + c * A_SLOT;
                int yy = gy + r * A_SLOT;
                boolean hov = in(mx, my, sx, yy, A_SLOT, A_SLOT);
                UiTheme.slot(g, sx, yy, A_SLOT, false, hov);
                drawAnvilItem(g, 3 + r * 9 + c, sx, yy);
            }
        }
        int hy = aHotY(cy);
        for (int c = 0; c < 9; c++) {
            int sx = cx + 2 + c * A_SLOT;
            boolean hov = in(mx, my, sx, hy, A_SLOT, A_SLOT);
            UiTheme.slot(g, sx, hy, A_SLOT, false, hov);
            drawAnvilItem(g, 30 + c, sx, hy);
        }

        // ---- 底部提示（0.4.141：原来那颗「锻造 +1 级」按钮按你要求去掉，材料升级走「升级」页签）----
        int ly = hy + A_SLOT + 6;
        g.drawString(this.font, "背包格左键 = 放进左槽/材料槽，右键 = 只放 1 个；左槽点一下拿回背包",
                cx + 2, ly, UiTheme.MUTED, false);
        g.drawString(this.font, "结果槽点一下 = 取走成品（原版规则：扣经验、消耗材料、修耐久/合附魔/改名）",
                cx + 2, ly + 10, UiTheme.MUTED, false);

        int hovSlot = anvilSlotAt(mx, my, cx, cy);
        if (hovSlot >= 0) {
            ItemStack hs = anvilStackAt(hovSlot);
            if (!hs.isEmpty()) {
                g.renderTooltip(this.font, hs, mx, my);
            }
        }
    }

    @Override
    public void removed() {
        super.removed();
        // 关面板：让服务端把锻造台引擎里剩下的物品还给玩家（不再有容器，也不会递归）
        JiuweiNetwork.sendAnvilAction(ANVIL_CLOSE, 0, 0, "");
    }

    private int countOf(net.minecraft.world.item.Item item) {        if (this.minecraft == null || this.minecraft.player == null || item == null) {
            return 0;
        }
        int n = 0;
        for (int i = 0; i < this.minecraft.player.getInventory().getContainerSize(); i++) {
            ItemStack stack = this.minecraft.player.getInventory().getItem(i);
            if (stack.is(item)) {
                n += stack.getCount();
            }
        }
        return n;
    }

    private void renderSkill(GuiGraphics g, int cx, int cy, int cw, int ch, int mx, int my) {
        int variant = com.ziyete.jiuwei.client.SkillClientState.variant();
        int accent = variant == 1 ? 0xFFB36CFF : 0xFF5CC8FF;

        // 0.6.18：服务端把激活结果回来了 -> 收掉长按进度，顺手给个点击音
        int learnDone = com.ziyete.jiuwei.client.SkillClientState.consumeLearnResult();
        if (learnDone >= 0) {
            if (this.holdSkill == learnDone) {
                this.holdSkill = -1;
            }
            playClickSound();
        }
        // 按着的过程中把鼠标移出条目 / 切页签，一律作废（松手由 mouseReleased 处理）
        // 这里不看 mouseHandler.isLeftPressed()：GUI 里那个状态不可靠，会把进度条一帧就抹掉
        if (this.holdSkill >= 0) {
            int[] poolNow = com.ziyete.jiuwei.skill.SkillDefs.pool(variant);
            int rowY = -1;
            for (int i = 0; i < poolNow.length; i++) {
                if (poolNow[i] == this.holdSkill) {
                    rowY = cy + 54 + i * 30;
                }
            }
            boolean stillOn = rowY >= 0 && in(mx, my, cx + 2, rowY, cw - 4, 28);
            if (!stillOn) {
                this.holdSkill = -1;
                JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.SkillLearnPacket(1, 0, 0));
            }
        }

        g.drawString(this.font, "技能装配", cx + 2, cy, UiTheme.TEXT, false);
        UiTheme.right(g, this.font, variant == 1 ? "紫夜 · 3 选 2" : "冰九尾 · 3 选 2",
                cx + cw - 2, cy, accent);

        // ---- 两个小技能槽（Q / E）----
        int slotW = (cw - 4 - 6) / 2;
        for (int slot = 0; slot < 2; slot++) {
            int sx = cx + 2 + slot * (slotW + 6);
            int sy = cy + 14;
            boolean sel = this.equipSel == slot;
            UiTheme.card(g, sx, sy, slotW, 34, sel);
            if (sel) {
                // 选中那一格加一圈亮边，明确"下一池技能装这里"
                g.fill(sx, sy, sx + slotW, sy + 1, accent);
                g.fill(sx, sy + 33, sx + slotW, sy + 34, accent);
                g.fill(sx, sy, sx + 1, sy + 34, accent);
                g.fill(sx + slotW - 1, sy, sx + slotW, sy + 34, accent);
            }
            int skill = com.ziyete.jiuwei.client.SkillClientState.equipped(slot);
            drawSkillIcon(g, variant, skill, sx + 4, sy + 3, 28);
            g.drawString(this.font, com.ziyete.jiuwei.skill.SkillDefs.skillName(variant, skill),
                    sx + 36, sy + 8, UiTheme.TEXT, false);
            UiTheme.chip(g, this.font, sx + 36, sy + 20, (slot == 0 ? "Q" : "E") + " 键", accent);
        }

        // ---- 技能池：点一下就装到选中的槽；区域技能要先长按 2 秒激活 ----
        int[] pool = com.ziyete.jiuwei.skill.SkillDefs.pool(variant);
        for (int i = 0; i < pool.length; i++) {
            int id = pool[i];
            int ry = cy + 54 + i * 30;
            boolean hov = in(mx, my, cx + 2, ry, cw - 4, 28);
            boolean used = com.ziyete.jiuwei.client.SkillClientState.equipped(0) == id
                    || com.ziyete.jiuwei.client.SkillClientState.equipped(1) == id;
            boolean needLearn = com.ziyete.jiuwei.skill.SkillDefs.requiresLearn(variant, id);
            boolean locked = needLearn && !com.ziyete.jiuwei.client.SkillClientState.isActivated(id);
            float prog = this.holdSkill == id
                    ? Math.min(1.0F, (System.currentTimeMillis() - this.holdStartMs) / 2000.0F) : 0.0F;
            UiTheme.card(g, cx + 2, ry, cw - 4, 28, hov);
            // 已装在某个槽里的条目亮一点，提示"已经在用"
            g.fill(cx + 3, ry + 27, cx + cw - 3, ry + 28, used ? accent : 0x00000000);
            drawSkillIcon(g, variant, id, cx + 5, ry + 2, 24);
            if (locked) {
                // 未激活：图标压暗，一眼看出这格现在装不上
                g.fill(cx + 5, ry + 2, cx + 29, ry + 26, 0x78000000);
            }
            // 名称只占一行，长说明挪到悬浮提示（原来那行会横穿整个界面）
            g.drawString(this.font, com.ziyete.jiuwei.skill.SkillDefs.skillName(variant, id),
                    cx + 33, ry + 10, locked ? UiTheme.MUTED : UiTheme.TEXT, false);
            if (locked) {
                String hint = this.holdSkill == id
                        ? String.format("%.1f", prog * 2.0F) + "s / 2s"
                        : "未激活";
                UiTheme.right(g, this.font, hint, cx + cw - 8, ry + 10, UiTheme.GOLD);
            } else {
                UiTheme.right(g, this.font, used ? "已装备" : "点此装配",
                        cx + cw - 8, ry + 10, used ? accent : UiTheme.GOLD);
            }
            if (this.holdSkill == id) {
                // 长按进度条：条目底边 4px，先铺暗槽再盖亮的（细了看不见，所以加粗）
                g.fill(cx + 3, ry + 23, cx + cw - 3, ry + 27, 0x50000000);
                int w = (int) ((cw - 6) * prog);
                g.fill(cx + 3, ry + 23, cx + 3 + w, ry + 27, accent);
            }
        }

        int infoY = cy + 54 + pool.length * 30 + 4;
        g.drawString(this.font, "点 Q / E 槽选中，再点技能装进去（两槽不能重复）",
                cx + 2, infoY, UiTheme.MUTED, false);
        g.drawString(this.font, "区域技能悬浮看说明，按住左键 2 秒激活（花 "
                + com.ziyete.jiuwei.skill.SkillDefs.LEARN_COST_LEVEL + " 级经验）",
                cx + 2, infoY + 12, UiTheme.GOLD, false);
        g.drawString(this.font, "大技能：" + com.ziyete.jiuwei.skill.SkillDefs.ultName(variant)
                + "（未链接也能放）", cx + 2, cy + ch - 10, UiTheme.GOLD, false);

        // ---- 悬浮提示：原版 tooltip 那种小字框（技能名 + 状态 + 说明逐行）----
        for (int i = 0; i < pool.length; i++) {
            int ry = cy + 54 + i * 30;
            if (!in(mx, my, cx + 2, ry, cw - 4, 28)) {
                continue;
            }
            int id = pool[i];
            java.util.List<Component> lines = new java.util.ArrayList<>();
            lines.add(Component.literal(com.ziyete.jiuwei.skill.SkillDefs.skillName(variant, id))
                    .withStyle(net.minecraft.ChatFormatting.WHITE));
            if (com.ziyete.jiuwei.skill.SkillDefs.requiresLearn(variant, id)) {
                lines.add(com.ziyete.jiuwei.client.SkillClientState.isActivated(id)
                        ? Component.literal("已激活").withStyle(net.minecraft.ChatFormatting.AQUA)
                        : Component.literal("未激活 · 按住左键 2 秒 + "
                        + com.ziyete.jiuwei.skill.SkillDefs.LEARN_COST_LEVEL + " 级经验")
                        .withStyle(net.minecraft.ChatFormatting.GOLD));
            }
            for (String part : com.ziyete.jiuwei.skill.SkillDefs.skillDesc(variant, id).split("；")) {
                if (!part.isBlank()) {
                    lines.add(Component.literal(part.trim())
                            .withStyle(net.minecraft.ChatFormatting.GRAY));
                }
            }
            g.renderTooltip(this.font, lines, java.util.Optional.empty(), mx, my);
            break;
        }
    }

    /** 点技能槽 / 池条目时的点击音 */
    private void playClickSound() {
        if (this.minecraft != null && this.minecraft.player != null) {
            this.minecraft.player.playSound(net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK.value(),
                    0.6F, 1.0F);
        }
    }

    /** 复活栏是否铺开（点"全员复活"卡片切换，整条收起） */
    private boolean reviveBarOpen;

    /** 头像栏名单：队里除自己以外的人，按名字顺序，最多给 8 个后端截前 4 */
    private java.util.List<String> reviveMateNames() {
        java.util.List<String> all = new java.util.ArrayList<>();
        for (String name : com.ziyete.jiuwei.client.SquadClientState.members()) {
            if (this.minecraft != null && this.minecraft.player != null
                    && name.equals(this.minecraft.player.getGameProfile().getName())) {
                continue;
            }
            all.add(name);
        }
        return all;
    }

    /** 画 32×32 方头像（取皮肤贴图 8,8 起那 8×8 的脸区，放大到 32） */
    private void drawPlayerHead(GuiGraphics g, int x, int y, int size, String name) {
        net.minecraft.resources.ResourceLocation tex = null;
        if (this.minecraft != null && this.minecraft.getConnection() != null) {
            net.minecraft.client.multiplayer.PlayerInfo info = this.minecraft.getConnection().getPlayerInfo(name);
            if (info != null) {
                tex = info.getSkinLocation();
            }
        }
        if (tex == null) {
            java.util.UUID id = java.util.UUID.nameUUIDFromBytes(("OfflinePlayer:" + name)
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            tex = net.minecraft.client.resources.DefaultPlayerSkin.getDefaultSkin(id);
        }
        g.blit(tex, x, y, size, size, 8.0F, 8.0F, 8, 8, 64, 64);
    }

    /** 面板里画技能池图标（直接读 HUD 那套 32×32 贴图） */
    private void drawSkillIcon(GuiGraphics g, int variant, int skill, int x, int y, int size) {
        net.minecraft.resources.ResourceLocation icon = switch (skill) {
            case 0 -> new net.minecraft.resources.ResourceLocation("jiuwei", "textures/gui/skill/chant.png");
            case 1 -> new net.minecraft.resources.ResourceLocation("jiuwei", "textures/gui/skill/blizzard.png");
            case 2 -> new net.minecraft.resources.ResourceLocation("jiuwei", "textures/gui/skill/icecone.png");
            case 3 -> new net.minecraft.resources.ResourceLocation("jiuwei", "textures/gui/skill/shock.png");
            case 4 -> new net.minecraft.resources.ResourceLocation("jiuwei", "textures/gui/skill/blizzard.png");
            case 5 -> new net.minecraft.resources.ResourceLocation("jiuwei", "textures/gui/skill/shock.png");
            default -> new net.minecraft.resources.ResourceLocation("jiuwei",
                    variant == 1 ? "textures/gui/skill/smite.png" : "textures/gui/skill/bigcone.png");
        };
        GuiScale.blit(g, icon, x, y, size, size, 0, 0, 32, 32, 32, 32);
    }

    // ===== 商店 =====

    /** 主界面三档商品行：y 相对 cy，高 26，宽 cw-4 */
    private static final int SHOP_ROW_Y = 26;
    private static final int SHOP_ROW_STEP = 34;
    private static final int SHOP_ROW_H = 26;
    /** 目录/配件列表：每行高 20，间隔 22，一页 7 行 */
    private static final int LIST_Y = 26;
    private static final int LIST_STEP = 22;
    private static final int LIST_H = 19;
    private static final int LIST_ROWS = 7;
    private static final net.minecraft.resources.ResourceLocation C_SHOP_ICON =
            new net.minecraft.resources.ResourceLocation("jiuwei", "textures/item/tacz_crate.png");

    /** 0 = 主界面，1 = 枪械目录，2 = 主手改装，3 = 附魔书目录 */
    private int shopView = 0;
    private int shopPage = 0;
    /** 附魔书目录选中那一页的列表（枚举名 / 显示名 / 说明） */
    private static final String[][] BOOK_ENTRIES = buildBookEntries();

    private static String[][] buildBookEntries() {
        com.ziyete.jiuwei.item.UpgradeBookItem.Kind[] kinds =
                com.ziyete.jiuwei.item.UpgradeBookItem.all();
        String[][] rows = new String[kinds.length + 23][];
        for (int i = 0; i < kinds.length; i++) {
            rows[i] = new String[]{kinds[i].name(), kinds[i].display, kinds[i].desc,
                    String.valueOf(com.ziyete.jiuwei.economy.Wallet.BOOK_COST)};
        }
        // Q: 开头的是原版附魔书（附到装备上；放原版铁砧上也能贴过去）
        rows[kinds.length] = new String[]{"Q:SMELT", "熔炼", "原版附魔书 · 附到镐：挖矿直接掉熔炼产物", "1500"};
        rows[kinds.length + 1] = new String[]{"Q:SALVO", "齐射", "原版附魔书 · 附到 RPG：1-3 级打出 2/3/4 发", "3000"};
        rows[kinds.length + 2] = new String[]{"Q:EXPLOSIVE", "爆炸弹药", "原版附魔书 · 附到狙击枪/手枪/加特林：命中点炸开榴弹", "3000"};
        // V: 开头的是「精确等级」原版附魔书：铁砧上按书上写死的等级贴，不会被 3 级封顶砍掉
        String[] roman = {"I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};
        for (int i = 0; i < 3; i++) {
            int lv = i + 1;
            rows[kinds.length + 3 + i] = new String[]{"V:EFFICIENCY:" + lv, "效率 " + roman[i],
                    "原版附魔书 · 附到镐/斧/铲：挖掘速度更快（" + lv + " 级）", String.valueOf(1000 + i * 750)};
        }
        for (int i = 0; i < 10; i++) {
            int lv = i + 1;
            rows[kinds.length + 6 + i] = new String[]{"V:FORTUNE:" + lv, "时运 " + roman[i],
                    "原版附魔书 · 附到镐/斧/铲：挖矿掉落变多（" + lv + " 级）", String.valueOf(lv * 1000)};
        }
        rows[kinds.length + 16] = new String[]{"V:AREA", "范围破坏",
                "原版附魔书 · 附到镐/斧/铲：一次挖 3×3（潜行关闭）", "3000"};
        // 辐射两本：防毒按等级 3000~15000，防毒修复 5000/8000
        String[] guardPrice = {"3000", "6000", "10000", "15000"};
        String[] guardSec = {"60", "120", "180", "240"};
        for (int i = 0; i < 4; i++) {
            rows[kinds.length + 17 + i] = new String[]{"V:RADGUARD:" + (i + 1), "防毒 " + roman[i],
                    "九尾附魔书 · 附到头盔：挡 " + guardSec[i] + " 秒辐射（时长耗尽头盔报废）",
                    guardPrice[i]};
        }
        rows[kinds.length + 21] = new String[]{"V:RADREPAIR:1", "防毒修复 I",
                "九尾附魔书 · 附到头盔：在辐射圈外每 5 秒回 1 秒防护", "5000"};
        rows[kinds.length + 22] = new String[]{"V:RADREPAIR:2", "防毒修复 II",
                "九尾附魔书 · 附到头盔：在辐射圈外每 3 秒回 1 秒防护", "8000"};
        return rows;
    }

    private void renderShop(GuiGraphics g, int cx, int cy, int cw, int ch, int mx, int my) {
        if (this.shopView == 0) {
            renderShopMain(g, cx, cy, cw, ch, mx, my);
        } else if (this.shopView == 4) {
            renderRadShop(g, cx, cy, cw, ch, mx, my);
        } else {
            renderShopList(g, cx, cy, cw, ch, mx, my);
        }
    }

    /** 辐射补给子页：三个商品 + 返回，入口在商店主页底部那条按钮上 */
    private void renderRadShop(GuiGraphics g, int cx, int cy, int cw, int ch, int mx, int my) {
        g.drawString(this.font, "辐射补给", cx + 2, cy, UiTheme.TEXT, false);
        g.drawString(this.font, "补给兵同款价目 · 点一下直接买", cx + 2 + this.font.width("辐射补给") + 8,
                cy + 1, UiTheme.MUTED, false);
        boolean backHov = in(mx, my, cx + cw - 52, cy - 3, 50, 14);
        UiTheme.button(g, this.font, cx + cw - 52, cy - 3, 50, 14, "返回", backHov, true);

        String[] names = {"普通防毒头盔", "高级防毒头盔", "抗辐射药 ×4"};
        String[] descs = {"铁头盔 · 防毒 II（120 秒）+ 保护 II",
                "钻石头盔 · 防毒 IV（240 秒）+ 保护 IV + 耐久 III",
                "每粒吃下 +60 秒防护，可堆叠 64"};
        String[] prices = {"$4500", "$8000", "$4000"};
        int[] costs = {4500, 8000, 4000};
        int coins = JiuweiClientState.getCoins();
        for (int i = 0; i < names.length; i++) {
            int by = cy + SHOP_ROW_Y + i * SHOP_ROW_STEP;
            boolean hov = in(mx, my, cx + 2, by, cw - 4, SHOP_ROW_H);
            g.fill(cx + 2, by, cx + cw - 2, by + SHOP_ROW_H, hov ? 0x66401F7A : 0x33200F3A);
            g.fill(cx + 2, by, cx + cw - 2, by + 1, 0x886A45C8);
            g.drawString(this.font, names[i], cx + 8, by + 4,
                    coins >= costs[i] ? UiTheme.TEXT : UiTheme.MUTED, false);
            g.drawString(this.font, descs[i], cx + 8, by + 15, UiTheme.MUTED, false);
            int pw = this.font.width(prices[i]) + 14;
            UiTheme.button(g, this.font, cx + cw - pw - 8, by + 5, pw, 16,
                    prices[i], hov, coins >= costs[i]);
        }
        g.drawString(this.font, "补给兵原地价：头盔 $4500 / 高级 $8000 · 药 $4000（4 粒）",
                cx + 2, cy + ch - 12, UiTheme.MUTED, false);
    }

    private void renderShopMain(GuiGraphics g, int cx, int cy, int cw, int ch, int mx, int my) {
        if (this.minecraft != null && this.minecraft.getResourceManager()
                .getResource(C_SHOP_ICON).isPresent()) {
            g.blit(C_SHOP_ICON, cx + 2, cy - 3, 0, 0, 16, 16, 16, 16);
        }
        g.drawString(this.font, "武器商店", cx + 22, cy, UiTheme.TEXT, false);
        UiTheme.right(g, this.font, "$" + JiuweiClientState.getCoins(), cx + cw - 2, cy, UiTheme.GOLD);

        int gunCount = JiuweiClientState.getShopKind() == 0 ? JiuweiClientState.getShopEntries().size() : 0;
        String[] titles = {"随机枪械", "枪械目录", "主手改装 · 配件", "附魔书 · 指定一本", "找回九尾蛋"};
        String[] prices = {"$700", "$5000 / 把", "$500 / 件", "$2500 / 本", "$1000 / 枚"};
        String[] hints = {
                "随机抽一把枪，自带 1~10 级强化 + 1~3 个随机附魔",
                "直读 tacz 枪包" + (gunCount > 0 ? "（" + gunCount + " 把）" : "") + "，白板枪 · 加特林 $9500",
                "给主手那把枪装配件，装一个算一件 $500",
                "九尾铭刻书随便挑：呼吸回甲 / 越战越勇 / 免死符 等",
                "蛋丢了（扔掉 / 被清 / 掉虚空）在这儿补一枚"
        };
        for (int i = 0; i < titles.length; i++) {
            // 第 5 行"找回九尾蛋"：已经绑了九尾 / 背包里有蛋 / 地上还有蛋 -> 这一格不出现
            if (i == 4 && !JiuweiClientState.isEggRestock()) {
                continue;
            }
            int by = cy + SHOP_ROW_Y + i * SHOP_ROW_STEP;
            boolean hov = in(mx, my, cx + 2, by, cw - 4, SHOP_ROW_H);
            g.fill(cx + 2, by, cx + cw - 2, by + SHOP_ROW_H, hov ? 0x66401F7A : 0x33200F3A);
            g.fill(cx + 2, by, cx + cw - 2, by + 1, 0x886A45C8);
            g.drawString(this.font, titles[i], cx + 8, by + 4, UiTheme.TEXT, false);
            g.drawString(this.font, hints[i], cx + 8, by + 15, UiTheme.MUTED, false);
            int cost = i == 0 ? 700 : (i == 1 ? 5000 : (i == 2 ? 500 : (i == 3 ? 2500 : com.ziyete.jiuwei.economy.Shop.EGG_COST)));
            int pw = this.font.width(prices[i]) + 14;
            UiTheme.button(g, this.font, cx + cw - pw - 8, by + 5, pw, 16,
                    prices[i], hov, JiuweiClientState.getCoins() >= cost);
        }

        // ---- 撤离：两个并排卡片，紧贴"最后一行真正显示的商品"下面 ----
        // 0.6.76：以前写死 5*STEP，找回蛋那一行隐藏时中间会空出一格，看着像撤离被挤下去了
        int visibleRows = JiuweiClientState.isEggRestock() ? 5 : 4;
        int evacY = cy + SHOP_ROW_Y + visibleRows * SHOP_ROW_STEP;
        int halfW = (cw - 6) / 2;
        int coins = JiuweiClientState.getCoins();
        evacCard(g, cx + 2, evacY, halfW, "立即撤离", "$35000", "直传 · 余额 1:5 折经验",
                in(mx, my, cx + 2, evacY, halfW, SHOP_ROW_H), coins >= 35000, 0xFF66CCFF);
        evacCard(g, cx + 4 + halfW, evacY, halfW, "紧急撤离", "$11000", "据点 · 45 秒倒计时",
                in(mx, my, cx + 4 + halfW, evacY, halfW, SHOP_ROW_H), coins >= 11000, 0xFFFFC04D);

        // ---- 绿色信号枪 / 全员复活：两个并排卡片，只在行商这里卖 ----
        int flareY = evacY + SHOP_ROW_STEP;
        boolean flareRoom = flareY + SHOP_ROW_H < cy + ch - 44;   // 别压到底部那两行说明
        if (flareRoom) {
            boolean curHov = in(mx, my, cx + 4 + halfW, flareY, halfW, SHOP_ROW_H);
            evacCard(g, cx + 2, flareY, halfW, "绿色信号枪", "$11000", "不限量 · 长按 2 秒全员复活",
                    in(mx, my, cx + 2, flareY, halfW, SHOP_ROW_H), coins >= 11000, 0xFF3FBF6A);
            evacCard(g, cx + 4 + halfW, flareY, halfW, "全员复活", "$11000", "点一下铺开队友头像",
                    curHov, coins >= 11000, 0xFF9BE870);
            // 点"全员复活"铺开一排方头像：点谁拉谁（$15000/人），整条收起
            if (this.reviveBarOpen) {
                int headY = flareY + SHOP_ROW_STEP;
                java.util.List<String> mates = reviveMateNames();
                if (!mates.isEmpty() && headY + 36 < cy + ch - 30) {
                    g.drawString(this.font, "点头像拉起（$15000/人 · 不能买自己）", cx + 2, headY, UiTheme.MUTED, false);
                    int hx = cx + 2;
                    int hy = headY + 11;
                    for (int i = 0; i < Math.min(4, mates.size()); i++) {
                        boolean hhov = in(mx, my, hx, hy, 32, 32);
                        g.fill(hx - 1, hy - 1, hx + 33, hy + 33, hhov ? 0x66401F7A : 0x33200F3A);
                        g.fill(hx - 1, hy - 1, hx + 33, hy, 0x886A45C8);
                        drawPlayerHead(g, hx, hy, 32, mates.get(i));
                        // 右下角压价
                        String tag = "$15k";
                        int tw = this.font.width(tag);
                        g.fill(hx + 32 - tw - 3, hy + 32 - 9, hx + 32, hy + 32, 0xCC000000);
                        g.drawString(this.font, tag, hx + 32 - tw - 2, hy + 32 - 9, UiTheme.GOLD, false);
                        hx += 36;
                    }
                    if (mates.size() > 4) {
                        g.drawString(this.font, "+" + (mates.size() - 4), hx, hy + 12, UiTheme.MUTED, false);
                    }
                }
            }
        }

        g.drawString(this.font, "撤离：1 经济 = 5 经验 · 扣 5% 损耗 · 圈 12 格 45 秒",
                cx + 2, cy + ch - 22, UiTheme.MUTED, false);
        // 辐射补给入口：放在底部，点进去是三个辐射商品的子页
        int radY = cy + ch - 40;
        boolean radHov = in(mx, my, cx + 2, radY, cw - 4, 16);
        UiTheme.button(g, this.font, cx + 2, radY, cw - 4, 16,
                "☢ 辐射补给 · 防毒头盔 / 抗辐射药", radHov, true);
        g.drawString(this.font, "命中敌对生物 +$10 · 击杀按血量再给一笔",
                cx + 2, cy + ch - 10, UiTheme.GOLD, false);
    }

    /** 撤离卡片：标题 + 价格 + 一行说明，底边高亮条区分两个选项 */
    private void evacCard(GuiGraphics g, int x, int y, int w, String title, String price,
                          String hint, boolean hover, boolean affordable, int accent) {
        g.fill(x, y, x + w, y + SHOP_ROW_H, hover ? 0x66401F7A : 0x33200F3A);
        g.fill(x, y, x + w, y + 1, accent);
        g.drawString(this.font, title, x + 6, y + 4, affordable ? UiTheme.TEXT : UiTheme.MUTED, false);
        UiTheme.right(g, this.font, price, x + w - 6, y + 4, affordable ? UiTheme.GOLD : UiTheme.MUTED);
        g.drawString(this.font, hint, x + 6, y + 15, UiTheme.MUTED, false);
    }

    /**
     * 枪械列表右侧按钮的价格：加特林（minigun / gatling / m134）$9500，其它白板枪 $5000。
     * 口径必须跟服务端 economy.Shop.buyGun 一致，否则按钮上写 $5000、点下去扣 $9500，
     * 或者余额 6000 的玩家按钮亮着却被服务端拒掉。
     * 这里只按字符串判，不加载 TaczShop，避免客户端多一条硬依赖。
     */
    private static int gunPrice(String gunId) {
        String low = gunId == null ? "" : gunId.toLowerCase(java.util.Locale.ROOT);
        return (low.contains("minigun") || low.contains("gatling") || low.contains("m134")) ? 9500 : 5000;
    }

    private void renderShopList(GuiGraphics g, int cx, int cy, int cw, int ch, int mx, int my) {
        boolean bookMode = this.shopView == 3;
        java.util.List<String[]> entries = bookMode
                ? java.util.Arrays.asList(BOOK_ENTRIES)
                : JiuweiClientState.getShopEntries();
        boolean gunMode = this.shopView == 1;
        int pages = Math.max(1, (entries.size() + LIST_ROWS - 1) / LIST_ROWS);
        if (this.shopPage >= pages) {
            this.shopPage = pages - 1;
        }
        String head = bookMode ? "附魔书目录" : (gunMode ? "枪械目录" : "主手改装");
        g.drawString(this.font, head, cx + 2, cy, UiTheme.TEXT, false);
        String sub = bookMode ? "价格见右侧 · 点一下直接买"
                : prettyTitle(JiuweiClientState.getShopTitle());
        g.drawString(this.font, sub, cx + 2 + this.font.width(head) + 8, cy + 1, UiTheme.MUTED, false);
        boolean backHov = in(mx, my, cx + cw - 52, cy - 3, 50, 14);
        UiTheme.button(g, this.font, cx + cw - 52, cy - 3, 50, 14, "返回", backHov, true);

        if (entries.isEmpty()) {
            g.drawString(this.font, bookMode ? "书目录为空"
                            : (gunMode ? "没读到 tacz 枪包" : "主手不是 tacz 枪，或者没有可用配件"),
                    cx + 2, cy + LIST_Y + 4, UiTheme.DANGER, false);
            return;
        }

        java.util.List<String> installed = JiuweiClientState.getShopInstalled();
        int from = this.shopPage * LIST_ROWS;
        for (int row = 0; row < LIST_ROWS; row++) {
            int idx = from + row;
            if (idx >= entries.size()) {
                break;
            }
            String[] e = entries.get(idx);
            int by = cy + LIST_Y + row * LIST_STEP;
            boolean hov = in(mx, my, cx + 2, by, cw - 4, LIST_H);
            g.fill(cx + 2, by, cx + cw - 2, by + LIST_H, hov ? 0x66401F7A : 0x33200F3A);
            g.fill(cx + 2, by, cx + cw - 2, by + 1, 0x886A45C8);
            String name = bookMode ? e[1] : itemName(gunMode, e[0], e[1]);
            int nameColor = UiTheme.TEXT;
            String tag = "";
            if (bookMode) {
                tag = "";
            } else if (gunMode) {
                tag = "槽 " + e[2];
            } else {
                boolean isOn = installed.contains(e[0]);
                tag = isOn ? "已装" : slotLabel(e[2]);
                if (isOn) {
                    nameColor = UiTheme.OK;
                }
            }
            int btnW = 52;
            // 0.4.191：价格按枪 ID 算，加特林 $9500，其它 $5000（与服务端 Shop.buyGun 同口径）
            String btn = bookMode ? ("$" + e[3])
                    : (gunMode ? ("$" + gunPrice(e[0]))
                    : (installed.contains(e[0]) ? "已装" : "$500"));
            int nameRight = cx + cw - btnW - 16;
            String cut = this.font.plainSubstrByWidth(name, Math.max(30, nameRight - (cx + 8)));
            g.drawString(this.font, cut, cx + 8, by + 4, nameColor, false);
            if (!tag.isEmpty()) {
                UiTheme.right(g, this.font, tag, nameRight, by + 4, UiTheme.MUTED);
            }
            int listCost = gunMode ? gunPrice(e[0]) : 500;
            boolean enabled = bookMode
                    ? JiuweiClientState.getCoins() >= Integer.parseInt(e[3])
                    : JiuweiClientState.getCoins() >= listCost
                    && !(!gunMode && installed.contains(e[0]));
            boolean btnHov = in(mx, my, cx + cw - btnW - 6, by + 2, btnW, LIST_H - 4);
            UiTheme.button(g, this.font, cx + cw - btnW - 6, by + 2, btnW, LIST_H - 4,
                    btn, btnHov, enabled);
        }

        String pageText = (this.shopPage + 1) + "/" + pages;
        g.drawString(this.font, pageText, cx + 2, cy + ch - 14, UiTheme.MUTED, false);
        UiTheme.button(g, this.font, cx + 40, cy + ch - 18, 44, 14, "上一页",
                in(mx, my, cx + 40, cy + ch - 18, 44, 14), this.shopPage > 0);
        UiTheme.button(g, this.font, cx + 88, cy + ch - 18, 44, 14, "下一页",
                in(mx, my, cx + 88, cy + ch - 18, 44, 14), this.shopPage < pages - 1);
        if (bookMode) {
            g.drawString(this.font, "买回来右键就能铭刻，铭刻后永久生效",
                    cx + 140, cy + ch - 13, UiTheme.GOLD, false);
        } else {
            UiTheme.button(g, this.font, cx + cw - 84, cy + ch - 18, 78, 14, "重读枪包",
                    in(mx, my, cx + cw - 84, cy + ch - 18, 78, 14), true);
            g.drawString(this.font, gunMode ? "白板枪：买回来配件槽全空，改装另算"
                            : "点配件直接装上，每件扣 $500",
                    cx + 140, cy + ch - 13, UiTheme.GOLD, false);
        }
    }

    private static String slotLabel(String slot) {
        if (slot == null) {
            return "";
        }
        return switch (slot) {
            case "SCOPE" -> "瞄具";
            case "MUZZLE" -> "枪口";
            case "STOCK" -> "枪托";
            case "GRIP" -> "握把";
            case "LASER" -> "镭射";
            case "EXTENDED_MAG" -> "弹匣";
            default -> slot;
        };
    }

    // ===== 交互 =====

    private static boolean in(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    /** 页签可见性：「连杀」只在装了 Killstreaks 时出现；「优化」常驻（里面还带内存清理） */
    private static Tab[] visibleTabs() {
        boolean has = com.ziyete.jiuwei.compat.KillstreakCompat.installed();
        if (has) {
            return Tab.values();
        }
        java.util.List<Tab> list = new java.util.ArrayList<>();
        for (Tab t : Tab.values()) {
            if (t != Tab.STREAK) {
                list.add(t);
            }
        }
        return list.toArray(new Tab[0]);
    }

    // ===== 铭刻页（可滚动）=====

    /** 铭刻页一项：名称 / 效果摘要（顺序 = ArmorPlates 位序 0..12） */
    private static final String[][] MARK_INFO = {
            {"呼吸回甲", "脱战 5 秒后每 1 秒回满一格护甲板"},
            {"快速救援", "救队友只要 2 秒（普通 5 秒）"},
            {"快速挖掘", "挖掘速度大幅提升"},
            {"快手", "换弹 / 进食速度更快"},
            {"重型护甲", "护甲板 +1 块（最多 6 块，可叠 Lv3）"},
            {"氧气瓶", "水下氧气消耗减慢 75%"},
            {"豚游", "水面 / 水下游泳速度提升"},
            {"破甲疾", "打护甲板 / 换弹 / 进食不再减速"},
            {"耐饥腹", "饥饿值消耗减少 60%"},
            {"免死符", "免疫一次必死伤害，保留 10 点生命（90 秒冷却）"},
            {"速离战", "脱战 2.5 秒就能回血 / 回甲"},
            {"越战越勇", "30 秒内击杀 3 只：回血 + 3 秒加速"},
            {"生命上限", "生命上限 +50%"}
    };
    private static final int[] MARK_BITS = {
            com.ziyete.jiuwei.link.ArmorPlates.BIT_BREATH,
            com.ziyete.jiuwei.link.ArmorPlates.BIT_QUICK_RESCUE,
            com.ziyete.jiuwei.link.ArmorPlates.BIT_QUICK_MINING,
            com.ziyete.jiuwei.link.ArmorPlates.BIT_QUICK_HAND,
            com.ziyete.jiuwei.link.ArmorPlates.BIT_HEAVY,
            com.ziyete.jiuwei.link.ArmorPlates.BIT_OXYGEN,
            com.ziyete.jiuwei.link.ArmorPlates.BIT_SWIM,
            com.ziyete.jiuwei.link.ArmorPlates.BIT_BREAKFREE,
            com.ziyete.jiuwei.link.ArmorPlates.BIT_HUNGER,
            com.ziyete.jiuwei.link.ArmorPlates.BIT_LASTSTAND,
            com.ziyete.jiuwei.link.ArmorPlates.BIT_QUICKEXIT,
            com.ziyete.jiuwei.link.ArmorPlates.BIT_FERVOR,
            com.ziyete.jiuwei.link.ArmorPlates.BIT_MAX_HEALTH
    };
    private static final net.minecraft.resources.ResourceLocation MARK_SHEET =
            new net.minecraft.resources.ResourceLocation("jiuwei", "textures/gui/marks.png");
    private static final int MARK_ROW_H = 28;
    private static final int MARK_COLS = 2;
    /** 铭刻页滚动偏移（像素） */
    private int markScroll = 0;

    /** 截断到 maxW 宽（font.width 计），超出补 … */
    private String clipText(String text, int maxW) {
        if (this.font.width(text) <= maxW) {
            return text;
        }
        String s = text;
        while (s.length() > 1 && this.font.width(s + "…") > maxW) {
            s = s.substring(0, s.length() - 1);
        }
        return s + "…";
    }

    private void renderMarks(GuiGraphics g, int cx, int cy, int cw, int ch, int mx, int my) {
        int owned = com.ziyete.jiuwei.client.JiuweiClientState.markCount();
        g.drawString(this.font, "铭刻 " + owned + "/13", cx + 2, cy - 2, UiTheme.ACCENT, false);
        g.drawString(this.font, "滚轮浏览 · 已拥有亮、未铭刻灰", cx + 68, cy - 1, UiTheme.MUTED, false);

        int top = cy + 14;
        int viewH = ch - 20;
        int cellW = (cw - 10) / MARK_COLS;
        int rows = (MARK_INFO.length + MARK_COLS - 1) / MARK_COLS;
        int contentH = rows * MARK_ROW_H;
        int maxScroll = Math.max(0, contentH - viewH);
        if (this.markScroll > maxScroll) {
            this.markScroll = maxScroll;
        }
        if (this.markScroll < 0) {
            this.markScroll = 0;
        }

        // 滚动裁剪：内容区只在框内出现
        g.enableScissor(cx, top, cx + cw - 6, top + viewH);
        for (int i = 0; i < MARK_INFO.length; i++) {
            int col = i % MARK_COLS;
            int row = i / MARK_COLS;
            int x = cx + col * (cellW + 6);
            int y = top + row * MARK_ROW_H - this.markScroll;
            if (y + MARK_ROW_H < top || y > top + viewH) {
                continue;
            }
            boolean has = com.ziyete.jiuwei.client.JiuweiClientState.hasMark(MARK_BITS[i]);
            int lv = com.ziyete.jiuwei.client.JiuweiClientState.markLevel(MARK_BITS[i]);

            // 行底
            g.fill(x, y, x + cellW, y + MARK_ROW_H - 2, has ? 0x33170F2A : 0x1A0E0818);
            g.fill(x, y, x + cellW, y + 1, has ? UiTheme.BORDER_SOFT : 0x334B3A6E);

            // 图标 16×16（图集 4×4，每格 32）
            int u = (i % 4) * 32;
            int v = (i / 4) * 32;
            GuiScale.blit(g, MARK_SHEET, x + 3, y + 3, 16, 16, u, v, 32, 32, 128, 128);
            if (!has) {
                g.fill(x + 3, y + 3, x + 19, y + 19, 0x99000000);
            }

            int tx = x + 23;
            int tw = cellW - 26;
            g.drawString(this.font, clipText(MARK_INFO[i][0], tw - (has ? 30 : 0)),
                    tx, y + 2, has ? UiTheme.TEXT : UiTheme.MUTED, false);
            if (has) {
                String lvText = lv > 1 ? "Lv" + lv : "✓";
                UiTheme.right(g, this.font, lvText, x + cellW - 4, y + 2, UiTheme.GOLD);
            }
            g.drawString(this.font, clipText(MARK_INFO[i][1], tw - 4), tx, y + 12,
                    has ? UiTheme.MUTED : 0xFF5F5570, false);
        }
        g.disableScissor();

        // 滚动条（内容超出才画）
        if (maxScroll > 0) {
            int sx = cx + cw - 4;
            g.fill(sx, top, sx + 3, top + viewH, 0x552A1B4A);
            int thumbH = Math.max(12, viewH * viewH / contentH);
            int thumbY = top + (viewH - thumbH) * this.markScroll / maxScroll;
            g.fill(sx, thumbY, sx + 3, thumbY + thumbH, UiTheme.BORDER);
        } else {
            this.markScroll = 0;
        }
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        if (this.tab == Tab.DRESS && this.soonDetail < 0 && !this.shopOnly) {
            int x = x0();
            int y = y0();
            int cx = x + 76;
            int cy = y + 36;
            int cw = 258;
            int ch = H - 50;
            if (in((int) mx, (int) my, cx, cy + 114, cw, ch - 128)) {
                this.formScroll -= (int) Math.round(delta * 12);
                return true;
            }
        }
        if (this.tab == Tab.MARK && !this.shopOnly) {
            int x = x0();
            int y = y0();
            int cx = x + 76;
            int cy = y + 36;
            int cw = 258;
            int ch = H - 50;
            if (in((int) mx, (int) my, cx, cy + 14, cw, ch - 20)) {
                this.markScroll -= (int) Math.round(delta * MARK_ROW_H);
                return true;
            }
        }
        return super.mouseScrolled(mx, my, delta);
    }

    private void renderStreak(GuiGraphics g, int cx, int cy, int cw, int ch, int mx, int my) {
        g.drawString(this.font, "连杀装载", cx + 2, cy - 2, UiTheme.ACCENT, false);
        g.drawString(this.font, "第三方模组 Killstreaks · 三个槽位", cx + 60, cy - 1, UiTheme.MUTED, false);

        if (!com.ziyete.jiuwei.compat.KillstreakCompat.installed()) {
            g.drawString(this.font, "未检测到 killstreakcod，这一页只在装了连杀模组时出现",
                    cx + 2, cy + 22, UiTheme.MUTED, false);
            return;
        }

        String[] slots = StreakLoadoutScreen.cachedSlots();
        g.drawString(this.font, "当前装载", cx + 2, cy + 18, UiTheme.MUTED, false);
        for (int i = 0; i < 3; i++) {
            String name = slots[i] == null || slots[i].isEmpty()
                    ? "（空）"
                    : com.ziyete.jiuwei.compat.KillstreakCompat.rewardName(slots[i]);
            g.drawString(this.font, (i + 1) + "  " + name, cx + 2, cy + 34 + i * 14,
                    slots[i] == null || slots[i].isEmpty() ? UiTheme.MUTED : UiTheme.TEXT, false);
        }

        boolean hov = in(mx, my, cx + 2, cy + 92, 96, 16);
        UiTheme.button(g, this.font, cx + 2, cy + 92, 96, 16, "打开装载界面", hov, true);

        g.drawString(this.font, "补给商人：单击补给 · 按住右键 2 秒开这一页", cx + 2, cy + 116, UiTheme.MUTED, false);
        g.drawString(this.font, "放连杀：按 U 开连杀轮盘，点一下放出选中槽（不再按 3/4/5）",
                cx + 2, cy + 128, UiTheme.TEXT, false);
    }

    /**
     * 优化页下半块：内存清理（照 Mem Reduct 的信息面板做，但只做我们有权限做的两件事
     * ——清 Java 堆、把进程工作集还给系统）。
     */
    private void renderMemoryBlock(GuiGraphics g, int cx, int y, int cw, int mx, int my) {
        g.fill(cx + 2, y + 2, cx + cw - 2, y + 3, 0x66A78BFA);
        g.drawString(this.font, "内存优化", cx + 2, y + 8, UiTheme.ACCENT, false);
        g.drawString(this.font, "清 Java 堆 + 本进程工作集", cx + 54, y + 9, UiTheme.MUTED, false);

        String stat = com.ziyete.jiuwei.client.MemoryOptimizer.statLine();
        g.drawString(this.font, stat, cx + 2, y + 22, UiTheme.TEXT, false);

        int pct = com.ziyete.jiuwei.client.MemoryOptimizer.heapPercent();
        int barW = cw - 6;
        g.fill(cx + 2, y + 36, cx + 2 + barW, y + 44, 0x55200A38);
        g.fill(cx + 2, y + 36, cx + 2 + Math.max(0, barW * pct / 100), y + 44,
                pct >= 85 ? UiTheme.DANGER : (pct >= 65 ? UiTheme.GOLD : UiTheme.OK));
        String pctText = "堆占用 " + pct + "%";
        g.drawString(this.font, pctText, cx + cw - 2 - this.font.width(pctText), y + 46,
                pct >= 85 ? UiTheme.DANGER : UiTheme.MUTED, false);

        boolean on = com.ziyete.jiuwei.client.MemoryOptimizer.autoOn();
        boolean h1 = in(mx, my, cx + 2, y + 62, 96, 16);
        boolean h2 = in(mx, my, cx + 102, y + 62, 96, 16);
        UiTheme.button(g, this.font, cx + 2, y + 62, 96, 16, "立即优化", h1, true);
        UiTheme.button(g, this.font, cx + 102, y + 62, 96, 16, on ? "关自动清理" : "开自动清理", h2, true);

        g.drawString(this.font, "自动清理：" + (on ? "开" : "关")
                        + "（堆 ≥ " + com.ziyete.jiuwei.client.MemoryOptimizer.threshold() + "% 且满 60 秒才动）",
                cx + 2, y + 82, on ? UiTheme.OK : UiTheme.MUTED, false);

        String last = com.ziyete.jiuwei.client.MemoryOptimizer.lastReport();
        g.drawString(this.font, last.isEmpty() ? "上次：还没清理过" : "上次：" + last,
                cx + 2, y + 94, last.isEmpty() ? UiTheme.MUTED : UiTheme.GOLD, false);
        g.drawString(this.font, "系统「备用列表」清理要管理员权限，模组不做；想更彻底可同时开 Mem Reduct",
                cx + 2, y + 106, UiTheme.MUTED, false);
    }

    private void renderCompat(GuiGraphics g, int cx, int cy, int cw, int ch, int mx, int my) {
        g.drawString(this.font, "优化", cx + 2, cy - 2, UiTheme.ACCENT, false);
        g.drawString(this.font, "连杀模组性能 · 内存清理", cx + 28, cy - 1, UiTheme.MUTED, false);

        boolean installed = com.ziyete.jiuwei.compat.KillstreakCompat.installed();
        g.drawString(this.font, "Killstreaks：" + (installed ? "已安装" : "未安装"),
                cx + 2, cy + 14, installed ? UiTheme.OK : UiTheme.MUTED, false);

        if (installed) {
            boolean on = com.ziyete.jiuwei.compat.KillstreakAutoTune.enabled();
            g.drawString(this.font, "自动优化：" + (on ? "开" : "关"), cx + 96, cy + 14,
                    on ? UiTheme.OK : UiTheme.MUTED, false);
            g.drawString(this.font, com.ziyete.jiuwei.compat.KillstreakAutoTune.describeConfig(),
                    cx + 2, cy + 28, UiTheme.TEXT, false);

            boolean h1 = in(mx, my, cx + 2, cy + 44, 96, 16);
            boolean h2 = in(mx, my, cx + 102, cy + 44, 96, 16);
            UiTheme.button(g, this.font, cx + 2, cy + 44, 96, 16, on ? "关闭自动优化" : "开启自动优化", h1, true);
            UiTheme.button(g, this.font, cx + 102, cy + 44, 96, 16, "还原全部改动", h2, true);

            boolean h3 = in(mx, my, cx + 2, cy + 62, 96, 16);
            boolean h4 = in(mx, my, cx + 102, cy + 62, 96, 16);
            UiTheme.button(g, this.font, cx + 2, cy + 62, 96, 16, "重置按键", h3, true);
            UiTheme.button(g, this.font, cx + 102, cy + 62, 96, 16, "还原我的按键", h4, true);

            g.drawString(this.font, "按键：连杀槽三键 + MGB + 终端 解绑 · 奖励轮盘已解绑 · 切武器 Y · 热诱弹 H",
                    cx + 2, cy + 82, UiTheme.TEXT, false);
            g.drawString(this.font, "连杀统一由九尾 U 键轮盘放出；配置与资源包要重启客户端才生效",
                    cx + 2, cy + 94, UiTheme.MUTED, false);
        } else {
            g.drawString(this.font, "未装 killstreakcod：连杀相关项自动隐藏，只剩内存清理",
                    cx + 2, cy + 28, UiTheme.MUTED, false);
        }

        renderMemoryBlock(g, cx, cy + 112, cw, mx, my);
    }

    /** 面板里点按钮后把兼容层返回的几行结果丢到聊天栏 */
    private void chat(String text) {
        if (this.minecraft != null && this.minecraft.player != null) {
            this.minecraft.player.displayClientMessage(Component.literal(text), false);
        }
    }

    // ===== 队伍页 =====

    /** 32 格内、还没在一起玩的玩家，按距离从近到远排 */
    static java.util.List<net.minecraft.client.player.AbstractClientPlayer> nearbyPlayers() {
        java.util.List<net.minecraft.client.player.AbstractClientPlayer> out = new java.util.ArrayList<>();
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            return out;
        }
        java.util.List<String> members = com.ziyete.jiuwei.client.SquadClientState.members();
        for (net.minecraft.client.player.AbstractClientPlayer p : mc.level.players()) {
            if (p == mc.player || p.isInvisibleTo(mc.player)) {
                continue;
            }
            if (p.distanceTo(mc.player) > com.ziyete.jiuwei.link.SquadTeams.INVITE_RANGE) {
                continue;
            }
            boolean already = false;
            for (String m : members) {
                if (m.equalsIgnoreCase(p.getName().getString())) {
                    already = true;
                    break;
                }
            }
            if (already) {
                continue;
            }
            out.add(p);
        }
        out.sort(java.util.Comparator.comparingDouble(p -> p.distanceTo(mc.player))); // 近的排前面
        return out;
    }

    private void renderSquad(GuiGraphics g, int cx, int cy, int cw, int ch, int mx, int my) {
        net.minecraft.client.Minecraft mc = this.minecraft;
        if (mc == null) {
            return;
        }
        String myName = mc.player == null ? "" : mc.player.getName().getString();
        int y = cy + 2;

        // 收到的邀请：最上面一条横幅 + 同意 / 拒绝
        String inv = com.ziyete.jiuwei.client.SquadClientState.inviteFrom();
        if (!inv.isEmpty()) {
            g.fill(cx + 2, y, cx + cw - 2, y + 16, 0xCC12324A);
            g.fill(cx + 2, y, cx + cw - 2, y + 1, UiTheme.ACCENT);
            g.drawString(this.font, inv + " 邀请你加入队伍（剩 "
                    + com.ziyete.jiuwei.client.SquadClientState.inviteSeconds() + " 秒）",
                    cx + 6, y + 4, UiTheme.ACCENT, false);
            boolean h1 = in(mx, my, cx + cw - 92, y + 2, 40, 12);
            boolean h2 = in(mx, my, cx + cw - 46, y + 2, 40, 12);
            UiTheme.button(g, this.font, cx + cw - 92, y + 2, 40, 12, "同意", h1, true);
            UiTheme.button(g, this.font, cx + cw - 46, y + 2, 40, 12, "拒绝", h2, true);
            y += 22;
        }

        boolean has = com.ziyete.jiuwei.client.SquadClientState.hasSquad();
        String leader = com.ziyete.jiuwei.client.SquadClientState.leader();
        g.drawString(this.font, "我的队伍", cx + 2, y, UiTheme.TEXT, false);
        g.drawString(this.font, has ? (com.ziyete.jiuwei.client.SquadClientState.members().size()
                        + "/" + com.ziyete.jiuwei.client.SquadClientState.max()) : "未加入",
                cx + cw - 40, y, UiTheme.MUTED, false);
        y += 15;

        boolean canKick = mc.player != null
                && (com.ziyete.jiuwei.client.SquadClientState.isLeader(myName) || mc.player.hasPermissions(2));

        if (!has) {
            g.drawString(this.font, "还没队伍：下面挑一个人点邀请，对方同意后自动成队", cx + 2, y, UiTheme.MUTED, false);
            y += 16;
        } else {
            java.util.List<String> members = com.ziyete.jiuwei.client.SquadClientState.members();
            int rows = Math.min(8, members.size());
            for (int i = 0; i < rows; i++) {
                String n = members.get(i);
                int ry = y + i * 15;
                boolean isL = n.equalsIgnoreCase(leader);
                g.drawString(this.font, (isL ? "★ " : "· ") + n, cx + 4, ry,
                        isL ? UiTheme.OK : UiTheme.TEXT, false);
                if (canKick && !isL) {
                    boolean hover = in(mx, my, cx + cw - 34, ry - 2, 32, 12);
                    UiTheme.button(g, this.font, cx + cw - 34, ry - 2, 32, 12, "踢出", hover, true);
                }
            }
            y += rows * 15 + 4;
            boolean lh = in(mx, my, cx + 2, y, 72, 14);
            UiTheme.button(g, this.font, cx + 2, y, 72, 14, "退出队伍", lh, true);
            y += 20;
        }

        g.drawString(this.font, "附近玩家（32 格内）", cx + 2, y, UiTheme.MUTED, false);
        y += 14;
        java.util.List<net.minecraft.client.player.AbstractClientPlayer> near = nearbyPlayers();
        if (near.isEmpty()) {
            g.drawString(this.font, "周围没有可邀请的玩家", cx + 2, y, UiTheme.MUTED, false);
        }
        int shown = Math.min(5, near.size());
        for (int i = 0; i < shown; i++) {
            net.minecraft.client.player.AbstractClientPlayer pl = near.get(i);
            int ry = y + i * 15;
            g.drawString(this.font, pl.getName().getString(), cx + 4, ry, UiTheme.TEXT, false);
            g.drawString(this.font, (int) pl.distanceTo(mc.player) + " 格", cx + 130, ry, UiTheme.MUTED, false);
            boolean hover = in(mx, my, cx + cw - 34, ry - 2, 32, 12);
            UiTheme.button(g, this.font, cx + cw - 34, ry - 2, 32, 12, "邀请", hover, true);
        }

        g.drawString(this.font, "进队的人左下角按名字排 4 个；再多就只给蓝框（只有自己队看得见）",
                cx + 2, cy + ch - 12, UiTheme.MUTED, false);
    }

    /** 队伍页的点击：和 renderSquad 的坐标一一对应 */
    private boolean handleSquadClick(double mx, double my, int cx, int cy, int cw) {
        net.minecraft.client.Minecraft mc = this.minecraft;
        if (mc == null) {
            return false;
        }
        int x = (int) mx;
        int y = (int) my;
        int ly = cy + 2;
        String inv = com.ziyete.jiuwei.client.SquadClientState.inviteFrom();
        if (!inv.isEmpty()) {
            if (in(x, y, cx + cw - 92, ly + 2, 40, 12)) {
                com.ziyete.jiuwei.network.JiuweiNetwork.CHANNEL.sendToServer(
                        new com.ziyete.jiuwei.network.JiuweiNetwork.SquadActionPacket(
                                com.ziyete.jiuwei.network.JiuweiNetwork.SquadActionPacket.ACCEPT, ""));
                return true;
            }
            if (in(x, y, cx + cw - 46, ly + 2, 40, 12)) {
                com.ziyete.jiuwei.network.JiuweiNetwork.CHANNEL.sendToServer(
                        new com.ziyete.jiuwei.network.JiuweiNetwork.SquadActionPacket(
                                com.ziyete.jiuwei.network.JiuweiNetwork.SquadActionPacket.DECLINE, ""));
                return true;
            }
            ly += 22;
        }
        ly += 15;

        boolean has = com.ziyete.jiuwei.client.SquadClientState.hasSquad();
        String myName = mc.player == null ? "" : mc.player.getName().getString();
        boolean canKick = mc.player != null
                && (com.ziyete.jiuwei.client.SquadClientState.isLeader(myName) || mc.player.hasPermissions(2));

        if (!has) {
            ly += 16;
        } else {
            java.util.List<String> members = com.ziyete.jiuwei.client.SquadClientState.members();
            String leader = com.ziyete.jiuwei.client.SquadClientState.leader();
            int rows = Math.min(8, members.size());
            for (int i = 0; i < rows; i++) {
                String n = members.get(i);
                int ry = ly + i * 15;
                if (canKick && !n.equalsIgnoreCase(leader) && in(x, y, cx + cw - 34, ry - 2, 32, 12)) {
                    com.ziyete.jiuwei.network.JiuweiNetwork.CHANNEL.sendToServer(
                            new com.ziyete.jiuwei.network.JiuweiNetwork.SquadActionPacket(
                                    com.ziyete.jiuwei.network.JiuweiNetwork.SquadActionPacket.KICK, n));
                    return true;
                }
            }
            ly += rows * 15 + 4;
            if (in(x, y, cx + 2, ly, 72, 14)) {
                com.ziyete.jiuwei.network.JiuweiNetwork.CHANNEL.sendToServer(
                        new com.ziyete.jiuwei.network.JiuweiNetwork.SquadActionPacket(
                                com.ziyete.jiuwei.network.JiuweiNetwork.SquadActionPacket.LEAVE, ""));
                // 本地先清掉：退队后左下角名单 / 队友蓝框当场消失，不用等服务端回包
                com.ziyete.jiuwei.client.SquadClientState.clear();
                return true;
            }
            ly += 20;
        }

        ly += 14;
        java.util.List<net.minecraft.client.player.AbstractClientPlayer> near = nearbyPlayers();
        for (int i = 0; i < Math.min(5, near.size()); i++) {
            int ry = ly + i * 15;
            if (in(x, y, cx + cw - 34, ry - 2, 32, 12)) {
                com.ziyete.jiuwei.network.JiuweiNetwork.CHANNEL.sendToServer(
                        new com.ziyete.jiuwei.network.JiuweiNetwork.SquadActionPacket(
                                com.ziyete.jiuwei.network.JiuweiNetwork.SquadActionPacket.INVITE,
                                near.get(i).getName().getString()));
                return true;
            }
        }
        return false;
    }

    /** 0.6.18：长按激活时松手 = 作废（客户端进度条立刻归零，服务端也会收到取消） */
    public boolean mouseReleased(double mx, double my, int button) {
        if (button == 0 && this.holdSkill >= 0) {
            this.holdSkill = -1;
            JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.SkillLearnPacket(1, 0, 0));
        }
        return super.mouseReleased(mx, my, button);
    }

    public boolean mouseClicked(double mx, double my, int button) {
        int x = x0();
        int y = y0();
        if (in((int) mx, (int) my, x + W - 20, y + 4, 14, 14)) {
            this.onClose();
            return true;
        }
        Tab[] tabs = visibleTabs();
        if (!this.shopOnly) {
            for (int i = 0; i < tabs.length; i++) {
                if (in((int) mx, (int) my, x + 6, y + 36 + i * 24, 64, 22)) {
                    if (tabs[i] == Tab.BAG && this.guestOwner != null && !this.guestOwner.isEmpty()) {
                        if (this.minecraft != null && this.minecraft.player != null) {
                            this.minecraft.player.displayClientMessage(Component.literal(
                                    "队友的行囊不能打开（其它页签都作用于你自己的九尾）"), true);
                        }
                        return true;
                    }
                    selectTab(tabs[i]);
                    return true;
                }
            }
        }

        int cx = x + 76;
        int cy = y + 36;
        int cw = 258;
        int ch = H - 50;
        if (this.shopOnly) {
            cx = x + 12;
            cw = W - 24;
        }

        // 锻造页的格子先吃点击（背包格放东西、输入槽拿回来、结果槽取走）
        if (this.tab == Tab.WEAPON && this.weaponTab == 0) {
            int slot = anvilSlotAt((int) mx, (int) my, cx, cy);
            if (slot >= 0 && (button == 0 || button == 1)) {
                anvilClick(slot, button);
                return true;
            }
        }

        switch (this.tab) {
            case SQUAD -> {
                if (handleSquadClick(mx, my, cx, cy, cw)) {
                    return true;
                }
            }
            case BAG -> {
                int level = JiuweiUiState.getBagLevel();
                int size = BagStore.size(level);
                int pages = Math.max(1, (size + BAG_SLOTS - 1) / BAG_SLOTS);
                this.bagPage = Math.max(0, Math.min(pages - 1, this.bagPage));

                // 翻页
                if (this.bagPage > 0 && in((int) mx, (int) my, cx + cw - 78, cy - 1, 12, 11)) {
                    this.bagPage--;
                    return true;
                }
                if (this.bagPage < pages - 1 && in((int) mx, (int) my, cx + cw - 12, cy - 1, 12, 11)) {
                    this.bagPage++;
                    return true;
                }

                // 上：行囊格（左键取出全部 / 右键取 1 / 潜行左键存主手）
                int cols = 5;
                for (int i = 0; i < BAG_SLOTS; i++) {
                    int index = this.bagPage * BAG_SLOTS + i;
                    if (index >= size) {
                        continue;
                    }
                    int gx = cx + 2 + (i % cols) * (SLOT + 2);
                    int gy = cy + 14 + (i / cols) * (SLOT + 2);
                    if (in((int) mx, (int) my, gx, gy, SLOT, SLOT)) {
                        this.bagIndex = index;
                        boolean store = hasShiftDown();
                        int amount = button == 1 ? 1 : 0;
                        JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.BagActionPacket(index, store, amount));
                        return true;
                    }
                }
                // 下：玩家背包格（跟箱子一样，点一下就存进行囊；Shift 点 = 塞进护身黄格）
                int invX = cx + (cw - (9 * (SLOT + 2) - 2)) / 2;
                int invY = cy + 114;
                for (int i = 0; i < 27; i++) {
                    int gx = invX + (i % 9) * (SLOT + 2);
                    int gy = invY + (i / 9) * (SLOT + 2);
                    if (in((int) mx, (int) my, gx, gy, SLOT, SLOT)) {
                        if (hasShiftDown()) {
                            JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.BagSecurePacket(-1, i, true));
                        } else {
                            int amount = button == 1 ? 1 : 0;
                            JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.BagInvStorePacket(i, amount));
                        }
                        return true;
                    }
                }
                int hotY = invY + 3 * (SLOT + 2) + 4;
                for (int i = 0; i < 9; i++) {
                    int gx = invX + i * (SLOT + 2);
                    if (in((int) mx, (int) my, gx, hotY, SLOT, SLOT)) {
                        if (hasShiftDown()) {
                            JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.BagSecurePacket(-1, 27 + i, true));
                        } else {
                            int amount = button == 1 ? 1 : 0;
                            JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.BagInvStorePacket(27 + i, amount));
                        }
                        return true;
                    }
                }
                // 护身黄格：点已解锁的格子取回
                int rowY = cy + 212;
                int secureSlots = Math.max(0, Math.min(3, level - 7));
                for (int i = 0; i < secureSlots; i++) {
                    int gx = cx + 54 + i * (SLOT + 2);
                    if (in((int) mx, (int) my, gx, rowY, SLOT, SLOT)) {
                        JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.BagSecurePacket(i, 0, false));
                        return true;
                    }
                }
                // 升级按钮
                if (level < BagStore.MAX_LEVEL && in((int) mx, (int) my, cx + cw - 96, rowY, 96, 18)) {
                    JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.BagUpgradePacket());
                    return true;
                }
            }
            case DRESS -> {
                // 占位形态详情页：点返回按钮关掉，其它位置点不动
                if (this.soonDetail >= 0) {
                    if (in((int) mx, (int) my, cx + 2, cy + ch - 20, 84, 16)) {
                        this.soonDetail = -1;
                    }
                    return true;
                }
                int pages = (FORM_TOTAL + FORMS_PER_PAGE - 1) / FORMS_PER_PAGE;
                if (in((int) mx, (int) my, cx + cw - 78, cy - 1, 12, 11)) {
                    this.formPage = Math.max(0, this.formPage - 1);
                    return true;
                }
                if (in((int) mx, (int) my, cx + cw - 12, cy - 1, 12, 11)) {
                    this.formPage = Math.min(pages - 1, this.formPage + 1);
                    return true;
                }
                int cardW = 122;
                for (int i = 0; i < FORMS_PER_PAGE; i++) {
                    int idx = this.formPage * FORMS_PER_PAGE + i;
                    if (idx >= FORM_TOTAL) {
                        break;
                    }
                    if (in((int) mx, (int) my, cx + 2 + i * (cardW + 6), cy + 14, cardW, 82)) {
                        // 点卡片：前两个 = 换回九尾并切形态；霜风狼 = 真的换上霜风狼；其余只换简介
                        this.formDetail = idx;
                        this.formScroll = 0;
                        if (idx < 2) {
                            JiuweiUiState.setPreviewVariant(idx);
                            JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.CompanionSwitchPacket(0));
                            JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.SwitchVariantPacket(idx));
                        } else if (idx == 5) {
                            JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.CompanionSwitchPacket(1));
                        }
                        return true;
                    }
                }
                // 简介区右侧滚动条：点上箭头 / 上半天往上翻，下箭头 / 下半天往下翻
                int barX = cx + cw - 6;
                if (in((int) mx, (int) my, barX - 6, cy + 114, 14, Math.max(24, ch - 128))) {
                    int top = cy + 114;
                    int viewH = Math.max(24, ch - 128);
                    int dir = my < top + 10 ? -1 : my > top + viewH - 10 ? 1
                            : ((int) my - top) < viewH / 2 ? -1 : 1;
                    this.formScroll += dir * 24;
                    return true;
                }
            }
            case WEAPON -> {
                for (int i = 0; i < 2; i++) {
                    if (in((int) mx, (int) my, cx + 2 + i * 50, cy + 12, 46, 14)) {
                        this.weaponTab = i;
                        if (i == 0) {
                            JiuweiNetwork.sendAnvilAction(ANVIL_REQUEST, 0, 0, "");
                        }
                        return true;
                    }
                }
                int sy = cy + 36;
                int btnW = cw - 4 - 132;
                if (this.weaponTab != 0) {
                    int half = (btnW - 4) / 2;
                    if (in((int) mx, (int) my, cx + 132, sy + 54, half, 16)) {
                        JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.ForgeUpgradePacket(1));
                        return true;
                    }
                    if (in((int) mx, (int) my, cx + 132 + half + 4, sy + 54, half, 16)) {
                        JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.ForgeUpgradePacket(2));
                        return true;
                    }
                }
            }
            case SHOP -> {
                if (this.shopView == 0) {
                    for (int i = 0; i < 5; i++) {
                        if (i == 4 && !JiuweiClientState.isEggRestock()) {
                            continue;
                        }
                        int by = cy + SHOP_ROW_Y + i * SHOP_ROW_STEP;
                        if (in((int) mx, (int) my, cx + 2, by, cw - 4, SHOP_ROW_H)) {
                            if (i == 0) {
                                JiuweiNetwork.CHANNEL.sendToServer(
                                        new JiuweiNetwork.ShopPacket(com.ziyete.jiuwei.economy.Shop.ACTION_RANDOM_GUN));
                            } else if (i == 1) {
                                this.shopView = 1;
                                this.shopPage = 0;
                                requestShopCatalog((byte) 0);
                            } else if (i == 2) {
                                this.shopView = 2;
                                this.shopPage = 0;
                                requestShopCatalog((byte) 1);
                            } else if (i == 3) {
                                this.shopView = 3;
                                this.shopPage = 0;
                            } else {
                                JiuweiNetwork.CHANNEL.sendToServer(
                                        new JiuweiNetwork.ShopPacket(com.ziyete.jiuwei.economy.Shop.ACTION_BUY_EGG));
                            }
                            return true;
                        }
                    }
                    // 撤离两个卡片（行位跟着"实际显示了几行商品"走）
                    int visibleRows = JiuweiClientState.isEggRestock() ? 5 : 4;
                    int evacY = cy + SHOP_ROW_Y + visibleRows * SHOP_ROW_STEP;
                    int halfW = (cw - 6) / 2;
                    if (in((int) mx, (int) my, cx + 2, evacY, halfW, SHOP_ROW_H)) {
                        JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.ShopPacket(
                                com.ziyete.jiuwei.economy.Shop.ACTION_EVAC_IMMEDIATE));
                        playClickSound();
                        return true;
                    }
                    if (in((int) mx, (int) my, cx + 4 + halfW, evacY, halfW, SHOP_ROW_H)) {
                        JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.ShopPacket(
                                com.ziyete.jiuwei.economy.Shop.ACTION_EVAC_BEACON));
                        playClickSound();
                        return true;
                    }
                    // 绿色信号枪 / 全员复活（位置算法要和绘制处完全一致）
                    int flareY = evacY + SHOP_ROW_STEP;
                    if (flareY + SHOP_ROW_H < cy + ch - 44) {
                        if (in((int) mx, (int) my, cx + 2, flareY, halfW, SHOP_ROW_H)) {
                            JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.ShopPacket(
                                    com.ziyete.jiuwei.economy.Shop.ACTION_BUY_FLARE));
                            playClickSound();
                            return true;
                        }
                        if (in((int) mx, (int) my, cx + 4 + halfW, flareY, halfW, SHOP_ROW_H)) {
                            // 先看是不是点在铺开的头像上：点谁拉谁
                            if (this.reviveBarOpen) {
                                int headY = flareY + SHOP_ROW_STEP + 11;
                                java.util.List<String> mates = reviveMateNames();
                                for (int i = 0; i < Math.min(4, mates.size()); i++) {
                                    int hx = cx + 2 + i * 36;
                                    if (in((int) mx, (int) my, hx, headY, 32, 32)) {
                                        JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.ShopPacket(
                                                com.ziyete.jiuwei.economy.Shop.ACTION_REVIVE_MATE_JIUWEI, mates.get(i)));
                                        playClickSound();
                                        return true;
                                    }
                                }
                            }
                            this.reviveBarOpen = !this.reviveBarOpen;
                            playClickSound();
                            return true;
                        }
                    }
                    // 底部「辐射补给」入口
                    if (in((int) mx, (int) my, cx + 2, cy + ch - 40, cw - 4, 16)) {
                        this.shopView = 4;
                        playClickSound();
                        return true;
                    }
                    return true;
                }
                // 辐射补给子页：三个商品
                if (this.shopView == 4) {
                    if (in((int) mx, (int) my, cx + cw - 52, cy - 3, 50, 14)) {
                        this.shopView = 0;
                        return true;
                    }
                    for (int i = 0; i < 3; i++) {
                        int by = cy + SHOP_ROW_Y + i * SHOP_ROW_STEP;
                        if (!in((int) mx, (int) my, cx + 2, by, cw - 4, SHOP_ROW_H)) {
                            continue;
                        }
                        byte action = i == 0 ? com.ziyete.jiuwei.economy.Shop.ACTION_BUY_RAD_HELMET
                                : (i == 1 ? com.ziyete.jiuwei.economy.Shop.ACTION_BUY_RAD_ADV
                                : com.ziyete.jiuwei.economy.Shop.ACTION_BUY_RAD_PILL);
                        JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.ShopPacket(action));
                        playClickSound();
                        return true;
                    }
                    return true;
                }
                // 返回
                if (in((int) mx, (int) my, cx + cw - 52, cy - 3, 50, 14)) {
                    this.shopView = 0;
                    return true;
                }
                // 翻页 + 重读
                if (in((int) mx, (int) my, cx + 40, cy + ch - 18, 44, 14)) {
                    if (this.shopPage > 0) {
                        this.shopPage--;
                    }
                    return true;
                }
                if (in((int) mx, (int) my, cx + 88, cy + ch - 18, 44, 14)) {
                    int total = this.shopView == 3
                            ? BOOK_ENTRIES.length : JiuweiClientState.getShopEntries().size();
                    int pages = Math.max(1, (total + LIST_ROWS - 1) / LIST_ROWS);
                    if (this.shopPage < pages - 1) {
                        this.shopPage++;
                    }
                    return true;
                }
                if (this.shopView != 3
                        && in((int) mx, (int) my, cx + cw - 84, cy + ch - 18, 78, 14)) {
                    requestShopCatalog((byte) (this.shopView == 1 ? 0 : 1));
                    return true;
                }
                // 列表行
                boolean bookMode = this.shopView == 3;
                java.util.List<String[]> entries = bookMode
                        ? java.util.Arrays.asList(BOOK_ENTRIES)
                        : JiuweiClientState.getShopEntries();
                java.util.List<String> installed = JiuweiClientState.getShopInstalled();
                for (int row = 0; row < LIST_ROWS; row++) {
                    int idx = this.shopPage * LIST_ROWS + row;
                    if (idx >= entries.size()) {
                        break;
                    }
                    int by = cy + LIST_Y + row * LIST_STEP;
                    if (!in((int) mx, (int) my, cx + 2, by, cw - 4, LIST_H)) {
                        continue;
                    }
                    String id = entries.get(idx)[0];
                    if (bookMode) {
                        JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.ShopPacket(
                                com.ziyete.jiuwei.economy.Shop.ACTION_BUY_BOOK, id));
                    } else if (this.shopView == 1) {
                        JiuweiNetwork.CHANNEL.sendToServer(
                                new JiuweiNetwork.ShopPacket(com.ziyete.jiuwei.economy.Shop.ACTION_BUY_GUN, id));
                    } else {
                        if (installed.contains(id)) {
                            return true;
                        }
                        JiuweiNetwork.CHANNEL.sendToServer(
                                new JiuweiNetwork.ShopPacket(
                                        com.ziyete.jiuwei.economy.Shop.ACTION_INSTALL_ATTACHMENT, id));
                        requestShopCatalog((byte) 1);
                    }
                    return true;
                }
                return true;
            }
            case SKILL -> {
                // 先点 Q / E 槽选中目标槽
                int slotW = (cw - 4 - 6) / 2;
                for (int slot = 0; slot < 2; slot++) {
                    int sx = cx + 2 + slot * (slotW + 6);
                    if (in((int) mx, (int) my, sx, cy + 14, slotW, 34)) {
                        this.equipSel = slot;
                        playClickSound();
                        return true;
                    }
                }
                // 再点技能池里的条目，装到选中槽（未激活的区域技能要先按住 2 秒）
                int variant = com.ziyete.jiuwei.client.SkillClientState.variant();
                int[] pool = com.ziyete.jiuwei.skill.SkillDefs.pool(variant);
                for (int i = 0; i < pool.length; i++) {
                    int ry = cy + 54 + i * 30;
                    if (in((int) mx, (int) my, cx + 2, ry, cw - 4, 28)) {
                        int skill = pool[i];
                        boolean needLearn = com.ziyete.jiuwei.skill.SkillDefs.requiresLearn(variant, skill);
                        boolean activated = com.ziyete.jiuwei.client.SkillClientState.isActivated(skill);
                        if (needLearn && !activated) {
                            // 0.6.18：未激活 —— 记下开始时间，服务端自己计 40 tick，满 2 秒才扣经验
                            this.holdSkill = skill;
                            this.holdSlot = this.equipSel;
                            this.holdStartMs = System.currentTimeMillis();
                            JiuweiNetwork.CHANNEL.sendToServer(
                                    new JiuweiNetwork.SkillLearnPacket(0, skill, this.equipSel));
                            playClickSound();
                            return true;
                        }
                        JiuweiNetwork.CHANNEL.sendToServer(
                                new JiuweiNetwork.SkillEquipPacket(this.equipSel, skill));
                        playClickSound();
                        return true;
                    }
                }
                return true;
            }
            case AI -> {
                // 开关
                if (in((int) mx, (int) my, cx + cw - 60, cy - 3, 58, 14)) {
                    com.ziyete.jiuwei.client.JiuweiAiState.enabled =
                            !com.ziyete.jiuwei.client.JiuweiAiState.enabled;
                    if (com.ziyete.jiuwei.client.JiuweiAiState.enabled
                            && !com.ziyete.jiuwei.client.JiuweiAiState.keySet
                            && this.aiKeyBox.getValue().isBlank()) {
                        if (this.minecraft != null && this.minecraft.player != null) {
                            this.minecraft.player.displayClientMessage(
                                    Component.literal("还没填密钥，开了也不会生效"), true);
                        }
                    }
                    saveAi();
                    return true;
                }
                // 保存
                if (in((int) mx, (int) my, cx + 2, cy + 158, 64, 16)) {
                    saveAi();
                    return true;
                }
                // 测试
                if (in((int) mx, (int) my, cx + 72, cy + 158, 64, 16)) {
                    JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.AiTestPacket());
                    return true;
                }
            }
            case STREAK -> {
                if (in((int) mx, (int) my, cx + 2, cy + 92, 96, 16)) {
                    String[] slots = StreakLoadoutScreen.cachedSlots();
                    if (this.minecraft != null) {
                        this.minecraft.setScreen(new StreakLoadoutScreen(slots[0], slots[1], slots[2]));
                    }
                    return true;
                }
            }
            case COMPAT -> {
                boolean installed = com.ziyete.jiuwei.compat.KillstreakCompat.installed();
                if (installed) {
                    if (in((int) mx, (int) my, cx + 2, cy + 44, 96, 16)) {
                        boolean on = !com.ziyete.jiuwei.compat.KillstreakAutoTune.enabled();
                        com.ziyete.jiuwei.compat.KillstreakAutoTune.setEnabled(on);
                        if (on) {
                            for (String m : com.ziyete.jiuwei.compat.KillstreakAutoTune.applyAll()) {
                                chat(m);
                            }
                        } else {
                            chat("自动优化已关闭（已写入的配置不回滚，用还原按钮恢复）");
                        }
                        return true;
                    }
                    if (in((int) mx, (int) my, cx + 102, cy + 44, 96, 16)) {
                        for (String m : com.ziyete.jiuwei.compat.KillstreakAutoTune.restoreAll()) {
                            chat(m);
                        }
                        return true;
                    }
                    if (in((int) mx, (int) my, cx + 2, cy + 62, 96, 16)) {
                        for (String m : com.ziyete.jiuwei.compat.KillstreakKeyLayout.reset()) {
                            chat(m);
                        }
                        return true;
                    }
                    if (in((int) mx, (int) my, cx + 102, cy + 62, 96, 16)) {
                        for (String m : com.ziyete.jiuwei.compat.KillstreakKeyLayout.restore()) {
                            chat(m);
                        }
                        return true;
                    }
                }
                // 内存清理块（在优化页下半块，起点 cy+112，按钮在 +62）
                if (in((int) mx, (int) my, cx + 2, cy + 174, 96, 16)) {
                    chat("内存优化：" + com.ziyete.jiuwei.client.MemoryOptimizer.optimize());
                    return true;
                }
                if (in((int) mx, (int) my, cx + 102, cy + 174, 96, 16)) {
                    boolean on = !com.ziyete.jiuwei.client.MemoryOptimizer.autoOn();
                    com.ziyete.jiuwei.client.MemoryOptimizer.setAuto(on);
                    chat("内存自动清理：" + (on ? "开" : "关"));
                    return true;
                }
            }
        }
        return super.mouseClicked(mx, my, button);
    }
}

