package com.ziyete.jiuwei.mixin;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 霜狼群不许顶主人。
 *
 * <p>原版狼每 tick 会调 {@code push(Entity)} 把挡在旁边的玩家推开；霜风狼的被动
 * 一次能吸到 20 只原版狼围在主人身边，堆挤的结果就是"玩家没按任何键却一直往前走"
 * （用户 0.6.34 报的"我没有操作还是有明显的移动"，实机已验证：清掉狼群立刻停住，
 * 狼群一补充又开始被推着走）。
 *
 * <p>这里只拦"被推的是它记下的主人"这一种，狼群之间、狼推别的怪照旧，
 * 也不影响原版驯服狼的行为。
 */
@Mixin(Wolf.class)
public class WolfPackPushMixin {

    @Inject(method = "push", at = @At("HEAD"), cancellable = true)
    private void jiuwei$noPushOwner(Entity entity, CallbackInfo ci) {
        if (!(entity instanceof Player player)) {
            return;
        }
        Wolf self = (Wolf) (Object) this;
        String owner = self.getPersistentData().getString("jiuwei:pack_owner");
        if (owner.isEmpty()) {
            return;
        }
        if (owner.equals(player.getUUID().toString())) {
            ci.cancel();
        }
    }
}
