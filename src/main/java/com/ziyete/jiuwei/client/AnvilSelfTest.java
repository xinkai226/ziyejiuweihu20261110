package com.ziyete.jiuwei.client;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 0.4.140 临时自测（只在启动参数带 -Djiuwei.selftest=anvil 时跑，正式游玩完全不影响）：
 * 1) 服务端把残耐久钻石剑 + 铁锭塞进锻造台引擎，确认 createResult 算出了结果和代价；
 * 2) 取结果，确认扣经验、修耐久、消耗材料（原版 AnvilMenu.onTake 干的活）；
 * 3) 放一个九尾铁砧再调 block.use()，模拟右键，确认客户端真的弹出面板；
 * 4) 面板里再放一把残耐久剑 + 铁锭，留 20 秒给我截图，然后把结论写进 gameDir/jiuwei_selftest.txt。
 */
public final class AnvilSelfTest {

    private int wait;
    private int phase;
    private final StringBuilder sb = new StringBuilder();

    public static void install() {
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.register(new AnvilSelfTest());
    }

    private void line(String s) {
        sb.append(s).append('\n');
    }

    private void flush(Minecraft mc) {
        try {
            Path p = mc.gameDirectory.toPath().resolve("jiuwei_selftest.txt");
            Files.writeString(p, sb.toString());
        } catch (Throwable ignored) {
        }
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        MinecraftServer server = mc.getSingleplayerServer();
        if (server == null) {
            return;
        }
        this.wait++;
        if (phase == 0 && this.wait > 120) {
            phase = 1;
            server.execute(() -> {
                try {
                    ServerPlayer sp = server.getPlayerList().getPlayers().isEmpty()
                            ? null : server.getPlayerList().getPlayers().get(0);
                    if (sp == null) {
                        line("失败：拿不到 ServerPlayer");
                        return;
                    }
                    sp.getInventory().clearContent();
                    ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
                    sword.setDamageValue(sword.getMaxDamage() - 50);
                    sword.setHoverName(net.minecraft.network.chat.Component.literal("原名字"));
                    sp.getInventory().setItem(9, sword);
                    sp.getInventory().setItem(10, new ItemStack(Items.DIAMOND, 3));
                    sp.experienceLevel = 30;
                    line("初始：经验=" + sp.experienceLevel + " 剑耐久=" + sword.getDamageValue() + "/" + sword.getMaxDamage());
                    com.ziyete.jiuwei.menu.AnvilForgeService.open(sp, sp.blockPosition());
                    line("open 后：" + com.ziyete.jiuwei.menu.AnvilForgeService.debugState(sp));
                    com.ziyete.jiuwei.menu.AnvilForgeService.handleAction(sp, (byte) 0, 9, 0, "");
                    line("放武器后：" + com.ziyete.jiuwei.menu.AnvilForgeService.debugState(sp));
                    com.ziyete.jiuwei.menu.AnvilForgeService.handleAction(sp, (byte) 1, 10, 0, "");
                    line("放 1 个铁锭后：" + com.ziyete.jiuwei.menu.AnvilForgeService.debugState(sp));
                    com.ziyete.jiuwei.menu.AnvilForgeService.handleAction(sp, (byte) 4, 0, 0, "自测剑");
                    line("改名后：" + com.ziyete.jiuwei.menu.AnvilForgeService.debugState(sp));
                    com.ziyete.jiuwei.menu.AnvilForgeService.handleAction(sp, (byte) 3, 0, 0, "");
                    line("取结果后：经验=" + sp.experienceLevel + " 背包=" + inventory(sp)
                            + " 引擎=" + com.ziyete.jiuwei.menu.AnvilForgeService.debugState(sp));
                } catch (Throwable t) {
                    line("服务端自测异常：" + t);
                }
            });
        }
        if (phase == 1 && this.wait > 160) {
            phase = 2;
            server.execute(() -> {
                try {
                    ServerPlayer sp = server.getPlayerList().getPlayers().get(0);
                    BlockPos pos = sp.blockPosition().offset(2, 0, 0);
                    var st = com.ziyete.jiuwei.JiuweiMod.JIUWEI_ANVIL.get().defaultBlockState();
                    sp.level().setBlockAndUpdate(pos, st);
                    line("放了九尾铁砧：" + pos);
                    // 模拟玩家右键
                    var res = st.use(sp.level(), sp, InteractionHand.MAIN_HAND,
                            new BlockHitResult(Vec3.atCenterOf(pos), net.minecraft.core.Direction.UP, pos, false));
                    line("右键 use() 返回=" + res);
                    BlockPos p2 = sp.blockPosition();
                    sp.getInventory().setItem(9, ItemStack.EMPTY);
                    sp.getInventory().setItem(10, ItemStack.EMPTY);
                    ItemStack sword2 = new ItemStack(Items.DIAMOND_SWORD);
                    sword2.setDamageValue(sword2.getMaxDamage() - 200);
                    sp.getInventory().setItem(9, sword2);
                    sp.getInventory().setItem(10, new ItemStack(Items.DIAMOND, 5));
                    sp.experienceLevel = 30;
                    com.ziyete.jiuwei.menu.AnvilForgeService.handleAction(sp, (byte) 6, 0, 0, "");
                    // 先放材料（钻石）：左槽空、材料槽空时应该自动进材料槽
                    com.ziyete.jiuwei.menu.AnvilForgeService.handleAction(sp, (byte) 1, 10, 0, "");
                    line("先放钻石后：" + com.ziyete.jiuwei.menu.AnvilForgeService.debugState(sp));
                    com.ziyete.jiuwei.menu.AnvilForgeService.handleAction(sp, (byte) 0, 9, 0, "");
                    line("再放武器后：" + com.ziyete.jiuwei.menu.AnvilForgeService.debugState(sp));
                } catch (Throwable t) {
                    line("右键自测异常：" + t);
                }
            });
        }
        if (phase == 2 && this.wait > 200) {
            phase = 3;
            mc.execute(() -> {
                line("客户端界面=" + (mc.screen == null ? "null" : mc.screen.getClass().getSimpleName())
                        + " 状态 slot0=" + JiuweiAnvilState.slot0 + " slot1=" + JiuweiAnvilState.slot1
                        + " slot2=" + JiuweiAnvilState.slot2 + " cost=" + JiuweiAnvilState.cost
                        + " name=" + JiuweiAnvilState.name + " active=" + JiuweiAnvilState.active);
                flush(mc);
            });
        }
        if (phase == 3 && this.wait > 1200) {
            phase = 4;
            mc.execute(() -> {
                line("60 秒后界面=" + (mc.screen == null ? "null" : mc.screen.getClass().getSimpleName())
                        + " 状态 slot0=" + JiuweiAnvilState.slot0 + " slot1=" + JiuweiAnvilState.slot1
                        + " slot2=" + JiuweiAnvilState.slot2 + " cost=" + JiuweiAnvilState.cost);
                flush(mc);
                mc.stop();
            });
        }
    }

    private static String inventory(ServerPlayer sp) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < sp.getInventory().getContainerSize(); i++) {
            ItemStack s = sp.getInventory().getItem(i);
            if (!s.isEmpty()) {
                b.append(i).append(':').append(s.getHoverName().getString())
                        .append("x").append(s.getCount())
                        .append("(dmg").append(s.getDamageValue()).append(')').append(' ');
            }
        }
        return b.toString();
    }
}

