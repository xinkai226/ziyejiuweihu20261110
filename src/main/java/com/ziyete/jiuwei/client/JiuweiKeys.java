package com.ziyete.jiuwei.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import org.lwjgl.glfw.GLFW;

/**
 * 九尾的按键绑定。默认：
 * J 链接 / 解除链接；Q 小技能1（吟唱）；E 小技能2（形态技能）；V 小技能3（冰锥）；X 大技能；
 * K 终极轮盘；F 互动（补给 / 面板）；C 滑铲。
 *
 * Q / E 的说明：玩家的键位是自定义过的（原版「丢弃物品」Q、「物品栏」E 都被挪走了），
 * 所以技能键直接用 Q / E 不会互相抢。0.3.97 曾临时改成 Z / G，0.3.99 起恢复 Q / E，
 * 并把那次自动写入的 Z / G 反向迁移回来（玩家自己设的其它键不动）。
 */
public final class JiuweiKeys {

    public static final String CATEGORY = "key.categories.jiuwei";

    public static final KeyMapping LINK = new KeyMapping("key.jiuwei.link",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_J, CATEGORY);
    /** 小技能1：吟唱（Q） */
    public static final KeyMapping ICE = new KeyMapping("key.jiuwei.ice",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_Q, CATEGORY);
    /** 小技能2：形态技能（E） */
    public static final KeyMapping WEATHER = new KeyMapping("key.jiuwei.weather",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_E, CATEGORY);
    /** 大技能：天罚（X） */
    public static final KeyMapping SMITE = new KeyMapping("key.jiuwei.smite",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_X, CATEGORY);
    /** 终极轮盘（K）：击杀 30 只之后开，选"究极巨化"或"核弹"，释放后 10 秒读秒 */
    public static final KeyMapping ULTIMATE = new KeyMapping("key.jiuwei.ultimate",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_K, CATEGORY);
    /** 九尾面板：准星对着九尾时，单击 F 补给，长按 2 秒开面板 */
    public static final KeyMapping PANEL = new KeyMapping("key.jiuwei.panel",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_F, CATEGORY);
    /** C 滑铲 */
    public static final KeyMapping SLIDE = new KeyMapping("key.jiuwei.slide",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_C, CATEGORY);
    /** U 连杀轮盘：按一下开轮盘，点一下把选中的那个连杀放出去（取代连杀模组的 3/4/5 三键） */
    public static final KeyMapping STREAK = new KeyMapping("key.jiuwei.streak",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_U, CATEGORY);
    // 0.6.76：撤离点不再单开一条 mapping。
    // 原来 EVAC 和 PANEL 都是 F，按键表里两行同键标红；撤离本来就是"对着撤离点按互动键"，
    // 现在统一由 PANEL（互动 F）的单击分支按优先级分派：辐射信标 > 撤离点 > 交任务 > 补给。

    private JiuweiKeys() {}

    public static void register(RegisterKeyMappingsEvent event) {
        event.register(LINK);
        event.register(ICE);
        event.register(WEATHER);
        event.register(SMITE);
        event.register(ULTIMATE);
        event.register(PANEL);
        event.register(SLIDE);
        // U 连杀轮盘只在装了 Killstreaks（killstreakcod）时才注册：
        // 没装就不在按键表里挂这条，也不该按 U 弹任何东西
        if (com.ziyete.jiuwei.compat.KillstreakCompat.installed()) {
            event.register(STREAK);
        }
    }

    /**
     * 0.3.97 曾把这两条的默认值强改成 Z / G 并写进 options.txt。
     * 玩家的原版 Q / E 早就自定义挪走了，Q / E 本来就空着，所以这里把那次改动还原：
     * 只有当前还停在 Z / G（也就是我们上次写的值）才改回 Q / E，玩家自己设的别的键不动。
     */
    public static void migrateLegacyKeys() {
        boolean changed = false;
        changed |= remapIf(ICE, GLFW.GLFW_KEY_Z, GLFW.GLFW_KEY_Q);
        changed |= remapIf(WEATHER, GLFW.GLFW_KEY_G, GLFW.GLFW_KEY_E);
        if (changed) {
            KeyMapping.resetMapping();
            net.minecraft.client.Minecraft.getInstance().options.save();
        }
    }

    private static boolean remapIf(KeyMapping mapping, int oldKey, int newKey) {
        if (mapping.getKey().getType() != InputConstants.Type.KEYSYM
                || mapping.getKey().getValue() != oldKey) {
            return false;
        }
        mapping.setKey(InputConstants.Type.KEYSYM.getOrCreate(newKey));
        return true;
    }
}
