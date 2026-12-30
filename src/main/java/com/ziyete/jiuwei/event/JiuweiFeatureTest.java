package com.ziyete.jiuwei.event;

import com.mojang.logging.LogUtils;
import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import com.ziyete.jiuwei.link.ArmorPlates;
import com.ziyete.jiuwei.link.Deploy;
import com.ziyete.jiuwei.link.Parachute;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 本轮 5 项需求的服务端自检（-Djiuwei.featuretest=true）：
 * t=60  摔落/火焰/魔法三种伤害，先扣护甲板、生命不掉
 * t=100 脱战 6 秒后渐变回血（先掉到 5 点再等）
 * t=220 空中双击空格开伞、单击收伞
 * t=330 空投部署：离地 120 格 + 自动开伞
 * t=400 九尾主动锁定 20 格外的怪；高处的怪会升空追
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class JiuweiFeatureTest {

    private static final org.slf4j.Logger LOG = LogUtils.getLogger();
    private static final boolean ENABLED = Boolean.getBoolean("jiuwei.featuretest");
    private static int t;
    private static float healthAfterPlateTests = -1.0F;
    private static double yAtOpen;
    private static float healthAtRegenStart = -1.0F;
    private static float preHealth = -1.0F;

    private JiuweiFeatureTest() {}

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

        if (t == 40) {
            // 测试世界默认创造，先切生存，不然伤害/回血都被创造模式吞掉
            p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            LOG.info("[特测] 已切生存模式：实际={} 难度={} invulnerable字段={} abilities.invulnerable={}",
                    p.gameMode.getGameModeForPlayer(), p.level().getDifficulty(),
                    p.isInvulnerable(), p.getAbilities().invulnerable);
        } else if (t == 50) {
            // 行为学习自测：一只“非 MONSTER 分类”的怪（拿蝙蝠代指陌生模组生物）打了玩家，
            // 九尾应该记住它的完整实体 ID，并在之后把它当猎物
            var bat = net.minecraft.world.entity.EntityType.BAT.create(level);
            if (bat != null) {
                bat.moveTo(p.getX() + 2.0D, p.getY(), p.getZ() + 1.0D, 0.0F, 0.0F);
                level.addFreshEntity(bat);
                com.ziyete.jiuwei.entity.HorrorMobs.learn(bat, p);
                LOG.info("[特测] 行为学习后：猫/蝙蝠敌对判定={} 已学列表={} 附近扫描条数={}",
                        com.ziyete.jiuwei.entity.HorrorMobs.isHostileish(bat),
                        com.ziyete.jiuwei.entity.HorrorMobs.learnedTypes(),
                        com.ziyete.jiuwei.entity.HorrorMobs.scanNearby(p).size());
                bat.discard();
            }
        } else if (t == 60) {
            damageTest(p);
        } else if (t == 100) {
            p.setInvulnerable(true); // 排除洞穴模组的怪来打断回血测试
            regenStart(p);        } else if (t == 140) {
            LOG.info("[特测] 回血 2 秒后：生命={}（应比 {} 高，且未满）", p.getHealth(), healthAtRegenStart);
        } else if (t == 340) {
            LOG.info("[特测] 回血 12 秒后：生命={}/{}（应回满）", p.getHealth(), p.getMaxHealth());
        } else if (t == 300) {
            LOG.info("[特测] 回血 10 秒后：生命={}/{}（应回满）", p.getHealth(), p.getMaxHealth());
        } else if (t == 220) {
            parachuteFirst(p, level);
        } else if (t == 223) {
            Parachute.press(p);
            LOG.info("[特测] 第二次空格后：开伞={}", Parachute.isOpen(p));
        } else if (t == 236) {
            parachuteOpenCheck(p);
        } else if (t == 250) {
            double drop = yAtOpen - p.getY();
            LOG.info("[特测] 开伞后 14 tick 掉了 {} 格 ≈ {} 格/秒（目标 2 格/秒左右）",
                    String.format("%.2f", drop), String.format("%.2f", drop / 14.0D * 20.0D));
        } else if (t == 260) {
            parachuteCloseCheck(p);
        } else if (t == 330) {
            deployTest(p, level);
        } else if (t == 360) {
            BlockPos pos = p.blockPosition();
            int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pos.getX(), pos.getZ());
            p.teleportTo(level, pos.getX() + 0.5D, ground + 1.0D, pos.getZ() + 0.5D, p.getYRot(), p.getXRot());
        } else if (t == 400) {
            foxHuntTest(p, level);
        } else if (t == 430) {
            LOG.info("[特测] 九尾锁定目标={}（应 zombie）",
                    FOX == null || FOX.getTarget() == null ? "无" : FOX.getTarget().getType().toShortString());
            if (GROUND_TARGET != null) {
                GROUND_TARGET.discard();
            }
        } else if (t == 450) {
            LOG.info("[特测] 地面目标清掉后：九尾目标={}（应仍是 zombie，高处的）",
                    FOX == null || FOX.getTarget() == null ? "无" : FOX.getTarget().getType().toShortString());
            if (FOX != null && FOX.getTarget() == HIGH_TARGET) {
                LOG.info("[特测] 已锁定高处的怪 y={} 九尾 y={}", HIGH_TARGET.getY(), FOX.getY());
            }
        } else if (t == 470) {
            LOG.info("[特测] 高处的怪：九尾 noGravity={}（应 true，飞起来追）",
                    FOX == null ? "无狐狸" : FOX.isNoGravity());
        } else if (t == 480) {
            // 取消链接还原：先确保是未链接状态，记一个非满血值，链接后再打掉一部分，断开应回到原值
            if (com.ziyete.jiuwei.link.LinkState.isLinked(p)) {
                com.ziyete.jiuwei.link.LinkState.setLinked(p, false);
            }
            p.setHealth(7.0F);
            preHealth = p.getHealth();
            com.ziyete.jiuwei.link.LinkState.setLinked(p, true);
            LOG.info("[特测] 链接后：生命={}/{}（应 60/60） X键可用={}",
                    p.getHealth(), p.getMaxHealth(),
                    com.ziyete.jiuwei.link.LinkState.canUse(p,
                            com.ziyete.jiuwei.network.JiuweiNetwork.SKILL_WEATHER));
        } else if (t == 485) {
            p.setHealth(30.0F);
            com.ziyete.jiuwei.link.LinkState.setLinked(p, false);
            LOG.info("[特测] 断开链接后：生命={}/{}（应回到链接前 {}）",
                    p.getHealth(), p.getMaxHealth(), preHealth);
            p.setHealth(p.getMaxHealth());
        } else if (t == 510) {
            com.ziyete.jiuwei.economy.Wallet.add(p, 900);
            LOG.info("[特测] 经济：加 900 后金币={}（应 900）", com.ziyete.jiuwei.economy.Wallet.get(p));
            com.ziyete.jiuwei.link.Downed.enter(p);
            LOG.info("[特测] 倒地进入：downed={} 生命={}（应 true/1.0）",
                    com.ziyete.jiuwei.link.Downed.isDowned(p), p.getHealth());
        } else if (t == 515) {
            com.ziyete.jiuwei.link.Downed.revive(p, 0.5F);
            LOG.info("[特测] 倒地救起：downed={} 生命={}/{}（应 false / 一半）",
                    com.ziyete.jiuwei.link.Downed.isDowned(p), p.getHealth(), p.getMaxHealth());
        } else if (t == 520) {
            com.ziyete.jiuwei.economy.Shop.purchase(p,
                    com.ziyete.jiuwei.economy.Shop.ACTION_RANDOM_GUN);
            LOG.info("[特测] 商店抽枪：金币={}（应 200） tacz可用={}",
                    com.ziyete.jiuwei.economy.Wallet.get(p),
                    com.ziyete.jiuwei.item.TaczShop.available());
        } else if (t == 530) {
            net.minecraft.world.item.ItemStack kit =
                    new net.minecraft.world.item.ItemStack(com.ziyete.jiuwei.JiuweiMod.SELF_RESCUE_KIT.get());
            p.getInventory().add(kit);
            com.ziyete.jiuwei.link.Downed.enter(p);
            LOG.info("[特测] 倒地姿态：downed={} 生命={} pose={} 背包有自救包={}",
                    com.ziyete.jiuwei.link.Downed.isDowned(p), p.getHealth(), p.getPose(),
                    com.ziyete.jiuwei.item.SelfRescueKitItem.hasKit(p));
        } else if (t == 535) {
            int before = 0;
            for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
                if (p.getInventory().getItem(i).getItem()
                        instanceof com.ziyete.jiuwei.item.SelfRescueKitItem) {
                    before++;
                }
            }
            com.ziyete.jiuwei.link.Downed.selfRescue(p);
            int after = 0;
            for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
                if (p.getInventory().getItem(i).getItem()
                        instanceof com.ziyete.jiuwei.item.SelfRescueKitItem) {
                    after++;
                }
            }
            LOG.info("[特测] 自救包使用：downed={} 生命={}/{} pose={} 数量 {} -> {}",
                    com.ziyete.jiuwei.link.Downed.isDowned(p), p.getHealth(), p.getMaxHealth(),
                    p.getPose(), before, after);
        } else if (t == 540) {
            net.minecraft.world.item.ItemStack chest = new net.minecraft.world.item.ItemStack(
                    net.minecraft.world.item.Items.DIAMOND_CHESTPLATE);
            chest.enchant(com.ziyete.jiuwei.JiuweiMod.QUICK_RESCUE.get(), 1);
            p.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST, chest);
            net.minecraft.world.item.ItemStack bow = new net.minecraft.world.item.ItemStack(
                    net.minecraft.world.item.Items.BOW);
            bow.enchant(com.ziyete.jiuwei.JiuweiMod.QUICK_RELOAD.get(), 3);
            LOG.info("[特测] 附魔书：快速救援 护甲等级={} 判定={} · 快速换弹 弓等级={} 上限={}/{}",
                    com.ziyete.jiuwei.item.QuickBooks.quickRescueLevel(chest),
                    com.ziyete.jiuwei.item.QuickBooks.hasQuickRescue(p),
                    com.ziyete.jiuwei.item.QuickBooks.quickReloadLevel(bow),
                    com.ziyete.jiuwei.JiuweiMod.QUICK_RELOAD.get().getMaxLevel(),
                    com.ziyete.jiuwei.JiuweiMod.QUICK_RESCUE.get().getMaxLevel());
        } else if (t == 560) {
            p.getInventory().add(new net.minecraft.world.item.ItemStack(
                    com.ziyete.jiuwei.JiuweiMod.SELF_RESCUE_KIT.get()));
            com.ziyete.jiuwei.link.Downed.enter(p);
            LOG.info("[特测] 救援条展示：downed={} pose={} 有自救包={} 剩余={}s",
                    com.ziyete.jiuwei.link.Downed.isDowned(p), p.getPose(),
                    com.ziyete.jiuwei.item.SelfRescueKitItem.hasKit(p),
                    com.ziyete.jiuwei.link.Downed.secondsLeft(p));
        } else if (t == 600) {
            // 直接读枪包：枪械清单 + 白板枪验证
            java.util.List<net.minecraft.resources.ResourceLocation> guns =
                    com.ziyete.jiuwei.item.TaczShop.gunIdList();
            LOG.info("[特测] 枪包读取：枪={} 把 · 配件={} 件 · tacz可用={}",
                    guns.size(), com.ziyete.jiuwei.item.TaczShop.attachmentIdList().size(),
                    com.ziyete.jiuwei.item.TaczShop.available());
            if (!guns.isEmpty()) {
                TEST_GUN_ID = guns.get(0).toString();
                net.minecraft.world.item.ItemStack blank =
                        com.ziyete.jiuwei.item.TaczShop.buildGun(guns.get(0));
                LOG.info("[特测] 白板枪：{} 槽位={} 已装配件={}（应 0）",
                        TEST_GUN_ID, com.ziyete.jiuwei.item.TaczShop.slotCount(guns.get(0)),
                        com.ziyete.jiuwei.item.TaczShop.installedCount(blank));
            }
        } else if (t == 610) {
            com.ziyete.jiuwei.economy.Wallet.set(p, 5000);
            com.ziyete.jiuwei.economy.Shop.purchase(p,
                    com.ziyete.jiuwei.economy.Shop.ACTION_BUY_GUN, TEST_GUN_ID);
            LOG.info("[特测] 买白板枪：金币={}（应 0） 背包 tacz 枪={} 把",
                    com.ziyete.jiuwei.economy.Wallet.get(p), countGuns(p));
        } else if (t == 620) {
            // 挑“可用配件最多”的那把枪测改装（不同枪在枪包里允许的槽不同，别挑到 0 件的空枪）
            int slot = -1;
            int best = 0;
            java.util.List<net.minecraft.resources.ResourceLocation> bestAtts = new java.util.ArrayList<>();
            StringBuilder diag = new StringBuilder();
            for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
                net.minecraft.world.item.ItemStack s = p.getInventory().getItem(i);
                var id = com.ziyete.jiuwei.item.TaczShop.gunIdOf(s);
                if (id == null) {
                    continue;
                }
                int n = com.ziyete.jiuwei.item.TaczShop.compatibleAttachments(s).size();
                diag.append(' ').append(id).append('=').append(n);
                if (n > best) {
                    best = n;
                    slot = i;
                    bestAtts = com.ziyete.jiuwei.item.TaczShop.compatibleAttachments(s);
                }
            }
            LOG.info("[特测] 配件可用件数：{}", diag.length() == 0 ? "背包没有 tacz 枪" : diag.toString().trim());
            if (slot < 0) {
                LOG.info("[特测] 改装：没找到有可用配件的枪，跳过");
            } else {
                ATT_SLOT = slot;
                net.minecraft.world.item.ItemStack gun = p.getInventory().getItem(slot);
                // 商店改装读的是主手，直接把枪塞到主手，别只改 selected 指针
                p.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, gun);
                ATT_GUN = gun;
                java.util.List<net.minecraft.resources.ResourceLocation> atts = bestAtts;
                com.ziyete.jiuwei.economy.Wallet.set(p, 1000);
                if (atts.isEmpty()) {
                    LOG.info("[特测] 改装：这把枪没有可用配件，跳过");
                } else {
                    ATT_FIRST = atts.get(0).toString();
                    com.ziyete.jiuwei.economy.Shop.purchase(p,
                            com.ziyete.jiuwei.economy.Shop.ACTION_INSTALL_ATTACHMENT, ATT_FIRST);
                    LOG.info("[特测] 商店改装：金币={}（应 500） 已装={} 件（应 1） 配件={}",
                            com.ziyete.jiuwei.economy.Wallet.get(p),
                            com.ziyete.jiuwei.item.TaczShop.installedCount(gun), ATT_FIRST);
                    // 第二件挑一个不同槽位的，验证“换槽再装”也按件收费
                    String firstSlot = com.ziyete.jiuwei.item.TaczShop.attachmentSlot(atts.get(0));
                    ATT_SECOND = "";
                    for (net.minecraft.resources.ResourceLocation rl : atts) {
                        String slotName = com.ziyete.jiuwei.item.TaczShop.attachmentSlot(rl);
                        if (slotName != null && !slotName.equals(firstSlot)) {
                            ATT_SECOND = rl.toString();
                            break;
                        }
                    }
                    LOG.info("[特测] 第二件配件：{}（槽 {}）", ATT_SECOND.isBlank() ? "无" : ATT_SECOND,
                            ATT_SECOND.isBlank() ? "-"
                                    : com.ziyete.jiuwei.item.TaczShop.attachmentSlot(
                                            net.minecraft.resources.ResourceLocation.tryParse(ATT_SECOND)));
                }
            }
        } else if (t == 630) {
            net.minecraft.world.item.ItemStack gun = ATT_GUN;
            if (gun != null && !gun.isEmpty() && !ATT_SECOND.isEmpty()) {
                p.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, gun);
                com.ziyete.jiuwei.economy.Wallet.set(p, 0);
                int before = com.ziyete.jiuwei.item.TaczShop.installedCount(gun);
                com.ziyete.jiuwei.economy.Shop.purchase(p,
                        com.ziyete.jiuwei.economy.Shop.ACTION_INSTALL_ATTACHMENT, ATT_SECOND);
                LOG.info("[特测] 没钱改装：金币={}（应 0） 已装 {} -> {}（应不变）",
                        com.ziyete.jiuwei.economy.Wallet.get(p), before,
                        com.ziyete.jiuwei.item.TaczShop.installedCount(gun));
            }
        } else if (t == 640) {
            // 绕过商店直接装（等同玩家在 tacz 改枪界面自己装），验证自动计费
            net.minecraft.world.item.ItemStack gun = ATT_GUN;
            if (gun != null && !gun.isEmpty() && !ATT_SECOND.isEmpty()) {
                p.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, gun);
                com.ziyete.jiuwei.economy.Wallet.set(p, 500);
                boolean done = com.ziyete.jiuwei.item.TaczShop.install(gun,
                        net.minecraft.resources.ResourceLocation.tryParse(ATT_SECOND));
                LOG.info("[特测] tacz 界面直装：装上={} 已装={} 件，金币={}（等待自动扣费）",
                        done, com.ziyete.jiuwei.item.TaczShop.installedCount(gun),
                        com.ziyete.jiuwei.economy.Wallet.get(p));
            }
        } else if (t == 700) {
            int mainCount = com.ziyete.jiuwei.item.TaczShop.installedCount(p.getMainHandItem());
            int refCount = ATT_GUN == null ? 0 : com.ziyete.jiuwei.item.TaczShop.installedCount(ATT_GUN);
            LOG.info("[特测] 自动改装计费：金币={}（应 0，界面直装已扣 500） 主手已装={} 件 缓存枪已装={} 件（640 时装到 2 件）",
                    com.ziyete.jiuwei.economy.Wallet.get(p), mainCount, refCount);
        } else if (t == 710) {
            // 开局补给：登录时就已发放（这里验证标记、近战、重复调用不再发）
            boolean flag = com.ziyete.jiuwei.item.StarterKit.alreadyGiven(p);
            String melee = meleeInBag(p);
            int gunsBefore = countGuns(p);
            boolean again = com.ziyete.jiuwei.item.StarterKit.grantIfFirst(p);
            int gunsAfter = countGuns(p);
            LOG.info("[特测] 开局补给：标记={} 近战={} 枪包近战={} 把 · 重复发放={} 枪 {} -> {}（应 false/不变）",
                    flag, melee, com.ziyete.jiuwei.item.TaczShop.meleeGunIdList().size(),
                    again, gunsBefore, gunsAfter);
        } else if (t == 720) {
            // 九尾创造物品栏：新东西（自救包 / 两本附魔书）必须在里面
            java.util.Collection<net.minecraft.world.item.ItemStack> shown =
                    com.ziyete.jiuwei.JiuweiMod.JIUWEI_TAB.get().getDisplayItems();
            boolean kit = false, rescue = false, reload = false;
            for (net.minecraft.world.item.ItemStack s : shown) {
                if (s.getItem() == com.ziyete.jiuwei.JiuweiMod.SELF_RESCUE_KIT.get()) kit = true;
                if (s.getItem() == com.ziyete.jiuwei.JiuweiMod.QUICK_RESCUE_BOOK.get()) rescue = true;
                if (s.getItem() == com.ziyete.jiuwei.JiuweiMod.QUICK_RELOAD_BOOK.get()) reload = true;
            }
            LOG.info("[特测] 创造物品栏：共 {} 件 · 自救包={} 快速救援书={} 快速换弹书={}（应全 true）",
                    shown.size(), kit, rescue, reload);
        } else if (t == 730) {
            // /jiuwei money 指令：add / 简写 / set
            com.ziyete.jiuwei.economy.Wallet.set(p, 0);
            var src = p.createCommandSourceStack().withPermission(4).withSuppressedOutput();
            p.server.getCommands().performPrefixedCommand(src, "jiuwei money add 750");
            int afterAdd = com.ziyete.jiuwei.economy.Wallet.get(p);
            p.server.getCommands().performPrefixedCommand(src, "jiuwei money 250");
            int afterShort = com.ziyete.jiuwei.economy.Wallet.get(p);
            p.server.getCommands().performPrefixedCommand(src, "jiuwei money set 100");
            int afterSet = com.ziyete.jiuwei.economy.Wallet.get(p);
            LOG.info("[特测] 金钱指令：add 750 -> {}（应 750）· 简写 250 -> {}（应 1000）· set 100 -> {}（应 100）",
                    afterAdd, afterShort, afterSet);
        } else if (t == 740) {
            // 0.3.9 长按 F 救援：网络包往返 + 服务端 gating（单机世界只能测这两层）
            var buf = new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
            var send = new com.ziyete.jiuwei.network.JiuweiNetwork.RescueHoldPacket(777, true);
            com.ziyete.jiuwei.network.JiuweiNetwork.RescueHoldPacket.encode(send, buf);
            var back = com.ziyete.jiuwei.network.JiuweiNetwork.RescueHoldPacket.decode(buf);
            LOG.info("[特测] 救援包往返：target={} holding={}（应 777/true）", back.targetId(), back.holding());
            // 不倒地 / 非倒地目标：hold 应该被丢掉，isRescuing 恒 false
            com.ziyete.jiuwei.link.RescueHold.hold(p, p.getId());
            boolean holdingSelf = com.ziyete.jiuwei.link.RescueHold.isRescuing(p, p);
            LOG.info("[特测] 对自己的 id 按 F：isRescuing={}（应 false，目标不是倒地玩家）", holdingSelf);
            // 只站旁边不按 F：findRescuer 必须返回 null（这里只有自己一个玩家，必 null）
            Object found = null;
            try {
                java.lang.reflect.Method m = com.ziyete.jiuwei.link.Downed.class
                        .getDeclaredMethod("findRescuer", net.minecraft.server.level.ServerPlayer.class);
                m.setAccessible(true);
                found = m.invoke(null, p);
            } catch (ReflectiveOperationException ex) {
                LOG.info("[特测] findRescuer 反射失败：{}", ex.toString());
            }
            LOG.info("[特测] 无人按 F 时 findRescuer={}（应 null）· 常量：救援 {}t/{}t 快速 · 距离 {}",
                    found, com.ziyete.jiuwei.link.Downed.RESCUE_FULL,
                    com.ziyete.jiuwei.link.Downed.RESCUE_FULL / com.ziyete.jiuwei.link.Downed.RESCUE_STEP,
                    com.ziyete.jiuwei.link.Downed.RESCUE_FULL / com.ziyete.jiuwei.link.Downed.FAST_RESCUE_STEP
                            + "t · " + com.ziyete.jiuwei.link.Downed.RESCUE_RANGE + "格");
        }
    }

    private static String TEST_GUN_ID = "";
    private static String ATT_FIRST = "";
    private static String ATT_SECOND = "";
    /** 620 挑中的那把枪所在的背包槽，后面 630/640/700 都用它 */
    private static int ATT_SLOT = -1;
    /** 620 挑中的那把枪本体（同一 ItemStack 引用，装的配件会写回这里） */
    private static net.minecraft.world.item.ItemStack ATT_GUN;

    private static int countGuns(ServerPlayer p) {
        int n = 0;
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            if (com.ziyete.jiuwei.item.TaczShop.gunIdOf(p.getInventory().getItem(i)) != null) {
                n++;
            }
        }
        return n;
    }

    /** 背包里的近战：tacz 近战枪或原版刀剑镐斧，返回描述 */
    private static String meleeInBag(ServerPlayer p) {
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            net.minecraft.world.item.ItemStack stack = p.getInventory().getItem(i);
            if (stack.isEmpty()) {
                continue;
            }
            net.minecraft.resources.ResourceLocation gunId =
                    com.ziyete.jiuwei.item.TaczShop.gunIdOf(stack);
            if (gunId != null && com.ziyete.jiuwei.item.TaczShop.isMeleeGun(gunId)) {
                return gunId + "(tacz)";
            }
            net.minecraft.world.item.Item item = stack.getItem();
            if (item == net.minecraft.world.item.Items.IRON_SWORD
                    || item == net.minecraft.world.item.Items.IRON_AXE
                    || item == net.minecraft.world.item.Items.IRON_PICKAXE
                    || item == net.minecraft.world.item.Items.STONE_SWORD
                    || item == net.minecraft.world.item.Items.STONE_AXE
                    || item == net.minecraft.world.item.Items.STONE_PICKAXE
                    || item == net.minecraft.world.item.Items.WOODEN_SWORD
                    || item == net.minecraft.world.item.Items.WOODEN_AXE
                    || item == net.minecraft.world.item.Items.WOODEN_PICKAXE) {
                return item.builtInRegistryHolder().key().location() + "(原版)";
            }
        }
        return "无";
    }

    private static int findGun(ServerPlayer p) {
        for (int i = 0; i < 36; i++) {
            if (com.ziyete.jiuwei.item.TaczShop.gunIdOf(p.getInventory().getItem(i)) != null) {
                return i;
            }
        }
        return -1;
    }

    private static void damageTest(ServerPlayer p) {
        ArmorPlates.refill(p);
        int plate0 = ArmorPlates.getCurrent(p);
        float hp0 = p.getHealth();
        p.invulnerableTime = 0;
        boolean fall = p.hurt(p.damageSources().fall(), 20.0F);
        boolean fallImmune = p.isInvulnerableTo(p.damageSources().fall());
        int plate1 = ArmorPlates.getCurrent(p);
        // hurt() 在这个测试世界里被别的东西挡掉了（返回 false），改投真实事件验证护甲板优先级
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(
                new net.minecraftforge.event.entity.living.LivingHurtEvent(p, p.damageSources().fall(), 20.0F));
        int plate1b = ArmorPlates.getCurrent(p);
        p.invulnerableTime = 0;
        boolean fire = p.hurt(p.damageSources().inFire(), 20.0F);
        int plate2 = ArmorPlates.getCurrent(p);
        p.invulnerableTime = 0;
        boolean magic = p.hurt(p.damageSources().magic(), 20.0F);
        int plate3 = ArmorPlates.getCurrent(p);
        float hp2 = p.getHealth();
        healthAfterPlateTests = hp2;
        LOG.info("[特测] 护甲优先：摔落/火焰/魔法各 20 点，命中={}/{}/{}（摔落免疫={}），护甲 {} -> hurt:{} 投事件:{} -> {} -> {}，生命 {} -> {}（生命应不变）",
                fall, fire, magic, fallImmune, plate0, plate1, plate1b, plate2, plate3, hp0, hp2);
    }

    private static void regenStart(ServerPlayer p) {
        p.setHealth(5.0F);
        p.getFoodData().setFoodLevel(20);
        // 伪造"6 秒前挨过打"
        p.getPersistentData().putLong("jiuwei:last_combat", p.level().getGameTime() - 300L);
        healthAtRegenStart = p.getHealth();
        LOG.info("[特测] 回血起点：生命={} 饱食度={}（脱战已超 6 秒）", p.getHealth(), p.getFoodData().getFoodLevel());
    }

    private static void parachuteFirst(ServerPlayer p, ServerLevel level) {
        BlockPos base = p.blockPosition();
        p.teleportTo(level, base.getX() + 0.5D, base.getY() + 25.0D, base.getZ() + 0.5D, p.getYRot(), p.getXRot());
        p.fallDistance = 6.0F;
        LOG.info("[特测] 升到半空 y={} 摔落距离={}", p.getY(), p.fallDistance);
        Parachute.press(p);          // 第一下：只记时间
    }

    private static void parachuteOpenCheck(ServerPlayer p) {
        yAtOpen = p.getY();
        LOG.info("[特测] 双击空格后：开伞={} 竖直速度={}（应 true / >= -0.10）",
                Parachute.isOpen(p), String.format("%.3f", p.getDeltaMovement().y));
    }

    private static void parachuteCloseCheck(ServerPlayer p) {
        Parachute.press(p);
        LOG.info("[特测] 单击空格后：开伞={}（应 false）", Parachute.isOpen(p));
    }

    private static void deployTest(ServerPlayer p, ServerLevel level) {
        Deploy.setMode(p, Deploy.MODE_AIRDROP);
        Deploy.applyOnRespawn(p);
        BlockPos pos = p.blockPosition();
        int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pos.getX(), pos.getZ());
        LOG.info("[特测] 空投部署：玩家 y={} 地面 y={} 离地={}（应 120） 开伞={}",
                pos.getY(), ground, pos.getY() - ground, Parachute.isOpen(p));
    }

    private static JiuweiFoxEntity FOX;
    private static Mob HIGH_TARGET;
    private static Mob GROUND_TARGET;

    private static void foxHuntTest(ServerPlayer p, ServerLevel level) {
        JiuweiFoxEntity fox = JiuweiMod.JIUWEI_FOX.get().create(level);
        if (fox == null) {
            LOG.info("[特测] 九尾生成失败");
            return;
        }
        fox.moveTo(p.getX() + 2.0D, p.getY(), p.getZ() + 2.0D, 0.0F, 0.0F);
        fox.tame(p);
        level.addFreshEntity(fox);
        FOX = fox;

        Mob zombie = EntityType.ZOMBIE.create(level);
        if (zombie != null) {
            zombie.moveTo(p.getX() + 20.0D, p.getY(), p.getZ(), 0.0F, 0.0F);
            zombie.setNoAi(true);
            zombie.setPersistenceRequired();
            level.addFreshEntity(zombie);
            GROUND_TARGET = zombie;
        }
        Mob high = EntityType.ZOMBIE.create(level);
        if (high != null) {
            high.moveTo(p.getX() + 4.0D, p.getY() + 30.0D, p.getZ(), 0.0F, 0.0F);
            high.setNoAi(true);
            high.setNoGravity(true);
            high.setPersistenceRequired();
            level.addFreshEntity(high);
            HIGH_TARGET = high;
        }
    }
}





