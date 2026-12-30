package com.ziyete.jiuwei.event;

import com.mojang.logging.LogUtils;
import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.link.ArmorPlates;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionUtils;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 使用物品台词自检（只在 -Djiuwei.useitemtest=true 时生效）：
 * t=80  护甲板放主手
 * t=90  投递 Finish(护甲板) -> 应出 [台词] 正在使用护甲板
 * t=120 6 秒冷却窗口内再投一次 -> 应被吃掉，不出 [台词]
 * t=240 冷却过去后投递 Finish(治疗药剂) -> 应出 [台词] 正在服用药剂
 * 用的是真实监听器同一个事件，玩家真用时走的就是这条链路。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class JiuweiUseItemTest {

    private static final org.slf4j.Logger LOG = LogUtils.getLogger();
    private static final boolean ENABLED = Boolean.getBoolean("jiuwei.useitemtest");

    private static int t;

    private JiuweiUseItemTest() {}

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (!ENABLED || event.phase != TickEvent.Phase.END) {
            return;
        }
        if (event.getServer().getPlayerList().getPlayers().isEmpty()) {
            return;
        }
        t++;
        ServerPlayer player = event.getServer().getPlayerList().getPlayers().get(0);
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }

        if (t == 80) {
            player.getInventory().items.set(player.getInventory().selected,
                    new ItemStack(JiuweiMod.ARMOR_PLATE.get(), 3));
            LOG.info("[用物测] 护甲板已放主手");
        }

        if (t == 90) {
            int before = ArmorPlates.getCurrent(player);
            ArmorPlates.setCurrent(player, Math.min(ArmorPlates.getMax(player) * ArmorPlates.PER_PLATE,
                    before + ArmorPlates.PER_PLATE));
            ItemStack held = player.getMainHandItem().copy();
            MinecraftForge.EVENT_BUS.post(new LivingEntityUseItemEvent.Finish(
                    player, held, 24, held.copy()));
            LOG.info("[用物测] 投递护甲板 Finish，护甲 {} -> {}", before, ArmorPlates.getCurrent(player));
        }

        if (t == 120) {
            ItemStack held = player.getMainHandItem().copy();
            MinecraftForge.EVENT_BUS.post(new LivingEntityUseItemEvent.Finish(
                    player, held, 24, held.copy()));
            LOG.info("[用物测] 冷却窗口内再投一次护甲板 Finish（应无 [台词]）");
        }

        if (t == 240) {
            ItemStack potion = new ItemStack(Items.POTION, 2);
            PotionUtils.setPotion(potion, Potions.STRONG_HEALING);
            MinecraftForge.EVENT_BUS.post(new LivingEntityUseItemEvent.Finish(
                    player, potion, 32, potion.copy()));
            LOG.info("[用物测] 投递治疗药剂 Finish（应出 [台词] 正在服用药剂）");
        }

        if (t == 280) {
            LOG.info("[用物测] 结束：护甲={}/{} 手上={}", ArmorPlates.getCurrent(player),
                    ArmorPlates.getMax(player) * ArmorPlates.PER_PLATE, player.getMainHandItem());
        }
    }
}
