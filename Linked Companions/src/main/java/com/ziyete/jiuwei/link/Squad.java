package com.ziyete.jiuwei.link;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.player.Player;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * 队伍白名单：判断"这两个东西是不是一伙的"。
 *
 * 认两种来源，任意一种命中就算自己人：
 * 1) 计分板队伍同名（/team join 那种）；
 * 2) config/jiuwei-squad.txt 里写死的玩家名，一行一个，# 开头是注释。
 *    文件改完 5 秒内自动生效，不用重启游戏。
 *
 * 用途：九尾不锁队友、不咬队友的九尾；同队玩家之间互不伤害；
 *      倒地求救只发给队友。
 */
public final class Squad {

    public static final Path WHITELIST_FILE = Path.of("config", "jiuwei-squad.txt");
    private static final long CACHE_MS = 5000L;

    private static volatile long loadedAt = Long.MIN_VALUE;
    private static volatile Set<String> names = Set.of();

    private Squad() {}

    /** 名单文件内容（5 秒缓存，改文件不用重启） */
    public static void refresh() {
        long now = System.currentTimeMillis();
        if (now - loadedAt < CACHE_MS) {
            return;
        }
        loadedAt = now;
        Set<String> set = new HashSet<>();
        try {
            if (Files.exists(WHITELIST_FILE)) {
                for (String line : Files.readAllLines(WHITELIST_FILE, StandardCharsets.UTF_8)) {
                    String t = line.trim();
                    if (t.isEmpty() || t.startsWith("#")) {
                        continue;
                    }
                    set.add(t.toLowerCase(Locale.ROOT));
                }
            }
        } catch (Exception ignored) {
            // 文件被占用 / 编码问题都当作空名单，不能因为这个把游戏卡住
        }
        names = set;
    }

    public static boolean inWhitelist(String name) {
        if (name == null || name.isEmpty()) {
            return false;
        }
        refresh();
        return names.contains(name.toLowerCase(Locale.ROOT));
    }

    /** 两个玩家是不是自己人：同队，或都在白名单里 */
    public static boolean sameSquad(Player a, Player b) {
        if (a == null || b == null) {
            return false;
        }
        if (a == b) {
            return true;
        }
        if (inWhitelist(a.getName().getString()) && inWhitelist(b.getName().getString())) {
            return true;
        }
        net.minecraft.world.scores.Team ta = a.getTeam();
        net.minecraft.world.scores.Team tb = b.getTeam();
        return ta != null && tb != null && !ta.getName().isEmpty()
                && ta.getName().equals(tb.getName());
    }

    /**
     * 这个实体的主人（自己就是玩家就返回自己；宠物/九尾返回主人）。
     *
     * 关键：枪械子弹（tacz 的 BulletEntity）、箭、雪球、TNT、药水云都不是
     * {@link OwnableEntity}，它们的归属在 {@code getOwner()} 上。以前只认
     * OwnableEntity，导致"队友开枪打队友"时拿不到开枪的人，友军伤害拦不住。
     * 这里逐层往上追（子弹 -> 发射者 -> 主人），最多追 4 层，防止环形引用。
     */
    public static Player owningPlayer(Entity e) {
        Entity cur = e;
        for (int depth = 0; depth < 4 && cur != null; depth++) {
            if (cur instanceof Player p) {
                return p;
            }
            // 霜狼群成员（0.6.55）：抓来的都是"没驯服的野生原版狼"，没有 Owner，
            // 主人只记在 persistent data 里。以前这里追不到主人，玩家砍自家狼群会照样掉血。
            String packOwner = cur.getPersistentData().getString(FrostwolfLink.TAG_PACK_OWNER);
            if (!packOwner.isEmpty() && cur.level() instanceof net.minecraft.server.level.ServerLevel sl) {
                try {
                    Player owner = sl.getServer().getPlayerList()
                            .getPlayer(java.util.UUID.fromString(packOwner));
                    if (owner != null) {
                        return owner;
                    }
                } catch (Throwable ignored) {
                }
            }
            Entity next = null;
            if (cur instanceof OwnableEntity own) {
                next = own.getOwner();
            }
            if (next == null && cur instanceof net.minecraft.world.entity.projectile.Projectile proj) {
                next = proj.getOwner();
            }
            if (next == null && cur instanceof net.minecraft.world.entity.item.PrimedTnt tnt) {
                next = tnt.getOwner();
            }
            if (next == null && cur instanceof net.minecraft.world.entity.AreaEffectCloud cloud) {
                next = cloud.getOwner();
            }
            // Forge 的复合实体（多判定的枪械子弹、巨化九尾的肢体等）：先回到主体，再继续往上追
            if (next == null && cur instanceof net.minecraftforge.entity.PartEntity<?> part) {
                next = part.getParent();
            }
            if (next == null && cur instanceof com.ziyete.jiuwei.entity.IceShardEntity shard) {
                next = shard.getOwner();
            }
            if (next == null) {
                return null;
            }
            cur = next;
        }
        return null;
    }

    /** other 是不是和 reference 一伙的（reference 可以是玩家，也可以是九尾） */
    public static boolean isFriendly(Entity reference, Entity other) {
        if (other == null) {
            return false;
        }
        if (other == reference) {
            return true;
        }
        Player mine = owningPlayer(reference);
        Player theirs = owningPlayer(other);
        if (theirs == null) {
            return false;
        }
        if (mine == null) {
            // 没有明确归属（比如野生的九尾）：只按白名单认人
            return inWhitelist(theirs.getName().getString());
        }
        return sameSquad(mine, theirs);
    }
}
