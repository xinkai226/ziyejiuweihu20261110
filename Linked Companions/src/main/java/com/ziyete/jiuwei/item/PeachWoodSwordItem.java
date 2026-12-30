package com.ziyete.jiuwei.item;

import com.ziyete.jiuwei.entity.PeachSwordEntity;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.Tier;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * 桃木剑：中式驱邪法器，近战一柄，也能当投掷兵器。
 *
 * 左键：200 点近战伤害（走原版攻击，免疫型怪物由 TrueDamage 兜底补真伤）。
 * 右键：照三叉戟的手感 —— 按住出现举矛蓄力动作（UseAnim.SPEAR）、可以一直按住（72000 tick），
 *       松手投出；按够 10 tick 才投得出去，1 秒（20 tick）满蓄 500，10~20 tick 按比例 250~500。
 * 忠诚：有忠诚 → 命中/落地后飞回手里；没有忠诚 → 留在原地掉在地上，得自己走过去捡。
 * 每次投掷 -1 耐久（不管有没有忠诚）。耐久 120，可用樱花木板修复。
 */
public class PeachWoodSwordItem extends SwordItem {

    /** 三叉戟那种"可以一直按着"的使用时长 */
    public static final int MAX_USE_DURATION = 72000;
    /** 松手能投出去的最低蓄力（同三叉戟 10 tick） */
    public static final int MIN_TICKS = 10;
    /** 满蓄所需 tick（1 秒） */
    public static final int CHARGE_TICKS = 20;
    /** 近战伤害（同时是 TrueDamage 兜底用的数值） */
    public static final float MELEE_DAMAGE = 200.0F;
    /** 蓄力刚够时的最低投掷伤害 */
    public static final float THROW_MIN = 250.0F;
    /** 满蓄投掷伤害 */
    public static final float THROW_MAX = 500.0F;

    /** 桃木材质：耐久 120、可附魔、用樱花木板修 */
    public static final Tier TAOMU_TIER = new Tier() {
        @Override
        public int getUses() {
            return 120;
        }

        @Override
        public float getSpeed() {
            return 5.0F;
        }

        @Override
        public float getAttackDamageBonus() {
            return 0.0F;
        }

        @Override
        public int getLevel() {
            return 1;
        }

        @Override
        public int getEnchantmentValue() {
            return 22;
        }

        @Override
        public Ingredient getRepairIngredient() {
            // 樱花木板就是最像桃木的原版木板，直接拿来当修复材料
            return Ingredient.of(Items.CHERRY_PLANKS);
        }
    };

    public PeachWoodSwordItem() {
        super(TAOMU_TIER, 200, -2.4F, new Item.Properties());
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        player.startUsingItem(hand);
        return InteractionResultHolder.consume(stack);
    }

    /** 和三叉戟一样：按住不放，直到松手 */
    @Override
    public int getUseDuration(ItemStack stack) {
        return MAX_USE_DURATION;
    }

    /** 三叉戟那套举矛蓄力动作 */
    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.SPEAR;
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity entity, int timeLeft) {
        if (!(entity instanceof Player player)) {
            return;
        }
        int used = MAX_USE_DURATION - timeLeft;
        // 同三叉戟：没按够 10 tick 不投
        if (used < MIN_TICKS) {
            return;
        }
        float ratio = Math.min(1.0F, (used - MIN_TICKS) / (float) (CHARGE_TICKS - MIN_TICKS));
        float damage = THROW_MIN + (THROW_MAX - THROW_MIN) * ratio;

        ItemStack thrown = stack.copyWithCount(1);
        // 剑离手就磨损 1 点，回不回来都一样
        thrown.setDamageValue(thrown.getDamageValue() + 1);
        if (thrown.getDamageValue() >= thrown.getMaxDamage()) {
            // 耐久见底：这一下剑碎在手里，不再投出
            if (!player.getAbilities().instabuild) {
                stack.shrink(1);
            }
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                    SoundEvents.ITEM_BREAK, SoundSource.PLAYERS, 0.8F, 1.0F);
            return;
        }

        if (!level.isClientSide) {
            PeachSwordEntity proj = new PeachSwordEntity(level, player, thrown);
            proj.setThrowDamage(damage);
            proj.shootFromRotation(player, player.getXRot(), player.getYRot(), 0.0F,
                    1.6F + 0.8F * ratio, 0.5F);
            level.addFreshEntity(proj);
        }

        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }
        level.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.TRIDENT_THROW, SoundSource.PLAYERS, 0.8F, 1.15F);
        if (level instanceof ServerLevel serverLevel) {
            serverLevel.sendParticles(ParticleTypes.CRIT,
                    player.getX(), player.getY() + 1.2D, player.getZ(),
                    10, 0.25D, 0.25D, 0.25D, 0.06D);
        }
    }

    @Override
    public boolean canApplyAtEnchantingTable(ItemStack stack, Enchantment enchantment) {
        // 剑本来能附的照旧；再把三叉戟的忠诚开放给桃木剑
        if (enchantment == Enchantments.LOYALTY) {
            return true;
        }
        return enchantment.category.canEnchant(this);
    }

    @Override
    public boolean isEnchantable(ItemStack stack) {
        return true;
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, level, tooltip, flag);
        tooltip.add(Component.translatable("jiuwei.tip.peachsword.1").withStyle(net.minecraft.ChatFormatting.GRAY));
        tooltip.add(Component.translatable("jiuwei.tip.peachsword.2")
                .withStyle(net.minecraft.ChatFormatting.GRAY));
        tooltip.add(Component.translatable("jiuwei.tip.peachsword.3")
                .withStyle(net.minecraft.ChatFormatting.DARK_AQUA));
        tooltip.add(Component.translatable("jiuwei.tip.peachsword.4")
                .withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
    }

    @Override
    public boolean isValidRepairItem(ItemStack stack, ItemStack repairCandidate) {
        return repairCandidate.is(Items.CHERRY_PLANKS) || super.isValidRepairItem(stack, repairCandidate);
    }
}
