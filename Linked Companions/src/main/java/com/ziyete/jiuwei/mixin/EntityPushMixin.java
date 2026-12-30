package com.ziyete.jiuwei.mixin;

import com.ziyete.jiuwei.link.FrostwolfLink;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 玩家"没按键却一直在动"的兜底闸。
 *
 * <p>MC 的实体互推是 {@code Entity.pushEntities()} 里对被推方调用 {@code push(...)}，
 * 所以拦 Wolf 自己的 {@code push()}（WolfPackPushMixin）根本拦不住"狼推玩家" ——
 * 真正要拦的是玩家的 {@code isPushable()}：它返回 false 之后，原版 pushEntities
 * 连考虑都不会考虑玩家，任何实体（霜狼群、围上来的怪、船）都推不动。
 *
 * <p>只在这两种状态下生效，分离/下背后立刻恢复可推，不影响正常游戏：
 * <ul>
 *   <li>合体态（狼收在玩家身上）；</li>
 *   <li>0.6.48 新增：玩家正骑在伙伴（霜风狼 / 九尾）背上 —— 宠物态狼 0.9×1.2 比玩家宽、
 *       座位又和玩家身体重叠，两个盒子每 tick 互顶，就是"骑着不动也一直漂"的根。</li>
 * </ul>
 */
@Mixin(Entity.class)
public abstract class EntityPushMixin {

    @Inject(method = "isPushable", at = @At("HEAD"), cancellable = true)
    private void jiuweiLinkedNoPush(CallbackInfoReturnable<Boolean> cir) {
        if (!((Object) this instanceof ServerPlayer player)) {
            return;
        }
        if (FrostwolfLink.isLinked(player)) {
            cir.setReturnValue(false);
            return;
        }
        Entity vehicle = player.getVehicle();
        if (vehicle instanceof com.ziyete.jiuwei.entity.FrostwolfEntity
                || vehicle instanceof com.ziyete.jiuwei.entity.JiuweiFoxEntity) {
            cir.setReturnValue(false);
        }
    }
}
