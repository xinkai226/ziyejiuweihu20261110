package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.network.JiuweiNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 自动测试通道（只在启动参数带 -Djiuwei.autotest=true / -Djiuwei.uitest=true 时生效）。
 * - autotest：走和按键完全相同的网络包，验证技能链路
 * - uitest：依次打开九尾面板各页与铭刻界面，用于截图确认样式
 */
@Mod.EventBusSubscriber(modid = com.ziyete.jiuwei.JiuweiMod.MODID,
        bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class JiuweiAutoTest {

    private static final boolean ENABLED = Boolean.getBoolean("jiuwei.autotest");
    private static final boolean UI_DEMO = Boolean.getBoolean("jiuwei.uitest");
    private static final int STEP_TICKS = 100;

    private static int tick = -1;
    private static int cooldown = STEP_TICKS;
    private static int step = 0;

    private static int uiTick = -1;
    private static int uiCooldown = 80;
    private static boolean gunTested = false;
    private static boolean dressDemoSent = false;
    private static boolean aiSaveSent = false;
    /** 行囊页开好后自动截一张，方便确认布局（-UiTest 专用） */
    private static int bagShotAt = -1;

    private JiuweiAutoTest() {}

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            tick = -1;
            cooldown = STEP_TICKS;
            step = 0;
            uiTick = -1;
            uiCooldown = 80;
            return;
        }
        // 界面探针：游戏目录下 jiuwei_ui_probe.txt 写页码（0 行囊 / 1 装扮 / 2 武器 / 3 技能 / 4 AI / 5 附魔 / 7 锻造），
        // 读到就打开对应界面并删文件。给无人值守截图用（键盘注入进不了 MC，只能靠这个）。
        if (mc.player.tickCount % 10 == 0) {
            probeUi(mc);
        }
        if (mc.player.tickCount % 5 == 0) {
            probeCmd(mc);
            probeShot(mc);
        }
        if (!aiTested && Boolean.getBoolean("jiuwei.aitest") && mc.player.tickCount > 60) {            aiTested = true;
            // 自检：把 /jiuwei ai status 的配置输出晃出来，截图验证命令树注册成功
            mc.player.connection.sendCommand("jiuwei ai status");
        }
        if (!gunTested && Boolean.getBoolean("jiuwei.guntest")) {
            gunTested = true;
            runGunTest(mc);
        }
        if (Boolean.getBoolean("jiuwei.ysmtest")) {
            runYsmTest(mc);
        }
        if (UI_DEMO) {
            runUiDemo(mc);
        }
        if (Boolean.getBoolean("jiuwei.eggtalktest")) {
            runEggTalkDemo(mc);
        }
        if (Boolean.getBoolean("jiuwei.spawnuitest")) {
            runSpawnUiDemo(mc);
        }
        if (Boolean.getBoolean("jiuwei.shopuitest")) {
            runShopUiDemo(mc);
        }
        if (Boolean.getBoolean("jiuwei.spawnvillagetest")) {
            runSpawnVillageTest(mc);
        }
        if (Boolean.getBoolean("jiuwei.uitest2")) {
            runAnvilUiDemo(mc);
            runQuickBookUiDemo(mc);
        }
        if (Boolean.getBoolean("jiuwei.linetest")) {
            runLineTest(mc);
        }
        if (Boolean.getBoolean("jiuwei.disctest")) {
            runDiscTest(mc);
        }
        if (Boolean.getBoolean("jiuwei.ridetest")) {
            runRideTest(mc);
        }
        // 【自测】Q/E 槽里装了 SSC 能力时，每 10 秒按一次，验证"未链接也能代发"
        if (Boolean.getBoolean("jiuwei.ssctest") && mc.player.tickCount % 60 == 20) {
            runSscPressTest(mc);
        }
        boolean animOnly = Boolean.getBoolean("jiuwei.animtest");
        if (animOnly) {
            runAnimTest(mc);
        }
        if (ENABLED && !animOnly) {
            tickLoop(mc);
        }
    }

    private static boolean aiTested;

    /** 界面探针：读 gameDir/jiuwei_ui_probe.txt 的页码直接开界面，读完删文件 */
    /** 【自测】未链接态下直接代发 Q/E 槽里的 SSC 能力，日志能判定"找得到键 + 置按下成功" */
    private static void runSscPressTest(Minecraft mc) {
        if (!TacticalClientState.ready()) {
            return;
        }
        for (int which = 0; which < 2; which++) {
            if (!TacticalClientState.isSkill(which)) {
                continue;
            }
            String name = TacticalClientState.skillName(which);
            String bind = TacticalClientState.skillBindKey(which);
            boolean ok = com.ziyete.jiuwei.compat.SscDispatch.pressSkill(which, bind);
            com.mojang.logging.LogUtils.getLogger().info(
                    "[jiuwei-ssctest] 槽={} 技能={} 键名={} 代发={}", which, name, bind, ok);
        }
    }

    private static void probeCmd(Minecraft mc) {
        java.io.File file = new java.io.File(mc.gameDirectory, "jiuwei_cmd_probe.txt");
        if (!file.isFile()) {
            return;
        }
        try {
            String raw = new String(java.nio.file.Files.readAllBytes(file.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
            file.delete();
            if (mc.player != null && mc.player.connection != null) {
                for (String line : raw.split("\n")) {
                    String cmd = line.trim();
                    if (!cmd.isEmpty() && !cmd.startsWith("#")) {
                        mc.player.connection.sendCommand(cmd);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    /** 截图探针：gameDir 下存在 jiuwei_shot_probe.txt 就截一张到 jiuwei_shot.png 并删掉探针 */
    private static void probeShot(Minecraft mc) {
        java.io.File file = new java.io.File(mc.gameDirectory, "jiuwei_shot_probe.txt");
        if (!file.isFile()) {
            return;
        }
        file.delete();
        net.minecraft.client.Screenshot.grab(mc.gameDirectory, "jiuwei_shot.png", mc.getMainRenderTarget(),
                msg -> { });
    }

    private static void probeUi(Minecraft mc) {
        java.io.File file = new java.io.File(mc.gameDirectory, "jiuwei_ui_probe.txt");
        if (!file.isFile()) {
            return;
        }
        String raw = "";
        try {
            raw = new String(java.nio.file.Files.readAllBytes(file.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8).trim();
        } catch (Throwable ignored) {
        }
        file.delete();
        int page;
        try {
            page = Integer.parseInt(raw);
        } catch (Throwable t) {
            return;
        }
        com.mojang.logging.LogUtils.getLogger().info("[界面探针] 打开 {}", page);
        switch (page) {
            case 0 -> mc.setScreen(new com.ziyete.jiuwei.client.ui.JiuweiPanelScreen(
                    com.ziyete.jiuwei.client.ui.JiuweiPanelScreen.Tab.BAG));
            case 1 -> mc.setScreen(new com.ziyete.jiuwei.client.ui.JiuweiPanelScreen(
                    com.ziyete.jiuwei.client.ui.JiuweiPanelScreen.Tab.DRESS));
            case 2 -> mc.setScreen(new com.ziyete.jiuwei.client.ui.JiuweiPanelScreen(
                    com.ziyete.jiuwei.client.ui.JiuweiPanelScreen.Tab.WEAPON));
            case 3 -> mc.setScreen(new com.ziyete.jiuwei.client.ui.JiuweiPanelScreen(
                    com.ziyete.jiuwei.client.ui.JiuweiPanelScreen.Tab.SKILL));
            case 4 -> mc.setScreen(new com.ziyete.jiuwei.client.ui.JiuweiPanelScreen(
                    com.ziyete.jiuwei.client.ui.JiuweiPanelScreen.Tab.AI));
            case 5 -> mc.setScreen(new com.ziyete.jiuwei.client.ui.JiuweiEnchantScreen());
            case 6 -> mc.setScreen(new com.ziyete.jiuwei.client.ui.JiuweiPanelScreen(
                    com.ziyete.jiuwei.client.ui.JiuweiPanelScreen.Tab.MARK));
            // 8 = 原版背包界面（验证背包右侧效果列表，含模组追加的形态被动）
            case 8 -> mc.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
            default -> mc.setScreen(null);
        }
    }

    private static int eggTick = -1;

    /** 蛋对话字幕演示（-Djiuwei.eggtalktest=true）：开界面、等字幕冒完、截一张 */
    private static void runEggTalkDemo(Minecraft mc) {
        if (eggTick < 0) {
            eggTick = 0;
            java.util.List<String> lines = new java.util.ArrayList<>();
            lines.add("？？？：哎哎哎~有人吗？");
            lines.add("？？？：我在里面憋死了！！！");
            lines.add("？？？：能不能帮我一下！");
            lines.add(mc.player.getName().getString() + "：这不是我昨天丢掉的蛋吗？为什么会在这？");
            lines.add("？？？：哎！有人！你能不能帮我一下（输入 能 / 不能）");
            mc.setScreen(new com.ziyete.jiuwei.client.ui.JiuweiEggTalkScreen(lines, 0));
            com.mojang.logging.LogUtils.getLogger().info("[蛋字幕] 对话界面已打开");
            return;
        }
        eggTick++;
        if (eggTick == 80) {
            com.mojang.logging.LogUtils.getLogger().info("[蛋字幕] 截图已触发");
            net.minecraft.client.Screenshot.grab(mc.gameDirectory, mc.getMainRenderTarget(), msg -> { });
        }
    }

    private static int rideTick = 0;

    private static int spawnUiTick = -1;

    /** 出生方式选择界面演示（-Djiuwei.spawnuitest=true）：打开、等布局稳、截图 */
    private static void runSpawnUiDemo(Minecraft mc) {
        if (spawnUiTick < 0) {
            spawnUiTick = 0;
            mc.setScreen(new com.ziyete.jiuwei.client.ui.SpawnChoiceScreen());
            return;
        }
        spawnUiTick++;
        if (spawnUiTick == 40) {
            net.minecraft.client.Screenshot.grab(mc.gameDirectory, mc.getMainRenderTarget(), msg -> { });
            com.mojang.logging.LogUtils.getLogger().info("[出生界面] 截图已触发");
        }
    }

    private static int shopUiTick = -1;

    private static int villageTick = -1;

    private static int anvilTick = -1;

    private static int quickBookTick = -1;

    /** 九尾铁砧外观 + 村庄刷新：放一口钟装成村子，再在正前方 3 格放一个退开截图 */
    private static void runAnvilUiDemo(Minecraft mc) {
        if (anvilTick < 0) {
            anvilTick = 0;
            return;
        }
        anvilTick++;
        if (anvilTick == 60) {
            mc.setScreen(null);
            var base = mc.player.blockPosition();
            // 铁砧放正前方（+Z，南），镜头固定朝南，保证一定拍得到
            var anvil = new net.minecraft.core.BlockPos(base.getX(), base.getY(), base.getZ() + 6);
            mc.player.connection.sendCommand("setblock " + anvil.getX() + " " + anvil.getY() + " "
                    + anvil.getZ() + " jiuwei:jiuwei_anvil");
            mc.player.connection.sendCommand("time set day");
            String tp = "tp @s " + (base.getX() + 0.5D) + " " + (base.getY() + 1.0D) + " "
                    + (base.getZ() + 0.5D) + " 0 10";
            mc.player.connection.sendCommand(tp);
            com.mojang.logging.LogUtils.getLogger().info("[铁砧UI] 放置={} 观察点={}", anvil, base);
        }
        if (anvilTick == 140) {
            mc.setScreen(null);
            net.minecraft.client.Screenshot.grab(mc.gameDirectory, mc.getMainRenderTarget(), msg -> { });
            com.mojang.logging.LogUtils.getLogger().info("[铁砧UI] 外观截图已触发");
        }
        if (anvilTick == 240) {
            // 现成村庄放一个，验证「进村自动刷铁砧」
            var base = mc.player.blockPosition();
            mc.player.connection.sendCommand("place structure minecraft:village_plains "
                    + base.getX() + " " + base.getY() + " " + (base.getZ() + 20));
            mc.player.connection.sendCommand("tp @s " + (base.getX() + 0.5D) + " "
                    + (base.getY() + 12.0D) + " " + (base.getZ() + 0.5D) + " 0 20");
            com.mojang.logging.LogUtils.getLogger().info("[铁砧UI] 已请求生成村庄");
        }
        if (anvilTick == 430) {
            mc.setScreen(null);
            net.minecraft.client.Screenshot.grab(mc.gameDirectory, mc.getMainRenderTarget(), msg -> { });
            com.mojang.logging.LogUtils.getLogger().info("[铁砧UI] 村庄截图已触发");
        }
    }

    /** 附魔书使用结果卡（快速挖掘）外观 */
    private static void runQuickBookUiDemo(Minecraft mc) {
        if (quickBookTick < 0) {
            quickBookTick = 0;
            return;
        }
        quickBookTick++;
        if (quickBookTick == 490) {
            mc.player.connection.sendCommand("clear @s");
            mc.player.connection.sendCommand("give @s jiuwei:quick_rescue_book 1");
            mc.player.connection.sendCommand("give @s jiuwei:quick_mining_book 1");
            mc.player.connection.sendCommand(
                    "give @s minecraft:enchanted_book{StoredEnchantments:[{id:\"jiuwei:smelt\",lvl:1}]} 1");
            mc.player.connection.sendCommand("time set day");
            mc.player.connection.sendCommand("weather clear");
        }
        if (quickBookTick == 545) {
            mc.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
        }
        if (quickBookTick == 585) {
            net.minecraft.client.Screenshot.grab(mc.gameDirectory, mc.getMainRenderTarget(), msg -> { });
            com.mojang.logging.LogUtils.getLogger().info("[附魔书UI] 截图已触发");
        }
        // 顺手截一张「按键设置」界面，确认九尾面板那一行的新说明
        if (quickBookTick == 640) {
            mc.setScreen(new net.minecraft.client.gui.screens.controls.KeyBindsScreen(null, mc.options));
        }
        if (quickBookTick == 690) {
            net.minecraft.client.Screenshot.grab(mc.gameDirectory, mc.getMainRenderTarget(), msg -> { });
            com.mojang.logging.LogUtils.getLogger().info("[按键UI] 截图已触发");
        }
    }

    /** 村庄出生实测（-Djiuwei.spawnvillagetest=true）：发 /jiuwei spawn village，然后截图看落在哪 */
    private static void runSpawnVillageTest(Minecraft mc) {
        if (villageTick < 0) {
            villageTick = 0;
            return;
        }
        villageTick++;
        if (villageTick == 60) {
            mc.player.connection.sendCommand("jiuwei spawn village");
            com.mojang.logging.LogUtils.getLogger().info("[村庄出生] 已发送 /jiuwei spawn village");
        }
        if (villageTick == 160) {
            mc.setScreen(null);
            mc.player.connection.sendCommand("time set day");
            mc.player.connection.sendCommand("weather clear");
        }
        if (villageTick == 240) {
            net.minecraft.client.Screenshot.grab(mc.gameDirectory, mc.getMainRenderTarget(), msg -> { });
            com.mojang.logging.LogUtils.getLogger().info("[村庄出生] 截图已触发");
        }
    }

    /** 商店主界面演示（-Djiuwei.shopuitest=true）：按"已绑九尾"状态打开，确认找回蛋那格是隐藏的 */
    private static void runShopUiDemo(Minecraft mc) {
        if (shopUiTick < 0) {
            shopUiTick = 0;
            JiuweiClientState.setEggRestock(false);
            mc.setScreen(new com.ziyete.jiuwei.client.ui.JiuweiPanelScreen(
                    com.ziyete.jiuwei.client.ui.JiuweiPanelScreen.Tab.SHOP, true));
            return;
        }
        shopUiTick++;
        if (shopUiTick == 40) {
            net.minecraft.client.Screenshot.grab(mc.gameDirectory, mc.getMainRenderTarget(), msg -> { });
            com.mojang.logging.LogUtils.getLogger().info("[商店界面] 截图已触发");
        }
    }

    /**
     * 骑乘自检（-Djiuwei.ridetest=true，客户端侧）：等伙伴出现在附近后，对霜风狼发一次**真实右键交互**
     * （mc.gameMode.interact 就是鼠标右键走的那条路：客户端 mobInteract → 包 → 服务端 mobInteract），
     * 再过 40 tick 读自己有没有坐上狼，并打出乘客相对位置，验证座位不悬空。
     */
    private static int rideStep = 0;
    private static int rideAtTick = 0;

    private static void runRideTest(Minecraft mc) {
        if (mc.player == null || mc.level == null) {
            return;
        }
        rideTick++;
        if (rideTick < 40 || rideTick > 1600 || rideStep >= 2) {
            return;
        }
        if (rideStep == 0) {
            if (rideTick % 10 != 0) {
                return;
            }
            java.util.List<com.ziyete.jiuwei.entity.FrostwolfEntity> wolves =
                    mc.level.getEntitiesOfClass(com.ziyete.jiuwei.entity.FrostwolfEntity.class,
                            mc.player.getBoundingBox().inflate(24.0D),
                            w -> w.isAlive() && !w.isParked());
            if (wolves.isEmpty()) {
                return;
            }
            com.ziyete.jiuwei.entity.FrostwolfEntity wolf = wolves.get(0);
            double dist = Math.sqrt(wolf.distanceToSqr(mc.player));
            mc.gameMode.interact(mc.player, wolf, net.minecraft.world.InteractionHand.MAIN_HAND);
            com.mojang.logging.LogUtils.getLogger().info(
                    "[骑乘自检] 已对霜风狼发出右键交互 tick={} 狼位置={} 距离={}",
                    rideTick, wolf.blockPosition(), String.format("%.2f", dist));
            rideStep = 1;
            rideAtTick = rideTick;
            return;
        }
        if (rideStep == 1 && rideTick == rideAtTick + 40) {
            com.mojang.logging.LogUtils.getLogger().info(
                    "[骑乘自检] 自己是骑手？ vehicle={} 乘客相对Y={}",
                    mc.player.getVehicle() == null ? "无" : mc.player.getVehicle().getType().toShortString(),
                    mc.player.getVehicle() == null ? "-" :
                            String.format("%.3f", mc.player.getY() - mc.player.getVehicle().getY()));
            rideStep = 2;
        }
    }

    private static int discTick = 0;
    private static boolean discPlayed = false;

    /** 唱片自检（-Djiuwei.disctest=true）：给主手一张唱片，右键唱片机，读两次 TickCount 验证真的在放 */
    private static void runDiscTest(Minecraft mc) {
        if (mc.player == null) {
            return;
        }
        discTick++;
        if (discTick == 30) {
            // 拿到主手，截图能看到 16x16 图标
            mc.player.connection.sendCommand("item replace entity @s weapon.mainhand with jiuwei:music_disc_cream");
        }
        if (discTick == 60) {
            mc.player.connection.sendCommand("setblock -100 72 -344 minecraft:jukebox");
        }
        if (discTick == 90 && !discPlayed) {
            discPlayed = true;
            // 直接模拟一次右键：唱片机只有走 use 路径才会开始播放
            net.minecraft.core.BlockPos pos = new net.minecraft.core.BlockPos(-100, 72, -344);
            net.minecraft.world.phys.BlockHitResult hit = new net.minecraft.world.phys.BlockHitResult(
                    net.minecraft.world.phys.Vec3.atCenterOf(pos), net.minecraft.core.Direction.UP, pos, false);
            mc.gameMode.useItemOn(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND, hit);
            com.mojang.logging.LogUtils.getLogger().info("[唱片自检] 右键唱片机插入唱片");
        }
        if (discTick == 150 || discTick == 210) {
            // TickCount 在涨 = 原版唱片机真的在放这首
            mc.player.connection.sendCommand("data get block -100 72 -344 TickCount");
        }
    }

    private static int animTick = 0;

    /** 动作自检（-Djiuwei.animtest=true）：伪造"在走路 + 在挥拳"，验证九尾形态的动画会不会动 */
    private static void runAnimTest(Minecraft mc) {
        if (mc.player == null) {
            return;
        }
        animTick++;
        // 第三人称 + 一直按着前进，让角色真的在走
        if (animTick == 1 || animTick % 200 == 0) {
            mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
        }
        // 不走动，只把"走路速度"顶起来：idle 与 walk 交替，便于对比腿部是否在动
        mc.player.walkAnimation.setSpeed((animTick / 120) % 2 == 0 ? 1.0F : 0.0F);
        // 没链接就自动链接一次（只看形态动画）
        if (!com.ziyete.jiuwei.client.JiuweiClientState.isLinked() && animTick % 40 == 0) {
            com.ziyete.jiuwei.network.JiuweiNetwork.CHANNEL.sendToServer(
                    new com.ziyete.jiuwei.network.JiuweiNetwork.LinkPacket());
        }
        // 每 40 tick 挥一次拳：攻击动画
        if (animTick % 40 == 1) {
            mc.player.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
            com.mojang.logging.LogUtils.getLogger().info("[动作自检] tick={} 挥拳一次 已链接={}",
                    animTick, com.ziyete.jiuwei.client.JiuweiClientState.isLinked());
        }
    }

    private static int lineTick = 0;

    /** 台词自检（-Djiuwei.linetest=true）：直接往字幕条推四种台词，验证格式与字号 */
    private static void runLineTest(Minecraft mc) {
        // 直接抽台词池里的新句子，顺便验证语气
        String[] lines = {
                com.ziyete.jiuwei.dialogue.JiuweiLines.HORROR[0],
                com.ziyete.jiuwei.dialogue.JiuweiLines.HOSTILE[2],
                com.ziyete.jiuwei.dialogue.JiuweiLines.KILL[0],
                com.ziyete.jiuwei.dialogue.JiuweiLines.IDLE[1]
        };
        lineTick++;
        if (lineTick % 80 != 1) {
            return;
        }
        int kind = (lineTick / 80) % 3;
        String who = kind == 0 ? "紫夜" : (kind == 1 ? "冰九尾" : mc.player.getName().getString());
        String line = lines[(lineTick / 80) % lines.length];
        com.ziyete.jiuwei.client.JiuweiSubtitle.show(who, line, kind);
        com.mojang.logging.LogUtils.getLogger().info("[台词自检] kind={} {}：{}", kind, who, line);
    }

    /** UI 演示：每约 5 秒换一个界面 */
    private static void runUiDemo(Minecraft mc) {
        if (uiTick < 0) {
            uiTick = 0;
            mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
            return;
        }
        uiTick++;
        // 行囊页开好后自动截一张（确认"上面行囊 + 下面背包"这套箱子式布局没重叠）
        if (bagShotAt > 0 && uiTick >= bagShotAt) {
            bagShotAt = -1;
            com.mojang.logging.LogUtils.getLogger().info("[UI演示] 行囊页截图已触发");
            net.minecraft.client.Screenshot.grab(mc.gameDirectory, mc.getMainRenderTarget(), msg -> { });
        }
        // 武器页诊断：把背包里的枪械基础弹量打出来（验证 tacz 反射是否通）
        if (mc.player != null && uiTick % 80 == 0) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 9; i++) {
                net.minecraft.world.item.ItemStack st = mc.player.getInventory().getItem(i);
                if (st.isEmpty()) {
                    continue;
                }
                int base = com.ziyete.jiuwei.item.TaczLink.baseAmmo(st);
                sb.append("[").append(i).append("]").append(st.getHoverName().getString())
                        .append(" base=").append(base)
                        .append(" cur=").append(com.ziyete.jiuwei.item.TaczLink.currentAmmo(st))
                        .append(" lv=").append(com.ziyete.jiuwei.item.WeaponUpgrade.getLevel(st))
                        .append(" cap=").append(com.ziyete.jiuwei.item.TaczLink.capacityFor(st)).append(" ; ");
            }
            if (sb.length() > 0) {
                com.mojang.logging.LogUtils.getLogger().info("[枪械诊断] {}", sb);
            }
        }
        if (--uiCooldown > 0) {
            return;
        }
        uiCooldown = 110;
        // 可用 -Djiuwei.uitest.page=N 固定停在某一页，方便截图
        int fixed = Integer.getInteger("jiuwei.uitest.page", -1);
        int index = fixed >= 0 ? (fixed % 8) : (uiTick / 333) % 8;
        // 装扮页固定演示时顺手切一次服装 1，验证 YSM 联动是否真的换了外观
        if (index == 1 && !dressDemoSent) {
            dressDemoSent = true;
            com.ziyete.jiuwei.network.JiuweiNetwork.CHANNEL.sendToServer(
                    new com.ziyete.jiuwei.network.JiuweiNetwork.DressPacket(1));
        }
        com.mojang.logging.LogUtils.getLogger().info("[UI演示] 界面 {}", index);
        switch (index) {
            case 0 -> {
                mc.setScreen(new com.ziyete.jiuwei.client.ui.JiuweiPanelScreen(
                        com.ziyete.jiuwei.client.ui.JiuweiPanelScreen.Tab.BAG));
                bagShotAt = uiTick + 40;
            }
            case 1 -> mc.setScreen(new com.ziyete.jiuwei.client.ui.JiuweiPanelScreen(
                    com.ziyete.jiuwei.client.ui.JiuweiPanelScreen.Tab.DRESS));
            case 2 -> {
                mc.setScreen(new com.ziyete.jiuwei.client.ui.JiuweiPanelScreen(
                        com.ziyete.jiuwei.client.ui.JiuweiPanelScreen.Tab.WEAPON));
                bagShotAt = uiTick + 40;
            }
            case 3 -> mc.setScreen(new com.ziyete.jiuwei.client.ui.JiuweiPanelScreen(
                    com.ziyete.jiuwei.client.ui.JiuweiPanelScreen.Tab.SKILL));
            case 4 -> {
                mc.setScreen(new com.ziyete.jiuwei.client.ui.JiuweiPanelScreen(
                        com.ziyete.jiuwei.client.ui.JiuweiPanelScreen.Tab.AI));
                if (!aiSaveSent && Boolean.getBoolean("jiuwei.aisavetest")) {
                    aiSaveSent = true;
                    // 再用鼠标点一次"保存"和"开关"，走完整的界面点击路径
                    if (mc.screen instanceof com.ziyete.jiuwei.client.ui.JiuweiPanelScreen panel) {
                        int sw = mc.getWindow().getGuiScaledWidth();
                        int sh = mc.getWindow().getGuiScaledHeight();
                        int px = (sw - 340) / 2;
                        int py = (sh - 300) / 2;
                        panel.mouseClicked(px + 76 + 30, py + 36 + 166, 0);
                        panel.mouseClicked(px + 76 + 258 - 31, py + 36 + 4, 0);
                    }
                    // 自检：走面板同一条保存链路，验证包处理 + 回推同步
                    com.ziyete.jiuwei.network.JiuweiNetwork.CHANNEL.sendToServer(
                            new com.ziyete.jiuwei.network.JiuweiNetwork.AiSavePacket(false,
                                    com.ziyete.jiuwei.client.JiuweiAiState.baseUrl, "",
                                    com.ziyete.jiuwei.client.JiuweiAiState.model,
                                    com.ziyete.jiuwei.client.JiuweiAiState.persona));
                }
            }
            case 5 -> mc.setScreen(new com.ziyete.jiuwei.client.ui.JiuweiEnchantScreen());
            case 7 -> {
                // 铁砧换成的"九尾锻造台"：单页版（无左侧菜单），带上铁砧位置好让"修复与命名"按钮出现
                net.minecraft.core.BlockPos ap = mc.player == null ? net.minecraft.core.BlockPos.ZERO
                        : mc.player.blockPosition();
                mc.setScreen(new com.ziyete.jiuwei.client.ui.JiuweiPanelScreen(
                        com.ziyete.jiuwei.client.ui.JiuweiPanelScreen.Tab.WEAPON, true, ap));
                bagShotAt = uiTick + 40;
            }
            default -> mc.setScreen(null);
        }
    }

    /**
     * tacz 链路自检（-Djiuwei.guntest=true）：本地造一把 AK，验证
     * 反射读基础弹匣量、写当前弹量、按等级算扩容弹匣是否真的生效。
     */
    private static void runGunTest(Minecraft mc) {
        org.slf4j.Logger log = com.mojang.logging.LogUtils.getLogger();
        try {
            net.minecraft.world.item.Item item = net.minecraftforge.registries.ForgeRegistries.ITEMS
                    .getValue(new net.minecraft.resources.ResourceLocation("tacz", "modern_kinetic_gun"));
            log.info("[枪测] 枪械物品 = {}", item);
            if (item == null) {
                log.warn("[枪测] 找不到 tacz:modern_kinetic_gun，跳过");
                return;
            }
            net.minecraft.world.item.ItemStack st = new net.minecraft.world.item.ItemStack(item);
            int base0 = -1;
            try {
                base0 = com.ziyete.jiuwei.item.TaczLink.baseAmmo(st);
            } catch (Throwable ignored) {
            }
            boolean idOk = com.ziyete.jiuwei.item.TaczLink.setGunId(st, "tacz:ak47");
            int base = com.ziyete.jiuwei.item.TaczLink.baseAmmo(st);
            int cur = com.ziyete.jiuwei.item.TaczLink.currentAmmo(st);
            log.info("[枪测] setGunId={} base(-1={}) base={} cur={}", idOk, base0, base, cur);

            com.ziyete.jiuwei.item.WeaponUpgrade.setLevelForTest(st, 5);
            int cap5 = com.ziyete.jiuwei.item.TaczLink.capacityFor(st);
            int applied = com.ziyete.jiuwei.item.TaczLink.applyLevelCapacity(st);
            boolean set = com.ziyete.jiuwei.item.TaczLink.setAmmo(st, cap5);
            int after = com.ziyete.jiuwei.item.TaczLink.currentAmmo(st);
            log.info("[枪测] lv=5 倍数={} cap={} 写入主弹匣={} 现在配置={} base仍={} setAmmo={} 之后cur={}",
                    com.ziyete.jiuwei.item.WeaponUpgrade.magMultiplier(5), cap5, applied,
                    com.ziyete.jiuwei.item.TaczLink.liveAmmo(st),
                    com.ziyete.jiuwei.item.TaczLink.baseAmmo(st), set, after);

            int d0 = com.ziyete.jiuwei.item.TaczLink.dummyAmmo(st);
            int dm = com.ziyete.jiuwei.item.TaczLink.maxDummyAmmo(st);
            boolean sd = com.ziyete.jiuwei.item.TaczLink.setDummyAmmo(st, dm);
            int d1 = com.ziyete.jiuwei.item.TaczLink.dummyAmmo(st);
            log.info("[枪测] 备弹 before={} max={} set={} after={}", d0, dm, sd, d1);

            // 100 级经验封顶抽查
            log.info("[枪测] 经验: 0→{} 5→{} 7→{} 20→{}",
                    com.ziyete.jiuwei.item.WeaponUpgrade.costToNext(0),
                    com.ziyete.jiuwei.item.WeaponUpgrade.costToNext(5),
                    com.ziyete.jiuwei.item.WeaponUpgrade.costToNext(7),
                    com.ziyete.jiuwei.item.WeaponUpgrade.costToNext(20));

            if (mc.player != null) {
                mc.player.getInventory().setItem(0, st);
                mc.player.getInventory().setItem(2, new net.minecraft.world.item.ItemStack(
                        com.ziyete.jiuwei.JiuweiMod.ARMOR_PLATE.get(), 8));
                mc.player.getInventory().selected = 0;
            }
        } catch (Throwable t) {
            log.error("[枪测] 异常", t);
        }
    }

    /** YSM 命令探测（-Djiuwei.ysmtest=true）：逐条发命令，把返回的用法/报错留在聊天记录里 */
    private static int ysmStep = -1;
    private static int ysmCooldown = 60;

    private static void runYsmTest(Minecraft mc) {
        if (mc.player == null || mc.getConnection() == null) {
            return;
        }
        if (ysmStep < 0) {
            ysmStep = 0;
            return;
        }
        if (--ysmCooldown > 0) {
            return;
        }
        ysmCooldown = 60;
        String[] cmds = {
                "ysm",
                "ysm model",
                "ysm model set",
                "ysm model set @s",
                "ysm model set @s wine_fox/13_matured",
                "ysm model set @s wine_fox/01_taisho_maid 0",
        };
        if (ysmStep >= cmds.length) {
            return;
        }
        String cmd = cmds[ysmStep++];
        com.mojang.logging.LogUtils.getLogger().info("[YSM测试] 发送命令 /{}", cmd);
        mc.getConnection().sendCommand(cmd);
    }

    private static void tickLoop(Minecraft mc) {        if (tick < 0) {
            tick = 0;
            return;
        }
        tick++;
        if (--cooldown > 0) {
            return;
        }
        cooldown = STEP_TICKS;

        switch (step % 7) {
            case 0 -> {
                mc.player.getInventory().setItem(8, new net.minecraft.world.item.ItemStack(
                        com.ziyete.jiuwei.JiuweiMod.ARMOR_PLATE.get(), 8));
                say(mc, "[自测] 模拟按键 J -> 链接");
                JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.LinkPacket());
                mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
            }
            case 1 -> {
                say(mc, "[自测] 模拟按键 E -> 冰弹（属性在面板里选）");
                JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.SkillPacket(JiuweiNetwork.SKILL_CYCLE));
            }
            case 2 -> {
                say(mc, "[自测] 模拟按键 E -> 发射冰弹");
                JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.SkillPacket(JiuweiNetwork.SKILL_ICE));
            }
            case 3 -> {
                say(mc, "[自测] 模拟按键 Q -> 天罚");
                JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.SkillPacket(JiuweiNetwork.SKILL_SMITE));
            }
            case 4 -> {
                say(mc, "[自测] 模拟按键 X -> 改变天气");
                JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.SkillPacket(JiuweiNetwork.SKILL_WEATHER));
            }
            case 5 -> {
                say(mc, "[自测] 模拟按键 R -> 吟唱复活");
                JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.SkillPacket(JiuweiNetwork.SKILL_CHANT));
            }
            default -> {
                say(mc, "[自测] 模拟按键 J -> 解除链接");
                JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.LinkPacket());
            }
        }
        step++;
    }

    private static void say(Minecraft mc, String text) {
        mc.player.displayClientMessage(Component.literal(text), false);
        com.mojang.logging.LogUtils.getLogger().info(
                "[自测] 状态：生命上限={} 攻击={} 允许飞行={} 飞行中={} 位置=({}, {}, {})",
                mc.player.getMaxHealth(),
                String.format("%.1f", mc.player.getAttributeValue(
                        net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE)),
                mc.player.getAbilities().mayfly,
                mc.player.getAbilities().flying,
                String.format("%.1f", mc.player.getX()),
                String.format("%.1f", mc.player.getY()),
                String.format("%.1f", mc.player.getZ()));
    }
}
