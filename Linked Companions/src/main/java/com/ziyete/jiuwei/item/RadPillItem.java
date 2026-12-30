package com.ziyete.jiuwei.item;

import com.ziyete.jiuwei.worldgen.RadiationProtection;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * 抗辐射药剂：吃下去给防护池 +60 秒（封顶 300）。
 * 加成直接写在这个物品的 finishUsingItem 里，两平台不用另外挂事件。
 *
 * 堆叠上限 64；商人价按定稿（补给商人 4000 / 九尾狐 3000）在后面接。
 */
public class RadPillItem extends Item {

    public static final int POOL_SECONDS = 60;

    public RadPillItem(Properties properties) {
        super(properties);
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        ItemStack result = super.finishUsingItem(stack, level, entity);
        if (entity instanceof ServerPlayer player) {
            RadiationProtection.addPool(player, POOL_SECONDS);
        }
        return result;
    }
}
