package com.ziyete.jiuwei.block;

import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 任务光柱的方块实体：只存两个数——柱子的颜色和高度，客户端渲染器照着画。
 * 不参与 tick，不做存盘逻辑（世界重进时任务本来也结束了）。
 */
public class QuestBeamBlockEntity extends BlockEntity {

    /** 绿色，0x2BFF66 */
    private int color = 0x2BFF66;
    private int height = 200;

    public QuestBeamBlockEntity(BlockPos pos, BlockState state) {
        super(JiuweiMod.QUEST_BEAM_BE.get(), pos, state);
    }

    public int getColor() {
        return color;
    }

    public void setColor(int color) {
        this.color = color;
    }

    public int getHeight() {
        return height;
    }

    public void setHeight(int height) {
        this.height = height;
    }
}
