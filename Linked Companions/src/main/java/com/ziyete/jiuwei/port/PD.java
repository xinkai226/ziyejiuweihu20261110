package com.ziyete.jiuwei.port;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;

/**
 * 对应 Fabric 侧的 port.PD：统一"取实体的持久 NBT"这一件事。
 * Forge 直接用 entity.getPersistentData()，这样两平台的业务代码就能共用同一份。
 */
public final class PD {

    private PD() {}

    public static CompoundTag of(Entity entity) {
        return entity.getPersistentData();
    }
}
