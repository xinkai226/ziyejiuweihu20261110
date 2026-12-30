package com.ziyete.jiuwei.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * 3×2 的墙贴（占 3 格宽、2 格高），贴图就是那张禁毒警示图。
 * 走原版 HangingEntity 那套：贴墙、被撞掉、周围没支撑自己掉，都白拿。
 */
public class PosterEntity extends HangingEntity {

    /** 宽 48 像素 = 3 格，高 32 像素 = 2 格 */
    public static final int POSTER_W = 48;
    public static final int POSTER_H = 32;

    public PosterEntity(EntityType<? extends PosterEntity> type, Level level) {
        super(type, level);
    }

    public PosterEntity(Level level, BlockPos pos, Direction facing) {
        super(com.ziyete.jiuwei.JiuweiMod.POSTER.get(), level, pos);
        setDirection(facing);
    }

    @Override
    public int getWidth() {
        return POSTER_W;
    }

    @Override
    public int getHeight() {
        return POSTER_H;
    }

    @Override
    public void dropItem(Entity breaker) {
        spawnAtLocation(new ItemStack(com.ziyete.jiuwei.JiuweiMod.POSTER_ITEM.get()), 0.0F);
    }

    @Override
    public void playPlacementSound() {
        playSound(SoundEvents.PAINTING_PLACE, 1.0F, 1.0F);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putByte("Facing", (byte) this.direction.get2DDataValue());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("Facing", 99)) {
            setDirection(Direction.from2DDataValue(tag.getInt("Facing")));
        }
    }
}
