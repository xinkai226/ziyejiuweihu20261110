package com.ziyete.jiuwei.event;

import com.ziyete.jiuwei.JiuweiMod;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 铁砧分流（0.3.36 起）：
 * - <b>原版铁砧恢复原版</b>：右键照旧弹"修复与命名"（附魔书打附魔、修耐久、改名都能用）
 * - <b>九尾铁砧</b>（jiuwei:jiuwei_anvil，发光描边、挖不走）右键才开九尾锻造台面板，
 *   由 JiuweiAnvilBlock.use 直接发包，不经过这里
 *
 * 这个方法留作自检 / 兼容入口，本身不再拦任何方块。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class JiuweiAnvilEvents {

    private JiuweiAnvilEvents() {}

    /** 现在不拦任何方块（保留签名给自检用例调用） */
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        // 什么都不做：原版铁砧、原版锻造台、九尾铁砧各走各的
    }
}
