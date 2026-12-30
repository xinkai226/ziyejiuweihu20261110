package com.ziyete.jiuwei.link;

import com.mojang.logging.LogUtils;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import org.slf4j.Logger;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 护甲自检：逐 tick 盯玩家血量。
 *
 * 出现"血量掉了、护甲板一动不动"就是护甲板没吃到这一发（要么伤害绕过了
 * LivingHurtEvent，要么护甲读数为 0），这时把最近一次伤害的来源一起打出来，
 * 方便定位是哪个模组/哪种伤害类型漏的。
 */
public final class DamageWatch {

    private static final Logger LOG = LogUtils.getLogger();

    private static final class Snap {
        float hp;
        int plates;
        long lastLog;
        String src = "-";
        long srcTick = -1000;
    }

    private static final Map<UUID, Snap> SNAPS = new HashMap<>();

    /** 每次 LivingHurtEvent 记一下这次伤害的样子，供下一 tick 对比用 */
    public static void onHurt(ServerPlayer player, DamageSource source, float amount) {
        Snap s = SNAPS.computeIfAbsent(player.getUUID(), k -> new Snap());
        Entity attacker = source.getEntity();
        Entity direct = source.getDirectEntity();
        s.src = "类型=" + source.getMsgId()
                + " 量=" + amount
                + " 攻击=" + (attacker == null ? "null" : shortName(attacker))
                + " 直接=" + (direct == null ? "null" : shortName(direct));
        s.srcTick = player.level().getGameTime();
    }

    /** 每秒跑：血量掉了但护甲板没掉 → 记一条 */
    public static void tick(MinecraftServer server) {
        long now = server.overworld().getGameTime();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            Snap s = SNAPS.computeIfAbsent(p.getUUID(), k -> new Snap());
            float hp = p.getHealth();
            int plates = ArmorPlates.getCurrent(p);
            if (s.hp > 0.0F && hp < s.hp - 0.01F && plates == s.plates && p.isAlive()) {
                // 护甲板已经扣光了（0/450）本来就该直接掉血，这不是漏拦，不用记
                if (plates > 0 && now - s.lastLog > 40L) {
                    s.lastLog = now;
                    boolean fresh = now - s.srcTick <= 5L;
                    LOG.info("[护甲自检] {} 血量 {}→{} 但护甲板没动({}/{}) 最近伤害={}",
                            p.getName().getString(), String.format("%.1f", s.hp), String.format("%.1f", hp),
                            plates, ArmorPlates.getMax(p) * ArmorPlates.PER_PLATE,
                            fresh ? s.src : "（这一发没走 LivingHurtEvent，直接从血量上抹掉了）");
                }
            }
            s.hp = hp;
            s.plates = plates;
        }
    }

    /** 玩家退世界/重生：把快照清掉，免得拿旧血量对比出假记录 */
    public static void forget(UUID id) {
        SNAPS.remove(id);
    }

    private static String shortName(Entity e) {
        String n = e.getClass().getSimpleName();
        String name = e.getName().getString();
        return n + (name.isEmpty() ? "" : "(" + name + ")");
    }
}
