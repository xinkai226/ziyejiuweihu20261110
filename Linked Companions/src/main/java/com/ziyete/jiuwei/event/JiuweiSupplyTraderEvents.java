package com.ziyete.jiuwei.event;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.entity.SupplyTrader;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.WanderingTrader;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * 「九尾补给兵」：F 键右键交互，分单击与长按两种结果。
 *
 * <ul>
 *   <li>单击（松手时不到 2 秒）→ 补弹药 / 护甲板 / 投掷物；</li>
 *   <li>长按满 2 秒 → 打开连杀装载界面（需要装了 Killstreaks）。</li>
 * </ul>
 *
 * <p>实现上是「服务端只挡界面、不立刻补给」：客户端在松手时发 {@code SupplyRefillPacket}，
 * 服务端还留一条兜底——点到补给兵后 {@value #FALLBACK_TICKS} tick 内没收到任何包，
 * 就当作单击补一次，这样即使客户端逻辑失效也不会出现"点了商人什么都不给"。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class JiuweiSupplyTraderEvents {

    /** 兜底：点到商人后最多等这么久（tick）就补一次；客户端长按判定是 2000ms，留了 1 秒余量 */
    private static final int FALLBACK_TICKS = 60;

    /** 玩家 → 刚点过的补给兵（实体 id + 位置 + 到期 tick） */
    private record Pending(int entityId, Vec3 pos, long expire) {}

    private static final Map<UUID, Pending> PENDING = new HashMap<>();

    private JiuweiSupplyTraderEvents() {}

    @SubscribeEvent
    public static void onInteractSpecific(PlayerInteractEvent.EntityInteractSpecific event) {
        handle(event, event.getTarget());
    }

    @SubscribeEvent
    public static void onInteract(PlayerInteractEvent.EntityInteract event) {
        handle(event, event.getTarget());
    }

    private static void handle(PlayerInteractEvent event, Entity target) {
        if (event.getEntity().level().isClientSide()) {
            return;
        }
        if (!(target instanceof WanderingTrader trader) || !SupplyTrader.isSupply(trader)) {
            return;
        }
        // 原版流浪商人会弹交易界面，必须挡掉
        event.setCancellationResult(net.minecraft.world.InteractionResult.SUCCESS);
        event.setCanceled(true);
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        long now = player.level().getGameTime();
        Pending old = PENDING.get(player.getUUID());
        // 同一只商人连点不要反复重置计时，否则长按永远走不到开界面
        if (old != null && old.entityId() == trader.getId() && now < old.expire() + 200) {
            return;
        }
        PENDING.put(player.getUUID(), new Pending(trader.getId(), trader.position(), now + FALLBACK_TICKS));
    }

    /** 客户端松手（短按）：补给一次 */
    public static void onSupplyReleased(ServerPlayer player) {
        PENDING.remove(player.getUUID());
        refill(player);
    }

    /**
     * 客户端按满 2 秒：确认玩家确实刚点过补给兵且还在旁边，返回 true 表示放行开界面。
     */
    public static boolean onStreakHold(ServerPlayer player) {
        Pending pending = PENDING.remove(player.getUUID());
        if (pending == null) {
            return false;
        }
        return player.position().distanceTo(pending.pos()) <= 8.0;
    }

    private static void refill(ServerPlayer player) {
        // 辐射维度里：补给兵顺手把辐射防护重置满（免费，60 秒一次），和补弹同一次点击
        if (player.level().dimension().equals(com.ziyete.jiuwei.command.JiuweiCommands.RAD_DIM)) {
            // 潜行单击 = 买高级防毒头盔（8000）；普通单击 = 免费补满辐射防护 + 补弹
            if (player.isShiftKeyDown()) {
                com.ziyete.jiuwei.economy.RadShop.buyAdvancedHelmet(player);
                return;
            }
            com.ziyete.jiuwei.worldgen.RadSupply.reset(player);
            sendRadMenu(player);
        }
        if (com.ziyete.jiuwei.link.Supply.refillNow(player, player.blockPosition())) {
            player.displayClientMessage(net.minecraft.network.chat.Component
                    .literal("九尾补给兵：弹、板、投掷物，都给你带上了")
                    .withStyle(net.minecraft.ChatFormatting.AQUA), false);
        }
    }

    /** 补给兵的辐射货架：聊天里三个可点按钮（点一下就走 /jiuwei radshop ...） */
    private static void sendRadMenu(ServerPlayer player) {
        player.sendSystemMessage(net.minecraft.network.chat.Component
                .literal("§b☢ 补给兵货架 §7（点下面按钮直接买，钱不够会提示）"));
        player.sendSystemMessage(net.minecraft.network.chat.Component
                .literal("[普通防毒头盔 $4500]")
                .withStyle(style -> style
                        .withColor(net.minecraft.ChatFormatting.AQUA)
                        .withClickEvent(new net.minecraft.network.chat.ClickEvent(
                                net.minecraft.network.chat.ClickEvent.Action.RUN_COMMAND,
                                "/jiuwei radshop helmet"))));
        player.sendSystemMessage(net.minecraft.network.chat.Component
                .literal("[高级防毒头盔 $8000 · 按住 Shift 再点补给兵]")
                .withStyle(net.minecraft.ChatFormatting.LIGHT_PURPLE));
        player.sendSystemMessage(net.minecraft.network.chat.Component
                .literal("[抗辐射药 ×4 $4000]")
                .withStyle(style -> style
                        .withColor(net.minecraft.ChatFormatting.GREEN)
                        .withClickEvent(new net.minecraft.network.chat.ClickEvent(
                                net.minecraft.network.chat.ClickEvent.Action.RUN_COMMAND,
                                "/jiuwei radshop pill"))));
    }

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) {
            return;
        }
        SupplyTrader.tick(level);
        // 九尾铁砧：进村就立一只（一个村子只立一只，位置记在存档里）
        com.ziyete.jiuwei.block.JiuweiAnvilSpawner.tick(level);
        // 紫色信标：每个村子一只，摆在村子中心（钟旁边），一个村子只放一只
        com.ziyete.jiuwei.block.RadiationBeaconVillageSpawner.tick(level);
        // 话机：新玩家首次立刻铺 3 台；村庄保底 2 台；每 60 秒按附近数量补 1 台（64 格内最多 3 台）
        com.ziyete.jiuwei.block.PhoneSpawner.tick(level);
        // 辐射区进场闸门：确认窗口 / 倒计时推进（只处理主世界）
        com.ziyete.jiuwei.worldgen.RadEntry.tick(level);
        // 辐射维度的劫掠者枪手开火（每 tick 内部限流到 4 tick 一次）
        if (level.dimension().equals(com.ziyete.jiuwei.command.JiuweiCommands.RAD_DIM)) {
            com.ziyete.jiuwei.worldgen.RadRaider.tick(level);
            // 辐射图怪物密度：按玩家附近数量补、离人太远的清掉、圈内满装强化
            com.ziyete.jiuwei.worldgen.RadSpawner.tick(level);
            // 乌鸦：击杀多 / 有玩家倒下就在头顶盘旋
            com.ziyete.jiuwei.worldgen.RadCrow.tick(level);
        }
        // 辐射图"打完即销毁"：辐射期里人全走光 → 标作废；下次有人进图 → 新一轮重建
        com.ziyete.jiuwei.worldgen.RadMapReset.tick(level);
        expirePending(level);
    }

    /** 兜底：过了期限还没等到客户端包，就按单击处理 */
    private static void expirePending(ServerLevel level) {
        if (PENDING.isEmpty()) {
            return;
        }
        long now = level.getGameTime();
        Iterator<Map.Entry<UUID, Pending>> it = PENDING.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Pending> e = it.next();
            if (now < e.getValue().expire()) {
                continue;
            }
            it.remove();
            ServerPlayer player = level.getServer().getPlayerList().getPlayer(e.getKey());
            if (player != null && player.level() == level) {
                refill(player);
            }
        }
    }

    /** 进世界 / 换维度时把当前维度的话机坐标推一遍，旅行地图才有路点 */
    @SubscribeEvent
    public static void onLogin(net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            com.ziyete.jiuwei.block.PhoneSpawner.syncTo(player);
            notifyAutoTune(player);
        }
    }

    @SubscribeEvent
    public static void onChangedDimension(net.minecraftforge.event.entity.player.PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            com.ziyete.jiuwei.block.PhoneSpawner.syncTo(player);
        }
    }

    /** 装了连杀模组且开了自动优化：进服提醒一次要重启，避免玩家以为优化没生效 */
    private static void notifyAutoTune(ServerPlayer player) {
        if (!com.ziyete.jiuwei.compat.KillstreakCompat.installed()
                || !com.ziyete.jiuwei.compat.KillstreakAutoTune.enabled()) {
            return;
        }
        player.displayClientMessage(net.minecraft.network.chat.Component
                .literal("九尾兼容：连杀模组已应用轻量优化，配置与贴图改动需重启客户端生效")
                .withStyle(net.minecraft.ChatFormatting.GRAY), false);
    }
}
