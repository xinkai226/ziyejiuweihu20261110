package com.ziyete.jiuwei.event;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.item.TaczLink;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.List;

/**
 * 怪物掉枪的收口。
 *
 * <p>现在尸潮包里的怪大半拿着枪（任务怪 20%～30% 的掉落率），一场打下来满地都是枪，
 * 直接冲垮"经济买枪"的循环。这里在掉落事件上再筛一遍：
 * 只有一小部分枪最后能掉出来，其余顺手销毁（弹药、配件不受影响）。
 *
 * <p>比例写在 {@code config/jiuwei-gun-drop.txt}（一个 0～1 的小数，缺省 0.15），
 * 改文件 5 秒内生效，不用重启。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class GunDropTune {

    private static final Path RATE_FILE = Path.of("config", "jiuwei-gun-drop.txt");
    private static final double DEFAULT_RATE = 0.15D;
    private static final long CACHE_MS = 5000L;

    private static volatile double rate = DEFAULT_RATE;
    private static volatile long loadedAt = Long.MIN_VALUE;

    private GunDropTune() {}

    public static double rate() {
        long now = System.currentTimeMillis();
        if (now - loadedAt > CACHE_MS) {
            loadedAt = now;
            double v = DEFAULT_RATE;
            try {
                if (Files.exists(RATE_FILE)) {
                    v = Double.parseDouble(Files.readString(RATE_FILE, StandardCharsets.UTF_8).trim());
                } else {
                    Files.writeString(RATE_FILE,
                            "# 怪物打死之后，手里的枪有多大比例真的掉出来（0～1，缺省 "
                                    + DEFAULT_RATE + "）\n" + DEFAULT_RATE,
                            StandardCharsets.UTF_8);
                }
            } catch (Exception ignored) {
            }
            rate = Math.max(0.0D, Math.min(1.0D, v));
        }
        return rate;
    }

    @SubscribeEvent
    public static void onDrops(LivingDropsEvent event) {
        if (!(event.getEntity() instanceof Mob mob)) {
            return;
        }
        if (mob.level().isClientSide) {
            return;
        }
        java.util.Collection<ItemEntity> drops = event.getDrops();
        if (drops.isEmpty()) {
            return;
        }
        double keep = rate();
        if (keep >= 1.0D) {
            return;
        }
        Iterator<ItemEntity> it = drops.iterator();
        while (it.hasNext()) {
            ItemEntity drop = it.next();
            ItemStack stack = drop == null ? ItemStack.EMPTY : drop.getItem();
            if (stack.isEmpty()) {
                continue;
            }
            String gunId;
            try {
                gunId = TaczLink.gunIdOf(stack);
            } catch (Throwable t) {
                gunId = null;
            }
            if (gunId == null) {
                continue;   // 不是枪，不动它
            }
            if (keep > 0.0D && mob.getRandom().nextDouble() < keep) {
                continue;   // 这一把留下来
            }
            it.remove();
        }
    }
}
