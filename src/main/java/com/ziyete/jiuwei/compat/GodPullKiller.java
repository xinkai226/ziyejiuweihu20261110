package com.ziyete.jiuwei.compat;

import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.world.level.LevelAccessor;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * 解除 The God（modid {@code god}）的"磁吸"状态。
 *
 * <p>根因：{@code net.mcreator.god.procedures.PlayerlookProcedure} 每个玩家 tick 都会检查世界变量
 * {@code pull}；只要 {@code pull = true} 且 {@code timerpull = 200}，就把玩家
 * {@code setDeltaMovement} 强行覆盖成 {@code (xg-x)*0.009, (yg-y)*0.009, (zg-z)*0.009}
 * —— 也就是<b>每 tick 把速度改成指向某个固定点的小向量</b>。
 *
 * <p>表现就是：
 * <ul>
 *   <li>走不动：迈一步就被拉回去（橡皮筋）</li>
 *   <li>掉不下去 / 掉落极慢：竖直速度同样被覆盖，人被吊在 {@code yg} 附近</li>
 *   <li>移速属性、身上效果全部正常 —— 所以在属性/效果里永远查不到原因</li>
 *   <li>落地判定常年 false（人悬在地面上方几十厘米）</li>
 * </ul>
 *
 * <p>{@code pull} 一旦被 Seraphine 死亡流程打开就<b>再也不会自己关掉</b>，于是永久"走不动"。
 *
 * <p>这里用反射（MCreator 的变量类不在编译期依赖里）每 5 tick 检查一次，发现 {@code pull = true}
 * 就把它改回 false，并打一行日志。不改动原模组任何其它逻辑（剧情、生成、台词都不受影响）。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class GodPullKiller {

    private static final Logger LOG = LoggerFactory.getLogger("jiuwei-god");

    private static boolean probed;
    private static Class<?> mapVarsClass;
    private static Method getMethod;
    private static Field pullField;

    private static long lastCheck;
    private static boolean loggedOnce;

    private GodPullKiller() {
    }

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.level == null || event.level.isClientSide()) {
            return;
        }
        long now = event.level.getGameTime();
        if (now - lastCheck < 5) {
            return;
        }
        lastCheck = now;
        try {
            if (!probed) {
                probed = true;
                mapVarsClass = Class.forName("net.mcreator.god.network.GodModVariables$MapVariables");
                getMethod = mapVarsClass.getMethod("get", LevelAccessor.class);
                pullField = mapVarsClass.getField("pull");
            }
            if (mapVarsClass == null) {
                return;
            }
            Object vars = getMethod.invoke(null, event.level);
            if (vars == null) {
                return;
            }
            if (pullField.getBoolean(vars)) {
                pullField.setBoolean(vars, false);
                if (!loggedOnce) {
                    loggedOnce = true;
                    LOG.info("[九尾] 已解除 The God 的磁吸（pull=true → false），玩家不再被钉在原地");
                }
            }
        } catch (ClassNotFoundException | NoSuchFieldException | NoSuchMethodException ignored) {
            // 没装 The God：静默跳过
            mapVarsClass = null;
        } catch (Throwable t) {
            // 反射失败绝不能影响游戏
            if (!loggedOnce) {
                loggedOnce = true;
                LOG.info("[九尾] 磁吸解除失败：{}", t.toString());
            }
        }
    }
}
