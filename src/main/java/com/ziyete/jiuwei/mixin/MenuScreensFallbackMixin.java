package com.ziyete.jiuwei.mixin;

import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.client.gui.screens.inventory.FurnaceScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.FurnaceMenu;
import net.minecraft.world.inventory.MenuType;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 0.6.67：容器界面兜底。
 *
 * <p>症状：右键工作台 / 熔炉什么都不弹，日志里只有
 * {@code Failed to create screen for menu type: minecraft:crafting} / {@code minecraft:furnace}。
 *
 * <p>原因：原版 {@link MenuScreens} 是按"菜单类型对象本身"去查界面构造器的，
 * 一旦有别的模组把 {@code minecraft:crafting} / {@code minecraft:furnace} 的
 * {@link MenuType} 换成了自己的实例，客户端这边就查不到构造器，原版直接返回 null，
 * 界面根本不会被创建 —— 看起来就是"右键没反应"。
 *
 * <p>这里只做一件事：原版返回 null 时，用客户端**已经建好的**容器菜单
 * （{@code mc.player.containerMenu}，此时已由 vanilla 按服务端包实例化）现场补一个原版界面，
 * 绝不自造菜单，避免两边菜单对不上。只兜剪刀口最紧的两个：工作台、熔炉。
 */
@Mixin(MenuScreens.class)
public class MenuScreensFallbackMixin {

    private static final Logger LOG = LogUtils.getLogger();

    @Inject(method = "create", at = @At("RETURN"), cancellable = true)
    private static void jiuwei$fallbackCraftingAndFurnace(MenuType<?> type, Minecraft minecraft,
                                                          int windowId, Component title,
                                                          CallbackInfoReturnable<Screen> cir) {
        if (cir.getReturnValue() != null) {
            return;
        }
        if (minecraft == null || minecraft.player == null) {
            return;
        }
        AbstractContainerMenu menu = minecraft.player.containerMenu;
        Screen screen = null;
        if (menu instanceof CraftingMenu crafting) {
            screen = new CraftingScreen(crafting, minecraft.player.getInventory(), title);
        } else if (menu instanceof FurnaceMenu furnace) {
            screen = new FurnaceScreen(furnace, minecraft.player.getInventory(), title);
        }
        if (screen == null) {
            return;
        }
        LOG.warn("[界面兜底] 原版没建出界面，已用当前容器补上：type={} 界面={}",
                type, screen.getClass().getSimpleName());
        cir.setReturnValue(screen);
    }
}
