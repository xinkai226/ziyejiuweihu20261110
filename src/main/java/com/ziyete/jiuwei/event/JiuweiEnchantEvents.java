package com.ziyete.jiuwei.event;

import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.List;

/**
 * 附魔台刷九尾附魔书：潜行 + 右键附魔台，消耗 3 级经验换一本随机九尾铭刻书。
 * 不潜行时仍是打开原版附魔台。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class JiuweiEnchantEvents {

    private JiuweiEnchantEvents() {}

    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getLevel().isClientSide()) {
            return;
        }
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (!event.getLevel().getBlockState(event.getPos()).is(Blocks.ENCHANTING_TABLE)) {
            return;
        }
        if (!player.isShiftKeyDown()) {
            return;
        }
        event.setCanceled(true);
        if (player.experienceLevel < 3 && !player.getAbilities().instabuild) {
            player.displayClientMessage(Component.literal("附魔台刷书需要 3 级经验")
                    .withStyle(ChatFormatting.RED), true);
            return;
        }
        if (!player.getAbilities().instabuild) {
            player.giveExperienceLevels(-3);
        }
        ItemStack stack = randomBook(player.getRandom().nextInt(BOOKS.size()));
        if (!player.getInventory().add(stack)) {
            player.drop(stack, false);
        }
        if (event.getLevel() instanceof ServerLevel level) {
            level.playSound(null, event.getPos(), SoundEvents.ENCHANTMENT_TABLE_USE,
                    SoundSource.BLOCKS, 1.0F, 1.0F);
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.ENCHANT,
                    event.getPos().getX() + 0.5D, event.getPos().getY() + 1.2D, event.getPos().getZ() + 0.5D,
                    40, 0.4D, 0.6D, 0.4D, 0.5D);
        }
        player.displayClientMessage(Component.literal("附魔台凝成了一本铭刻书："
                        + stack.getHoverName().getString()).withStyle(ChatFormatting.LIGHT_PURPLE), false);
    }

    private static final List<java.util.function.Supplier<ItemStack>> BOOKS = List.of(
            () -> new ItemStack(JiuweiMod.BOOK_BREATH.get()),
            () -> new ItemStack(JiuweiMod.BOOK_HEAVY.get()),
            () -> new ItemStack(JiuweiMod.BOOK_OXYGEN.get()),
            () -> new ItemStack(JiuweiMod.BOOK_SWIM.get()),
            () -> new ItemStack(JiuweiMod.BOOK_BREAKFREE.get()),
            () -> new ItemStack(JiuweiMod.BOOK_HUNGER.get()),
            () -> new ItemStack(JiuweiMod.BOOK_LASTSTAND.get()),
            () -> new ItemStack(JiuweiMod.BOOK_QUICKEXIT.get()),
            () -> new ItemStack(JiuweiMod.BOOK_FERVOR.get()),
            () -> new ItemStack(JiuweiMod.QUICK_RESCUE_BOOK.get()),
            () -> new ItemStack(JiuweiMod.QUICK_MINING_BOOK.get()),
            // 「快速换弹」已并入快手，附魔台不再发这本（旧物品仍存在，存档兼容）
            () -> new ItemStack(JiuweiMod.BOOK_QUICK_HAND.get()),
            () -> new ItemStack(JiuweiMod.MAX_HEALTH_BOOK.get()),
            // 熔炼 / 齐射 / 爆炸弹药：原版附魔书
            () -> JiuweiMod.enchantBook(JiuweiMod.SMELT.get(), 1),
            () -> JiuweiMod.enchantBook(JiuweiMod.SALVO.get(), 1),
            () -> JiuweiMod.enchantBook(JiuweiMod.EXPLOSIVE_AMMO.get(), 1));

    private static ItemStack randomBook(int index) {
        return BOOKS.get(Math.floorMod(index, BOOKS.size())).get();
    }
}
