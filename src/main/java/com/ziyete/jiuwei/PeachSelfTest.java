package com.ziyete.jiuwei;

import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import com.ziyete.jiuwei.entity.PeachSwordEntity;
import com.ziyete.jiuwei.item.PeachWoodSwordItem;
import com.ziyete.jiuwei.item.TalismanItem;
import com.ziyete.jiuwei.link.TrueDamage;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.List;

/**
 * 桃木剑 / 符纸 / 真伤守卫 的自动实机自测（只在 -Djiuwei.selftest=peach 时跑，正常游玩完全不受影响）。
 *
 * 流程：进世界 → 造一把无忠诚桃木剑，对着 4 格外的盔甲架满蓄投出 →
 *  ① 投出实体存在、② 盔甲架被真伤打死（不是 0 血假死）、③ 没忠诚的剑掉在落点地上 →
 * 再测忠诚三：飞回来 → 再测符纸：两个盔甲架一起被炸死 → 最后测真伤守卫：
 *  对九尾 force 999 不掉血、对玩家 force 999 不掉血。
 * 结果同时写日志和聊天栏，跑完自动收工。
 */
public final class PeachSelfTest {

    private static final boolean ENABLED = "peach".equals(System.getProperty("jiuwei.selftest"));
    private static final org.slf4j.Logger LOGGER =
            org.slf4j.LoggerFactory.getLogger("jiuwei-selftest");

    private static int tick;
    private static int stage;
    private static ServerPlayer player;
    private static ArmorStand stand1;
    private static ArmorStand stand2;
    private static int thrownCount;
    private static int passed;
    private static int failed;

    private PeachSelfTest() {
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (!ENABLED || event.phase != TickEvent.Phase.END) {
            return;
        }
        MinecraftServer server = event.getServer();
        if (server == null) {
            return;
        }
        List<ServerPlayer> players = server.getPlayerList().getPlayers();
        if (players.isEmpty()) {
            // 专门服务器跑（无真人）：造一个假玩家站在高空，用同一套逻辑
            if (server.overworld() == null) {
                return;
            }
            if (player == null || player.isRemoved()) {
                player = fakePlayer(server.overworld());
            }
        } else {
            player = players.get(0);
        }
        if (player == null) {
            return;
        }
        ServerLevel level = player.serverLevel();
        tick++;

        switch (stage) {
            case 0 -> {
                say("开始自测（桃木剑 / 符纸 / 真伤守卫）");
                // 挪到高空空地，保证投掷路径没有方块挡着
                player.teleportTo(level, 0.5D, 140.0D, 0.5D, 0.0F, 0.0F);
                Vec3 dir = player.getLookAngle();
                stand1 = spawnStand(level, player.getEyePosition().add(dir.scale(4.0D)));
                stand2 = spawnStand(level, player.getEyePosition().add(dir.scale(4.0D)).add(0.0D, 0.0D, 0.6D));
                thrownCount = 0;
                stage = 1;
                tick = 0;
            }
            case 1 -> {
                if (tick == 2) {
                    ItemStack sword = new ItemStack(JiuweiMod.PEACH_SWORD.get());
                    // 直接以"满蓄 20 tick"调用松手逻辑，验证投掷链路
                    sword.getItem().releaseUsing(sword, level, player,
                            PeachWoodSwordItem.MAX_USE_DURATION - PeachWoodSwordItem.CHARGE_TICKS);
                    thrownCount = countEntities(level, PeachSwordEntity.class);
                    check("投出桃木剑实体", thrownCount == 1, "实体数=" + thrownCount);
                }
                if (tick >= 3 && tick < 40) {
                    thrownCount = Math.max(thrownCount, countEntities(level, PeachSwordEntity.class));
                }
                if (tick == 60) {
                    boolean standGone = stand1 == null || stand1.isRemoved() || !stand1.isAlive();
                    check("盔甲架被真伤打死（无 0 血假死）", standGone, "stand1 alive=" + (stand1 != null && stand1.isAlive()));
                    boolean onGround = hasItemNear(level, player.position(), 12.0D);
                    check("无忠诚 → 剑落在落点地上可捡", onGround, "附近物品实体=" + onGround);
                    stage = 2;
                    tick = 0;
                }
            }
            case 2 -> {
                if (tick == 2) {
                    stand2 = spawnStand(level, player.getEyePosition().add(player.getLookAngle().scale(4.0D)));
                    ItemStack sword = new ItemStack(JiuweiMod.PEACH_SWORD.get());
                    EnchantmentHelper.setEnchantments(java.util.Map.of(Enchantments.LOYALTY, 3), sword);
                    sword.getItem().releaseUsing(sword, level, player,
                            PeachWoodSwordItem.MAX_USE_DURATION - PeachWoodSwordItem.CHARGE_TICKS);
                }
                if (tick == 70) {
                    boolean back = player.getInventory().contains(new ItemStack(JiuweiMod.PEACH_SWORD.get()))
                            || player.getInventory().hasAnyOf(java.util.Set.of(JiuweiMod.PEACH_SWORD.get()));
                    check("忠诚三 → 剑飞回背包", back, "背包里有桃木剑=" + back);
                    stage = 3;
                    tick = 0;
                }
            }
            case 3 -> {
                if (tick == 2) {
                    Vec3 base = player.getEyePosition().add(player.getLookAngle().scale(3.5D));
                    spawnStand(level, base.add(1.0D, 0.0D, 0.0D));
                    spawnStand(level, base.add(-1.0D, 0.2D, 0.0D));
                    ItemStack talisman = new ItemStack(JiuweiMod.TALISMAN.get(), 3);
                    ((TalismanItem) talisman.getItem()).use(level, player,
                            net.minecraft.world.InteractionHand.MAIN_HAND);
                }
                if (tick == 45) {
                    int left = countStands(level);
                    check("符纸 AOE 把周围盔甲架都清掉", left == 0, "剩余盔甲架=" + left);
                    stage = 4;
                    tick = 0;
                }
            }
            case 4 -> {
                if (tick == 2) {
                    JiuweiFoxEntity fox = JiuweiMod.JIUWEI_FOX.get().create(level);
                    if (fox != null) {
                        fox.moveTo(player.getX() + 2.0D, player.getY(), player.getZ(), 0.0F, 0.0F);
                        level.addFreshEntity(fox);
                        float before = fox.getHealth();
                        TrueDamage.force(fox, 999.0F, level.damageSources().playerAttack(player));
                        float after = fox.getHealth();
                        check("真伤守卫：九尾不吃 force", Math.abs(before - after) < 0.01F && fox.isAlive(),
                                "force 前=" + before + " 后=" + after + " alive=" + fox.isAlive());
                        fox.discard();
                    }
                    float hp = player.getHealth();
                    TrueDamage.force(player, 999.0F, level.damageSources().playerAttack(player));
                    check("真伤守卫：玩家不吃 force", Math.abs(hp - player.getHealth()) < 0.01F,
                            "force 前=" + hp + " 后=" + player.getHealth());
                    stage = 5;
                    tick = 0;
                }
            }
            case 5 -> {
                if (tick == 2) {
                    say("自测结束：通过 " + passed + " 项，失败 " + failed + " 项");
                    stage = 6;
                }
            }
            case 6 -> {
                if (tick == 20) {
                    // 自动化跑完就收工，避免一直挂在服务器里
                    LOGGER.info("[自测-桃木剑] 收工，停止服务器");
                    try {
                        server.halt(false);
                    } catch (Throwable ignored) {
                    }
                    stage = 7;
                }
            }
            default -> {
            }
        }
    }

    private static ServerPlayer fakePlayer(ServerLevel level) {
        com.mojang.authlib.GameProfile profile = new com.mojang.authlib.GameProfile(
                java.util.UUID.nameUUIDFromBytes("jiuwei-selftest".getBytes()), "selftest");
        net.minecraftforge.common.util.FakePlayer fp =
                net.minecraftforge.common.util.FakePlayerFactory.get(level, profile);
        fp.moveTo(0.0D, 120.0D, 0.0D, 0.0F, 0.0F);
        return fp;
    }

    private static ArmorStand spawnStand(ServerLevel level, Vec3 pos) {
        ArmorStand stand = EntityType.ARMOR_STAND.create(level);
        if (stand == null) {
            return null;
        }
        stand.moveTo(pos.x, pos.y, pos.z, 0.0F, 0.0F);
        stand.setNoGravity(true);
        level.addFreshEntity(stand);
        return stand;
    }

    private static <T extends net.minecraft.world.entity.Entity> int countEntities(ServerLevel level,
                                                                                   Class<? extends T> type) {
        int n = 0;
        for (net.minecraft.world.entity.Entity e : level.getEntities().getAll()) {
            if (type.isInstance(e) && !e.isRemoved()) {
                n++;
            }
        }
        return n;
    }

    private static int countStands(ServerLevel level) {
        int n = 0;
        for (net.minecraft.world.entity.Entity e : level.getEntities().getAll()) {
            if (e instanceof ArmorStand && !e.isRemoved()) {
                n++;
            }
        }
        return n;
    }

    private static boolean hasItemNear(ServerLevel level, Vec3 pos, double radius) {
        for (net.minecraft.world.entity.Entity e : level.getEntities().getAll()) {
            if (e instanceof ItemEntity item && !e.isRemoved()
                    && item.getItem().getItem() == JiuweiMod.PEACH_SWORD.get()
                    && item.position().distanceTo(pos) <= radius) {
                return true;
            }
        }
        return false;
    }

    private static void check(String name, boolean ok, String detail) {
        if (ok) {
            passed++;
        } else {
            failed++;
        }
        say((ok ? "[通过] " : "[失败] ") + name + " · " + detail);
    }

    private static void say(String text) {
        LOGGER.info("[自测-桃木剑] {}", text);
        if (player != null) {
            try {
                player.displayClientMessage(Component.literal("[自测] " + text), false);
            } catch (Throwable ignored) {
            }
        }
    }
}
