package com.ziyete.jiuwei.link;

import com.ziyete.jiuwei.compat.SscFormState;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 0.6.78：SSC 形态一变，服务端算出的技能清单就换了，这里只在这种时候补发一次整包。
 *
 * <p>为什么需要它：技能清单是服务端按"当前形态"算好随 {@link com.ziyete.jiuwei.network.TacticalSyncPacket}
 * 下发的，而形态变化（变身 / 变回人形 / 切阶）不会触发 Q/E 槽自身的 sync。
 * 不补发的话，玩家变身后打开战术装备界面，看到的还是上一次那个形态的清单。
 *
 * <p>按 20 tick（1 秒）核对一次，只比对形态字符串，不做别的，开销可以忽略。
 */
public final class SscFormSync {

    private static final Map<UUID, String> LAST = new HashMap<>();

    private SscFormSync() {}

    public static void tick(ServerPlayer p) {
        if (p == null) {
            return;
        }
        if (!SscFormState.installed()) {
            return;
        }
        String form = SscFormState.formId(p);
        if (form == null || form.isEmpty()) {
            return;
        }
        String prev = LAST.put(p.getUUID(), form);
        if (prev != null && !prev.equals(form)) {
            // 形态换了：把整包（槽内容 + 新形态的技能清单）重发一遍
            TacticalSlots.sync(p);
        }
    }

    public static void forget(UUID id) {
        LAST.remove(id);
    }
}
