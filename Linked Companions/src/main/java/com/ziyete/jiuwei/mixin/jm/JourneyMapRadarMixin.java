package com.ziyete.jiuwei.mixin.jm;

import com.ziyete.jiuwei.client.SquadClientState;
import com.ziyete.jiuwei.entity.FrostwolfEntity;
import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 旅行地图（JourneyMap 6.0.x）实体雷达：别把"别人家伙伴"的位置画到我的地图上。
 *
 * <p>问题：小地图 / 全屏地图上的那个伙伴点是 JourneyMap 自己的实体雷达画的，
 * 它对客户端能收到的所有动物一视同仁 —— 敌方玩家也能看到我方九尾和霜风狼在哪，
 * 等于免费透视伙伴位置。模组自己没有画过任何伙伴标记（{@code JourneyMapPhonePlugin}
 * 只画话机、撤离点、辐射区），所以只能从雷达入口过滤。
 *
 * <p>做法：在 {@code RadarDrawStepFactory#prepareSteps(List, Renderer, InGameMapProperties)}
 * 入口把列表过一遍 ——
 * <ul>
 *   <li>不是 {@code jiuwei:jiuwei_fox} / {@code jiuwei:frostwolf} → 原样保留；</li>
 *   <li>主人就是本机玩家 → 保留（自己的伙伴照样看得见）；</li>
 *   <li>主人在我的队伍里（名字在 {@code SquadClientState.members()} 里）→ 保留；</li>
 *   <li>其余（敌方玩家、陌生人、以及查不到主人的情况）→ 从雷达点里剔掉。</li>
 * </ul>
 *
 * <p>JourneyMap 是可选的整合包模组：这里用 {@code @Mixin(targets=...)} + 反射取实体，
 * 不引用任何 JourneyMap 内部类型，配置整体 {@code required=false}；没装旅行地图时
 * 这个 mixin 配置直接跳过，不会影响游戏启动。
 */
@Mixin(targets = "journeymap.client.render.draw.RadarDrawStepFactory")
public class JourneyMapRadarMixin {

    /**
     * @param dtos 雷达实体列表（EntityDTO）
     * @return 过滤后的列表；没东西要剔时返回原列表，避免每帧多建一次 List
     */
    @ModifyVariable(method = "prepareSteps", at = @At("HEAD"), argsOnly = true, remap = false)
    private List<?> jiuweiHideEnemyCompanions(List<?> dtos) {
        if (dtos == null || dtos.isEmpty()) {
            return dtos;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer me = mc.player;
        if (me == null || mc.level == null) {
            return dtos;
        }

        List<Object> result = new ArrayList<>(dtos.size());
        boolean changed = false;
        for (Object dto : dtos) {
            Entity e = entityOf(dto);
            if (shouldHide(e, me, mc)) {
                changed = true;
                continue;
            }
            result.add(dto);
        }
        return changed ? result : dtos;
    }

    /** 这个雷达点该不该藏：只藏"不属于我 / 不在我队里"的九尾与霜风狼 */
    private boolean shouldHide(Entity e, LocalPlayer me, Minecraft mc) {
        if (!(e instanceof JiuweiFoxEntity) && !(e instanceof FrostwolfEntity)) {
            return false;
        }
        UUID ownerId = ((OwnableEntity) e).getOwnerUUID();
        if (ownerId == null) {
            return false;   // 归属不明的（野生）不碰，免得误伤别人的正常实体
        }
        if (ownerId.equals(me.getUUID())) {
            return false;
        }
        Player owner = null;
        for (Player p : mc.level.players()) {
            if (p != null && ownerId.equals(p.getUUID())) {
                owner = p;
                break;
            }
        }
        if (owner == null) {
            // 主人没同步到本机（视野外的敌方伙伴）：按敌方处理，藏掉
            return true;
        }
        String name = owner.getName().getString();
        for (String member : SquadClientState.members()) {
            if (member != null && member.equalsIgnoreCase(name)) {
                return false;   // 队友的伙伴，看得见
            }
        }
        return true;
    }

    /** 从 EntityDTO 里取实体：getEntityRef() → WeakReference.get()（反射，避免引用 JourneyMap 内部类型） */
    private Entity entityOf(Object dto) {
        if (dto == null) {
            return null;
        }
        try {
            java.lang.reflect.Method m = dto.getClass().getMethod("getEntityRef");
            Object ref = m.invoke(dto);
            if (ref instanceof WeakReference<?> wr) {
                return wr.get() instanceof Entity en ? en : null;
            }
        } catch (Throwable ignored) {
            // 取不到就当"不是伙伴"，保留原样，宁可多画也不误删别人的点
        }
        return null;
    }
}
