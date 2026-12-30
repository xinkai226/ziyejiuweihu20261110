package com.ziyete.jiuwei.event;

import com.mojang.logging.LogUtils;
import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import com.ziyete.jiuwei.link.ArmorPlates;
import com.ziyete.jiuwei.link.FoxBinding;
import net.minecraft.advancements.Advancement;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 护甲板 32 上限 / 九尾首次送礼成就 自检（只在 -Djiuwei.plategifttest=true 时生效）：
 * t=120 往背包塞 40 块护甲板
 * t=160 读背包总量（应 32）与地上掉落数（应 8）
 * t=200 让绑定九尾送一次礼（反射调 giveMorningGift）
 * t=210 读成就「九尾狐的礼物」是否已解锁
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class JiuweiPlateGiftTest {

    private static final org.slf4j.Logger LOG = LogUtils.getLogger();
    private static final boolean ENABLED = Boolean.getBoolean("jiuwei.plategifttest");

    private static int t;
    private static JiuweiFoxEntity fox;

    private JiuweiPlateGiftTest() {}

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

        if (t == 120) {
            // 先清干净：地上的旧护甲板 + 背包/副手里的旧护甲板，再塞 40 块
            for (ItemEntity old : level.getEntitiesOfClass(ItemEntity.class,
                    player.getBoundingBox().inflate(16.0D))) {
                if (old.getItem().getItem() == JiuweiMod.ARMOR_PLATE.get()) {
                    old.discard();
                }
            }
            for (ItemStack stack : player.getInventory().items) {
                if (stack.getItem() == JiuweiMod.ARMOR_PLATE.get()) {
                    stack.setCount(0);
                }
            }
            player.getInventory().offhand.get(0).setCount(0);
            player.getInventory().add(new ItemStack(JiuweiMod.ARMOR_PLATE.get(), 40));
            LOG.info("[护甲测] 已塞入 40 块护甲板到背包");
        }

        if (t == 160) {
            int carried = 0;
            for (ItemStack stack : player.getInventory().items) {
                if (stack.getItem() == JiuweiMod.ARMOR_PLATE.get()) {
                    carried += stack.getCount();
                }
            }
            int onGround = 0;
            for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class,
                    player.getBoundingBox().inflate(6.0D))) {
                if (item.getItem().getItem() == JiuweiMod.ARMOR_PLATE.get()) {
                    onGround += item.getItem().getCount();
                }
            }
            LOG.info("[护甲测] 背包护甲板={}（应 {}） 地上掉落={}（应 8） 单叠上限={}",
                    carried, ArmorPlates.MAX_CARRY, onGround,
                    JiuweiMod.ARMOR_PLATE.get().getMaxStackSize());
        }

        if (t == 200) {
            fox = FoxBinding.getBound(player);
            if (fox == null) {
                fox = JiuweiMod.JIUWEI_FOX.get().create(level);
                if (fox != null) {
                    fox.moveTo(player.getX() + 2.0D, player.getY(), player.getZ(), 0.0F, 0.0F);
                    level.addFreshEntity(fox);
                    fox.tame(player);
                }
            }
            if (fox == null) {
                LOG.info("[礼物测] 没有九尾，中止");
                return;
            }
            try {
                java.lang.reflect.Method m = JiuweiFoxEntity.class
                        .getDeclaredMethod("giveMorningGift", net.minecraft.world.entity.player.Player.class);
                m.setAccessible(true);
                m.invoke(fox, player);
                LOG.info("[礼物测] 已让九尾送了一次礼");
            } catch (Throwable e) {
                LOG.info("[礼物测] 送礼调用失败：{}", e.toString());
            }
        }

        if (t == 210) {
            Advancement gift = event.getServer().getAdvancements()
                    .getAdvancement(new ResourceLocation("jiuwei", "fox_gift"));
            if (gift == null) {
                LOG.info("[礼物测] 成就 jiuwei:fox_gift 没有加载（JSON 没被读到）");
                return;
            }
            boolean done = player.getAdvancements().getOrStartProgress(gift).isDone();
            LOG.info("[礼物测] 成就「九尾狐的礼物」已解锁={}（应 true）", done);
        }
    }
}
