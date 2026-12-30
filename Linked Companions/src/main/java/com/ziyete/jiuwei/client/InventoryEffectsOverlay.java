package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.Config;
import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.EffectRenderingInventoryScreen;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.lang.reflect.Field;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 背包界面的状态网格：在 {@link ScreenEvent.Render.Post}（界面自身画完之后）贴着背包面板右缘画；
 * 滚轮也在这里吃掉。
 *
 * <p>原版那套「图标 + 名字 + 时长」的长条没法从事件里取消，所以用一层取巧但干净的作法：
 * 界面渲染前把玩家的状态效果表临时取走（原版 {@code renderEffects} 取到空集合就直接跳过，根本画不出来），
 * 渲染完立刻还回去、再画我们自己的方格。整个过程都在渲染线程里同步完成，不影响 tick / 同步。
 *
 * <p>顺带一个坑：{@code RenderGuiEvent.Post} 在界面打开时根本不触发，所以背包里的格子只能走 Screen 事件。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class InventoryEffectsOverlay {

    private static Map<MobEffect, MobEffectInstance> effectsMap;
    private static Map<MobEffect, MobEffectInstance> parked;

    private InventoryEffectsOverlay() {}

    @SubscribeEvent
    public static void onScreenRenderPre(ScreenEvent.Render.Pre event) {
        if (!(event.getScreen() instanceof EffectRenderingInventoryScreen<?>)) {
            return;
        }
        park(Minecraft.getInstance());
    }

    @SubscribeEvent
    public static void onScreenRender(ScreenEvent.Render.Post event) {
        if (!(event.getScreen() instanceof AbstractContainerScreen<?> acs)) {
            return;
        }
        unpark();
        Minecraft mc = Minecraft.getInstance();
        // 0.6.76：玩家背包（按 E）右上入口按钮 36×36，点开独立战术装备界面
        if (event.getScreen() instanceof net.minecraft.client.gui.screens.inventory.InventoryScreen) {
            drawEntryButton(event.getGuiGraphics(), mc, acs, event.getMouseX(), event.getMouseY());
        }
        InventoryEffectsScope.drawInScreen(event.getGuiGraphics(), mc, acs);
    }

    /** 背包界面上那个「战术装备」入口：0.6.77 起是贴效果栏上沿的一条 122×14 横条 */
    private static void drawEntryButton(net.minecraft.client.gui.GuiGraphics g, Minecraft mc,
                                        AbstractContainerScreen<?> acs, int mouseX, int mouseY) {
        int[] p = InventoryEffectsScope.entryButton(mc, acs);
        int x = p[0];
        int y = p[1];
        int w = p[2];
        int h = p[3];
        boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        g.fill(x, y, x + w, y + h, hover ? 0xFF2A1440 : 0xFF140C22);
        g.fill(x, y, x + w, y + 1, 0xFFFFD98A);
        g.fill(x, y + h - 1, x + w, y + h, 0xFF3A2560);
        g.fill(x, y, x + 1, y + h, 0xFF6D45A8);
        g.fill(x + w - 1, y, x + w, y + h, 0xFF6D45A8);
        // 左边一个 14×14 的小图标块：两个竖条 = Q / E
        int ix = x + 3;
        int iy = y + 3;
        for (int i = 0; i < 2; i++) {
            int sx = ix + i * 7;
            g.fill(sx, iy, sx + 5, iy + 8, 0xFF3A2560);
            g.fill(sx, iy, sx + 5, iy + 1, 0xFFFFD98A);
        }
        g.drawString(mc.font, "战术装备", x + 20, y + 3, hover ? 0xFFFFD98A : 0xFFA07BD8, false);
    }

    @SubscribeEvent
    public static void onMousePressed(ScreenEvent.MouseButtonPressed.Pre event) {
        if (event.getButton() != 0) {
            return;
        }
        if (!(event.getScreen() instanceof net.minecraft.client.gui.screens.inventory.InventoryScreen acs)) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        int[] p = InventoryEffectsScope.entryButton(mc, acs);
        if (event.getMouseX() >= p[0] && event.getMouseX() < p[0] + p[2]
                && event.getMouseY() >= p[1] && event.getMouseY() < p[1] + p[3]) {
            mc.setScreen(new com.ziyete.jiuwei.client.ui.TacticalGearScreen());
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onMouseScrolled(ScreenEvent.MouseScrolled.Pre event) {
        if (!(event.getScreen() instanceof AbstractContainerScreen<?>)) {
            return;
        }
        if (InventoryEffectsScope.scroll(event.getMouseX(), event.getMouseY(), event.getScrollDelta())) {
            event.setCanceled(true);
        }
    }

    /** 把玩家状态效果表清空（原样存起来），让原版效果栏画不出来 */
    private static void park(Minecraft mc) {
        if (parked != null || !Config.inventoryEffectsScroll) {
            return;
        }
        Map<MobEffect, MobEffectInstance> map = map(mc);
        if (map == null || map.isEmpty()) {
            return;
        }
        effectsMap = map;
        parked = new LinkedHashMap<>(map);
        map.clear();
    }

    /** 还回去 */
    private static void unpark() {
        if (parked == null || effectsMap == null) {
            parked = null;
            effectsMap = null;
            return;
        }
        for (Map.Entry<MobEffect, MobEffectInstance> e : parked.entrySet()) {
            effectsMap.putIfAbsent(e.getKey(), e.getValue());
        }
        parked = null;
        effectsMap = null;
    }

    /** 反射找 LivingEntity 里那张 Map&lt;MobEffect, MobEffectInstance&gt;（不依赖 SRG 字段名） */
    @SuppressWarnings("unchecked")
    private static Map<MobEffect, MobEffectInstance> map(Minecraft mc) {
        if (mc.player == null) {
            return null;
        }
        for (Field f : LivingEntity.class.getDeclaredFields()) {
            if (!Map.class.isAssignableFrom(f.getType())) {
                continue;
            }
            try {
                f.setAccessible(true);
                Object v = f.get(mc.player);
                if (v instanceof Map<?, ?> m) {
                    if (m.isEmpty()) {
                        continue;
                    }
                    Object firstKey = m.keySet().iterator().next();
                    if (firstKey instanceof MobEffect) {
                        return (Map<MobEffect, MobEffectInstance>) m;
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }
}
