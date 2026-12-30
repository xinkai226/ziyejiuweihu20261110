package com.ziyete.jiuwei.event;

import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.HoeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.item.ShovelItem;
import net.minecraft.world.item.SwordItem;
import net.minecraftforge.event.ItemAttributeModifierEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.UUID;

/**
 * 原版近战武器手感微调：只改“前摇”（攻击速度），伤害由九尾基线统一接管，
 * 所以这里的数值只影响挥动手感，不影响实际伤害。
 *
 * 剑 2.0 / 斧 1.2 / 镐 1.5 / 锹 1.4 / 锄 1.6（都是叠在原版攻速上的加成）
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class JiuweiItemTuning {

    private JiuweiItemTuning() {}

    private static final UUID SPEED_UUID = UUID.fromString("1f3c5d77-2b64-4e19-8a0d-7c5b9e2f4a10");

    @SubscribeEvent
    public static void onModify(ItemAttributeModifierEvent event) {
        if (event.getSlotType() != EquipmentSlot.MAINHAND) {
            return;
        }
        ItemStack stack = event.getItemStack();
        if (stack.isEmpty()) {
            return;
        }
        double bonus = 0.0D;
        if (stack.getItem() instanceof SwordItem) {
            bonus = 0.40D;
        } else if (stack.getItem() instanceof AxeItem) {
            bonus = 0.40D;
        } else if (stack.getItem() instanceof PickaxeItem) {
            bonus = 0.30D;
        } else if (stack.getItem() instanceof ShovelItem) {
            bonus = 0.40D;
        } else if (stack.getItem() instanceof HoeItem) {
            bonus = 0.60D;
        }
        if (bonus <= 0.0D) {
            return;
        }
        event.addModifier(Attributes.ATTACK_SPEED,
                new AttributeModifier(SPEED_UUID, "jiuwei_windup", bonus,
                        AttributeModifier.Operation.ADDITION));
    }
}
