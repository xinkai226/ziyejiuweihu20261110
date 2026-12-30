package com.ziyete.jiuwei.event;

import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraftforge.event.AnvilUpdateEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * 让 tacz 的枪能吃原版附魔书。
 *
 * 原版铁砧在「枪 + 附魔书」这一步会被 Item#isEnchantable 挡掉（tacz 的枪没开这个口子），
 * 所以在铁砧算结果之前接一手：书上的附魔原样贴到枪上，只消耗 1 本书。
 * 别的组合（工具 / 护甲 / 命名 / 修复）一律不管，交回原版铁砧。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class JiuweiAnvilBookEvents {

    private JiuweiAnvilBookEvents() {}

    /** 商店卖的「精确等级」书的标记：书上有这个 byte 就按书上写的等级原样贴，不吃 getMaxLevel 封顶 */
    public static final String TAG_EXACT = "jiuwei:exact";

    @SubscribeEvent
    public static void onAnvilUpdate(AnvilUpdateEvent event) {
        ItemStack exact = applyExactBook(event.getLeft(), event.getRight());
        if (!exact.isEmpty()) {
            event.setOutput(exact);
            event.setCost(1);
            event.setMaterialCost(1);
            return;
        }
        ItemStack out = applyBookToGun(event.getLeft(), event.getRight());
        if (out.isEmpty()) {
            return;
        }
        event.setOutput(out);
        event.setCost(1);
        event.setMaterialCost(1);
    }

    /**
     * 工具 / 装备 + 精确等级附魔书 → 按书上写的等级贴上去。
     * 原版铁砧会把等级截到 Enchantment.getMaxLevel（时运最高 3），
     * 我们卖到 10 级的时运书必须从这条路绕开封顶，否则 10000 买回来只能贴出 3 级。
     */
    public static ItemStack applyExactBook(ItemStack left, ItemStack book) {
        if (left.isEmpty() || book.isEmpty() || !book.is(Items.ENCHANTED_BOOK)) {
            return ItemStack.EMPTY;
        }
        CompoundTag bookTag = book.getTag();
        if (bookTag == null || !bookTag.getBoolean(TAG_EXACT)) {
            return ItemStack.EMPTY;
        }
        ListTag stored = EnchantedBookItem.getEnchantments(book);
        if (stored.isEmpty()) {
            return ItemStack.EMPTY;
        }
        ItemStack out = left.copy();
        boolean changed = false;
        for (int i = 0; i < stored.size(); i++) {
            CompoundTag tag = stored.getCompound(i);
            ResourceLocation id = ResourceLocation.tryParse(tag.getString("id"));
            if (id == null) {
                continue;
            }
            Enchantment enchantment = ForgeRegistries.ENCHANTMENTS.getValue(id);
            if (enchantment == null) {
                continue;
            }
            int want = Math.max(1, (int) tag.getShort("lvl"));
            // 该装备吃不下的附魔直接跳过（范围破坏只认镐/斧/铲）
            if (!enchantment.canEnchant(out)) {
                continue;
            }
            int have = EnchantmentHelper.getItemEnchantmentLevel(enchantment, out);
            if (want <= have) {
                continue;
            }
            out.enchant(enchantment, want);
            changed = true;
        }
        return changed ? out : ItemStack.EMPTY;
    }

    /** 枪 + 附魔书 → 贴好附魔的枪；不成立时返回空栈，让原版铁砧照旧处理 */
    public static ItemStack applyBookToGun(ItemStack gun, ItemStack book) {
        if (gun.isEmpty() || book.isEmpty() || !book.is(Items.ENCHANTED_BOOK)) {
            return ItemStack.EMPTY;
        }
        if (com.ziyete.jiuwei.item.TaczShop.gunIdOf(gun) == null) {
            return ItemStack.EMPTY;
        }
        ListTag stored = EnchantedBookItem.getEnchantments(book);
        if (stored.isEmpty()) {
            return ItemStack.EMPTY;
        }
        ItemStack out = gun.copy();
        boolean changed = false;
        for (int i = 0; i < stored.size(); i++) {
            CompoundTag tag = stored.getCompound(i);
            ResourceLocation id = ResourceLocation.tryParse(tag.getString("id"));
            if (id == null) {
                continue;
            }
            Enchantment enchantment = ForgeRegistries.ENCHANTMENTS.getValue(id);
            if (enchantment == null) {
                continue;
            }
            int want = Math.max(1, (int) tag.getShort("lvl"));
            // 跟原版铁砧一个规矩：枪吃不下这个附魔就不贴（爆炸弹药只认狙击、齐射只认发射器）
            if (!enchantment.canEnchant(out)) {
                continue;
            }
            int have = EnchantmentHelper.getItemEnchantmentLevel(enchantment, out);
            int target = Math.min(enchantment.getMaxLevel(), Math.max(have + 1, want));
            if (target <= have) {
                continue;
            }
            out.enchant(enchantment, target);
            changed = true;
        }
        return changed ? out : ItemStack.EMPTY;
    }
}
