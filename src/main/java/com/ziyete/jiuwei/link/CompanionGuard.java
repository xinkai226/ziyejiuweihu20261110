package com.ziyete.jiuwei.link;

import com.ziyete.jiuwei.entity.FrostwolfEntity;
import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.entity.player.Player;

/**
 * 伙伴免伤（0.6.56）：伙伴只吃"PvP 伤害"。
 *
 * 允许：
 *   - 敌方玩家本人（近战 / 枪械 / 爆炸弹药 / 终极技能，只要伤害源能追到人）；
 *   - 敌方玩家的九尾与霜风狼（含它们发出的冰刃、冰锥等投射物）；
 *   - 虚空（掉出世界必须能受伤，否则会永远卡在虚空里 —— 不死也不回）。
 * 屏蔽：
 *   - 原版怪与模组怪、怪物射出的箭、苦力怕 / TNT 这种无主的爆炸；
 *   - 环境（摔落、岩浆、溺水、火焰、挤压、窒息）；
 *   - 队友、自己。
 *
 * 也就是说：僵尸砍不动伙伴、苦力怕炸不死伙伴，只有对面玩家那边能打掉它的血。
 */
public final class CompanionGuard {

    private CompanionGuard() {}

    /**
     * 这个受击者算不算"有主人的伙伴"（九尾 / 霜风狼 / 霜狼群成员）。是就返回主人。
     * 敌方队伍的伙伴也算（一样只吃 PvP 伤害），拿不到主人的野生生物不算。
     */
    public static Player companionOwner(Entity victim) {
        Player owner = Squad.owningPlayer(victim);
        if (owner == null) {
            return null;
        }
        if (victim instanceof JiuweiFoxEntity || victim instanceof FrostwolfEntity) {
            return owner;
        }
        // 霜狼群：抓来的原版狼，主人记在 persistent data 里（Squad.owningPlayer 已经能追到）
        if (victim instanceof Wolf
                && !victim.getPersistentData().getString(FrostwolfLink.TAG_PACK_OWNER).isEmpty()) {
            return owner;
        }
        return null;
    }

    /** 这一发伤害算不算"对面玩家那一侧"打来的 */
    public static boolean isPvpSource(Player victimOwner, DamageSource source) {
        if (source == null) {
            return false;
        }
        // 虚空例外：不放行的话伙伴会卡在虚空里永不死，也就永远不归位
        if (source.is(DamageTypes.FELL_OUT_OF_WORLD)) {
            return true;
        }
        Entity attacker = source.getEntity() != null ? source.getEntity() : source.getDirectEntity();
        if (attacker == null) {
            return false;   // 摔落 / 岩浆 / 溺水 / 火焰 / 挤压：无源，全屏蔽
        }
        Player attackerOwner = Squad.owningPlayer(attacker);
        if (attackerOwner == null) {
            return false;   // 怪物、怪物射的箭、无主爆炸（苦力怕、普通 TNT）
        }
        // 同队（含自己）交给原有的友伤拦截
        if (Squad.sameSquad(victimOwner, attackerOwner)) {
            return false;
        }
        // PVP 总开关：/jiuwei pvp on|off 优先，没设过就回落到服务器 server.properties / 局域网勾选
        net.minecraft.server.MinecraftServer server = victimOwner.getServer();
        if (server != null && !PvpSwitch.enabled(server)) {
            return false;
        }
        return true;
    }
}
