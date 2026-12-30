package com.ziyete.jiuwei.event;

import com.mojang.logging.LogUtils;
import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.item.UpgradeBookItem;
import com.ziyete.jiuwei.link.ArmorPlates;
import com.ziyete.jiuwei.link.Combat;
import com.ziyete.jiuwei.link.Fervor;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.effect.MobEffects;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;

/**
 * 护甲板 / 附魔书自检（-Djiuwei.bookstest=true）：
 *
 * t=60   布置：清掉呼吸回甲、护甲板压到 100/450
 * t=160  没铭刻呼吸回甲：3 秒后护甲板必须还是 100（不回充）
 * t=170  铭刻呼吸回甲
 * t=230  3 秒后护甲板必须涨了
 * t=300  铭刻越战越勇，打掉血、记饱食度，连杀 3 只僵尸
 * t=310  越战越勇：立刻回血 + 速度提升 + 回血窗口开着 + 饱食度没掉
 * t=380  回血窗口结束后：饱食度全程没掉（这 10 秒的回血不吃饥饿）
 * t=400  普通回血：脱战 + 血不满，饱食度必须掉
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class JiuweiBooksTest {

    private static final Logger LOG = LogUtils.getLogger();
    private static final boolean ENABLED = Boolean.getBoolean("jiuwei.bookstest");

    private static int t;
    private static float satBeforeFervor;
    private static float satAfterFervor;
    private static float healthBeforeFervor;
    private static float satBeforeNormal;

    private JiuweiBooksTest() {}

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (!ENABLED || event.phase != TickEvent.Phase.END) {
            return;
        }
        if (event.getServer().getPlayerList().getPlayers().isEmpty()) {
            return;
        }
        t++;
        ServerPlayer p = event.getServer().getPlayerList().getPlayers().get(0);
        ServerLevel level = p.serverLevel();

        switch (t) {
            case 60 -> {
                p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
                p.getPersistentData().remove("jiuwei:book_breath");
                p.setHealth(p.getMaxHealth());
                p.getFoodData().setFoodLevel(20);
                p.getFoodData().setSaturation(5.0F);
                ArmorPlates.setCurrent(p, 100);
                LOG.info("[书籍] 布置：呼吸回甲={} 护甲板={}/{}", ArmorPlates.hasBreath(p),
                        ArmorPlates.getCurrent(p), ArmorPlates.getMax(p) * ArmorPlates.PER_PLATE);
            }
            case 160 -> LOG.info("[书籍] 没铭刻呼吸回甲：护甲板={}（应仍是 100，不回充）",
                    ArmorPlates.getCurrent(p));
            case 170 -> {
                ArmorPlates.applyBook(p, UpgradeBookItem.Kind.BREATH);
                ArmorPlates.setCurrent(p, 150);
                LOG.info("[书籍] 已铭刻呼吸回甲：hasBreath={} 护甲板={}", ArmorPlates.hasBreath(p),
                        ArmorPlates.getCurrent(p));
            }
            case 230 -> LOG.info("[书籍] 铭刻呼吸回甲 3 秒后：护甲板={}（应比 150 高）",
                    ArmorPlates.getCurrent(p));
            case 300 -> {
                Fervor.mark(p);
                p.setHealth(Math.max(1.0F, p.getMaxHealth() * 0.4F));
                p.getFoodData().setFoodLevel(20);
                p.getFoodData().setSaturation(4.0F);
                healthBeforeFervor = p.getHealth();
                satBeforeFervor = p.getFoodData().getSaturationLevel();
                int killed = 0;
                for (int i = 0; i < Fervor.NEEDED_KILLS; i++) {
                    Mob zombie = EntityType.ZOMBIE.create(level);
                    if (zombie == null) {
                        continue;
                    }
                    zombie.moveTo(p.getX() + 2.0D + i, p.getY(), p.getZ(), 0.0F, 0.0F);
                    zombie.setPersistenceRequired();
                    level.addFreshEntity(zombie);
                    if (zombie.hurt(p.damageSources().playerAttack(p), 5000.0F)) {
                        killed++;
                    }
                }
                LOG.info("[书籍] 越战越勇：连杀 {} 只 · 连杀计数={} · 生命 {} -> {}",
                        killed, Fervor.killsSinceLast(p),
                        fmt(healthBeforeFervor), fmt(p.getHealth()));
            }
            case 310 -> LOG.info("[书籍] 越战越勇当场：回血窗口={} 速度效果={}（{} tick）· 生命={}/{}",
                    Fervor.isBuffActive(p),
                    p.hasEffect(MobEffects.MOVEMENT_SPEED) ? "有" : "无",
                    p.getEffect(MobEffects.MOVEMENT_SPEED) == null ? 0
                            : p.getEffect(MobEffects.MOVEMENT_SPEED).getDuration(),
                    fmt(p.getHealth()), fmt(p.getMaxHealth()));
            case 380 -> {
                satAfterFervor = p.getFoodData().getSaturationLevel();
                LOG.info("[书籍] 回血窗口（10 秒）结束：饱食度 {} -> {}（Fervor 回血不该扣饥饿）· 血={}",
                        fmt(satBeforeFervor), fmt(satAfterFervor), fmt(p.getHealth()));
            }
            case 400 -> {
                // 普通回血：清掉回血窗口，饥饿值压到 12（原版自然回血不工作，只看得见本模组的回血），
                // 手动清成脱战状态，打掉血，等它慢慢回
                p.getPersistentData().remove("jiuwei:fervor_until");
                p.getPersistentData().remove("jiuwei:fervor_sat_hold");
                p.getPersistentData().remove("jiuwei:fervor_food_hold");
                p.getFoodData().setFoodLevel(12);
                p.getFoodData().setSaturation(6.0F);
                p.setHealth(10.0F);
                p.getPersistentData().putLong("jiuwei:last_combat", p.level().getGameTime() - 5000L);
                satBeforeNormal = p.getFoodData().getSaturationLevel();
                LOG.info("[书籍] 普通回血开始：血={} 饱食度={} 饥饿值={} 脱战={}",
                        fmt(p.getHealth()), fmt(satBeforeNormal), p.getFoodData().getFoodLevel(),
                        Combat.outOfCombat(p));
            }
            case 460 -> {
                float now = p.getFoodData().getSaturationLevel();
                LOG.info("[书籍] 普通回血 3 秒后：血={} 饱食度 {} -> {} · 饥饿值={}（应掉一些）",
                        fmt(p.getHealth()), fmt(satBeforeNormal), fmt(now), p.getFoodData().getFoodLevel());
            }
            case 480 -> {
                // 自动回充和饥饿值脱钩 + 不扣背包护甲片：饥饿值归零、背包放 5 块，护甲板压到 60
                for (int i = 0; i < 5; i++) {
                    p.getInventory().add(new net.minecraft.world.item.ItemStack(JiuweiMod.ARMOR_PLATE.get()));
                }
                p.getFoodData().setFoodLevel(0);
                p.getFoodData().setSaturation(0.0F);
                p.setHealth(p.getMaxHealth());
                p.getPersistentData().putLong("jiuwei:last_combat", p.level().getGameTime() - 5000L);
                ArmorPlates.setCurrent(p, 60);
                platesBefore = countPlates(p);
                LOG.info("[书籍] 饥饿归零 + 背包 {} 块护甲片：护甲板={}/{}", platesBefore,
                        ArmorPlates.getCurrent(p), ArmorPlates.getMax(p) * ArmorPlates.PER_PLATE);
            }
            case 545 -> LOG.info("[书籍] 3 秒后：护甲板={}（应涨，饥饿 0 也照回）· 背包还剩 {} 块（应没被扣）",
                    ArmorPlates.getCurrent(p), countPlates(p));
            case 560 -> {
                int cur = ArmorPlates.getCurrent(p);
                int max = ArmorPlates.getMax(p) * ArmorPlates.PER_PLATE;
                net.minecraft.world.item.ItemStack plate = findPlate(p);
                if (plate == null || cur >= max) {
                    p.getInventory().add(new net.minecraft.world.item.ItemStack(JiuweiMod.ARMOR_PLATE.get()));
                    plate = findPlate(p);
                }
                platesBefore = countPlates(p);
                if (plate != null) {
                    JiuweiMod.ARMOR_PLATE.get().finishUsingItem(plate, p.serverLevel(), p);
                }
                LOG.info("[书籍] 手动用一块护甲片：护甲板 {} -> {} · 背包 {} -> {}（应立刻 +150、-1 块）",
                        cur, ArmorPlates.getCurrent(p), platesBefore, countPlates(p));
            }
            case 600 -> LOG.info("[书籍] 手动装填 2 秒后：护甲板={}（自动回充没被打断）· 背包={} 块",
                    ArmorPlates.getCurrent(p), countPlates(p));
            case 610 -> LOG.info("[书籍] 自检结束");
            default -> { }
        }
    }

    private static int platesBefore;

    private static int countPlates(ServerPlayer p) {
        int total = 0;
        for (net.minecraft.world.item.ItemStack stack : p.getInventory().items) {
            if (stack.getItem() == JiuweiMod.ARMOR_PLATE.get()) {
                total += stack.getCount();
            }
        }
        return total;
    }

    private static net.minecraft.world.item.ItemStack findPlate(ServerPlayer p) {
        for (net.minecraft.world.item.ItemStack stack : p.getInventory().items) {
            if (stack.getItem() == JiuweiMod.ARMOR_PLATE.get() && !stack.isEmpty()) {
                return stack;
            }
        }
        return null;
    }

    private static String fmt(float value) {
        return String.format(java.util.Locale.ROOT, "%.1f", value);
    }
}
