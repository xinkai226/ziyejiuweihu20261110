package com.ziyete.jiuwei.event;

import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Optional;

/**
 * 工具附魔：
 * - 快速挖掘（+80%）：不再改 BreakSpeed，改由原版「急迫 IV」效果实现（ArmorPlates.tick 每 20 tick 续一次），
 *   这样客户端自己的挖掘进度就直接用急迫算，不会再出现"铭刻了但挖速没变"
 * - 熔炼（挖矿掉熔炉产物）：挖掉方块后，把紧接着生成的掉落物实体换成熔炉产物
 *   （不取消破坏流程、不动原版战利品表，只替换那一个 ItemEntity 的内容，最不容易和别的模组打架）
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class JiuweiToolEvents {

    /** 最近一次"带熔炼附魔挖掉方块"的位置与时刻，只认 2 tick 内、同一位置附近的掉落物 */
    private static long lastPos = Long.MIN_VALUE;
    private static long lastTick = Long.MAX_VALUE;

    private JiuweiToolEvents() {}

    @SubscribeEvent
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (!(event.getPlayer() instanceof ServerPlayer player)) {
            return;
        }
        if (player.level().isClientSide()) {
            return;
        }
        int level = EnchantmentHelper.getItemEnchantmentLevel(JiuweiMod.SMELT.get(),
                player.getMainHandItem());
        if (level <= 0) {
            lastTick = Long.MAX_VALUE;
            return;
        }
        lastPos = event.getPos().asLong();
        lastTick = player.level().getGameTime();
    }

    /**
     * 范围破坏：镐 / 斧 / 铲 挖掉一格后，把同一个平面上的 3×3 一起挖掉。
     * 平面按视角主轴决定（低头挖地 = 水平面，对着墙挖 = 竖直面）。
     * 潜行时不触发（留个手动开关）；只带走「这把工具本来就能正常挖」的方块，
     * 液体、基岩、带方块实体的（箱子 / 熔炉）一律不碰。
     */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onAreaBreak(BlockEvent.BreakEvent event) {
        if (event.isCanceled()) {
            return;
        }
        if (!(event.getPlayer() instanceof ServerPlayer player)) {
            return;
        }
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        areaBreak(player, level, event.getPos());
    }

    public static void areaBreak(ServerPlayer player, ServerLevel level, BlockPos origin) {
        if (player.isShiftKeyDown()) {
            return;
        }
        ItemStack tool = player.getMainHandItem();
        if (tool.isEmpty()) {
            return;
        }
        if (EnchantmentHelper.getItemEnchantmentLevel(JiuweiMod.AREA_BREAK.get(), tool) <= 0) {
            return;
        }
        net.minecraft.world.phys.Vec3 look = player.getLookAngle();
        double ax = Math.abs(look.x);
        double ay = Math.abs(look.y);
        double az = Math.abs(look.z);
        int extra = 0;
        for (int a = -1; a <= 1; a++) {
            for (int b = -1; b <= 1; b++) {
                if (a == 0 && b == 0) {
                    continue;
                }
                int x = origin.getX();
                int y = origin.getY();
                int z = origin.getZ();
                if (ax >= ay && ax >= az) {
                    y += a;
                    z += b;
                } else if (ay >= ax && ay >= az) {
                    x += a;
                    z += b;
                } else {
                    x += a;
                    y += b;
                }
                BlockPos pos = new BlockPos(x, y, z);
                if (!level.isLoaded(pos)) {
                    continue;
                }
                net.minecraft.world.level.block.state.BlockState state = level.getBlockState(pos);
                if (state.isAir() || state.getDestroySpeed(level, pos) < 0.0F) {
                    continue;
                }
                if (!tool.isCorrectToolForDrops(state)) {
                    continue;
                }
                if (state.hasBlockEntity()) {
                    continue;
                }
                if (level.destroyBlock(pos, true, player)) {
                    extra++;
                }
            }
        }
        if (extra > 0) {
            tool.hurtAndBreak(extra, player,
                    p -> p.broadcastBreakEvent(net.minecraft.world.entity.EquipmentSlot.MAINHAND));
        }
    }

    @SubscribeEvent
    public static void onItemSpawn(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || lastTick == Long.MAX_VALUE) {
            return;
        }
        if (!(event.getEntity() instanceof ItemEntity item)) {
            return;
        }
        if (event.getLevel().getGameTime() - lastTick > 2) {
            lastTick = Long.MAX_VALUE;
            return;
        }
        if (item.blockPosition().distSqr(BlockPos.of(lastPos)) > 9.0D) {
            return;
        }
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        ItemStack smelted = smelt(item.getItem(), level);
        if (smelted.isEmpty()) {
            return;
        }
        item.setItem(smelted);
    }

    /** 按原版熔炉配方把一堆物品换成产物（铁矿→铁锭、沙子→玻璃、生肉→熟肉都会走配方表） */
    private static ItemStack smelt(ItemStack input, ServerLevel level) {
        if (input.isEmpty()) {
            return ItemStack.EMPTY;
        }
        SimpleContainer container = new SimpleContainer(input);
        Optional<SmeltingRecipe> found =
                level.getRecipeManager().getRecipeFor(RecipeType.SMELTING, container, level);
        if (found.isEmpty()) {
            return ItemStack.EMPTY;
        }
        ItemStack result = found.get().getResultItem(level.registryAccess());        if (result.isEmpty()) {
            return ItemStack.EMPTY;
        }
        ItemStack copy = result.copy();
        copy.setCount(Math.min(result.getCount() * input.getCount(), copy.getMaxStackSize()));
        return copy;
    }
}
