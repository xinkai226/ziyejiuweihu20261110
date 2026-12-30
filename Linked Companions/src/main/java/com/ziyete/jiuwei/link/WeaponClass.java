package com.ziyete.jiuwei.link;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Snowball;
import net.minecraft.world.entity.projectile.ThrownEgg;
import net.minecraft.world.entity.projectile.ThrownEnderpearl;
import net.minecraft.world.entity.projectile.ThrownExperienceBottle;
import net.minecraft.world.entity.projectile.ThrownPotion;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.ItemStack;

import java.util.Locale;

/**
 * 0.6.16：倒地期间被敌方玩家打中，扣多少救援窗口 —— 按武器类别分档。
 * <p>
 * 用户口径：近战类、发射器类、狙击枪、弓、弩、投掷物 一下 -50 秒；
 * 霰弹枪（喷子）一下 -20 秒；其他一下 -1 秒。
 * <p>
 * TACZ 是 compileOnly 依赖，这里全部走反射取枪种，没装枪械模组时按物品 ID 关键词兜底，
 * 绝不因为拿不到类型就崩。
 */
public final class WeaponClass {

    /** 近战 / 发射器 / 狙击 / 弓弩 / 投掷物 */
    public static final int SEC_HEAVY = 50;
    /** 霰弹枪 */
    public static final int SEC_SHOTGUN = 20;
    /** 其他（手枪、步枪、冲锋枪、机枪、爆炸等） */
    public static final int SEC_OTHER = 1;

    private WeaponClass() {
    }

    /** 这一次命中扣多少秒 */
    public static int secondsFor(DamageSource source) {
        if (source == null) {
            return SEC_OTHER;
        }
        Entity direct = source.getDirectEntity();
        Entity main = source.getEntity();

        // 1) 投掷物：手雷 / 雪球 / 鸡蛋 / 药水 / 末影珍珠 / 经验瓶
        if (isThrowable(direct)) {
            return SEC_HEAVY;
        }

        // 2) 弓 / 弩 / 枪械子弹
        Player shooter = shooter(source);
        if (direct instanceof AbstractArrow) {
            if (shooter != null) {
                ItemStack held = shooter.getMainHandItem();
                if (held.getItem() instanceof CrossbowItem || held.getItem() instanceof BowItem) {
                    return SEC_HEAVY;
                }
                String gun = gunTypeName(held);
                if (gun != null) {
                    return secondsOfGun(gun);
                }
            }
            return SEC_HEAVY;
        }
        if (isGunBullet(direct)) {
            String gun = shooter == null ? null : gunTypeName(shooter.getMainHandItem());
            return gun == null ? SEC_HEAVY : secondsOfGun(gun);
        }

        // 3) 近战：直接实体就是打人的玩家本人
        if (main instanceof Player && (direct == main || direct == null)) {
            return SEC_HEAVY;
        }

        // 4) 爆炸 / 技能 / 其他结算：-1 秒
        return SEC_OTHER;
    }

    /** 给提示用：这一下是什么武器打的 */
    public static String labelOf(DamageSource source) {
        if (source == null) {
            return "伤害";
        }
        Entity direct = source.getDirectEntity();
        Entity main = source.getEntity();
        if (isThrowable(direct)) {
            return "投掷物";
        }
        Player shooter = shooter(source);
        if (direct instanceof AbstractArrow) {
            if (shooter != null && shooter.getMainHandItem().getItem() instanceof CrossbowItem) {
                return "弩";
            }
            if (shooter != null && shooter.getMainHandItem().getItem() instanceof BowItem) {
                return "弓";
            }
            return "箭";
        }
        if (isGunBullet(direct)) {
            String gun = shooter == null ? null : gunTypeName(shooter.getMainHandItem());
            return gun == null ? "枪械" : gun;
        }
        if (main instanceof Player && (direct == main || direct == null)) {
            return "近战";
        }
        return "爆炸";
    }

    /** 枪种 → 扣秒 */
    private static int secondsOfGun(String gunType) {
        String up = gunType.toUpperCase(Locale.ROOT);
        if (up.contains("SHOTGUN") || up.contains("SHOT_GUN") || up.contains("霰弹")) {
            return SEC_SHOTGUN;
        }
        if (up.contains("SNIPER") || up.contains("RPG") || up.contains("LAUNCHER")
                || up.contains("GRENADE") || up.contains("狙击") || up.contains("发射器")) {
            return SEC_HEAVY;
        }
        return SEC_OTHER;
    }

    private static Player shooter(DamageSource source) {
        Player p = Squad.owningPlayer(source.getEntity());
        if (p == null) {
            p = Squad.owningPlayer(source.getDirectEntity());
        }
        return p;
    }

    private static boolean isGunBullet(Entity e) {
        if (e == null) {
            return false;
        }
        String cn = e.getClass().getName().toLowerCase(Locale.ROOT);
        return cn.contains("tacz") || cn.contains("kineticbullet") || cn.contains("bullet");
    }

    private static boolean isThrowable(Entity e) {
        if (e == null) {
            return false;
        }
        if (e instanceof Snowball || e instanceof ThrownEgg || e instanceof ThrownPotion
                || e instanceof ThrownEnderpearl || e instanceof ThrownExperienceBottle) {
            return true;
        }
        String cn = e.getClass().getName().toLowerCase(Locale.ROOT);
        return cn.contains("grenade") || cn.contains("throwable") || cn.contains("flashbang");
    }

    /** 反射取 TACZ 枪种；拿不到就走物品 ID 关键词 */
    private static String gunTypeName(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        String guess = guessById(stack);
        try {
            Object item = stack.getItem();
            Class<?> gunItemCls = Class.forName("tacz.item.GunItem");
            if (!gunItemCls.isInstance(item)) {
                return guess;
            }
            Object gun = null;
            for (String m : new String[]{"getGun", "getGunData"}) {
                try {
                    gun = gunItemCls.getMethod(m).invoke(item);
                    if (gun != null) {
                        break;
                    }
                } catch (NoSuchMethodException ignored) {
                }
            }
            if (gun == null) {
                return guess;
            }
            Object type = null;
            for (String m : new String[]{"getType", "getGunType"}) {
                try {
                    type = gun.getClass().getMethod(m).invoke(gun);
                    if (type != null) {
                        break;
                    }
                } catch (NoSuchMethodException ignored) {
                }
            }
            if (type == null) {
                return guess;
            }
            for (String m : new String[]{"getName", "getTypeName", "name", "toString"}) {
                try {
                    Object v = type.getClass().getMethod(m).invoke(type);
                    if (v != null) {
                        String s = String.valueOf(v);
                        if (!s.isBlank() && s.chars().anyMatch(Character::isLetter)) {
                            return s;
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
            return guess;
        } catch (Throwable ignored) {
            return guess;
        }
    }

    /** 没装 / 取不到 TACZ 数据时，按物品 ID 猜枪种（足够覆盖常见枪包命名） */
    private static String guessById(ItemStack stack) {
        String id = stack.getItem().toString().toLowerCase(Locale.ROOT);
        if (id.contains("shotgun") || id.contains("spas") || id.contains("m1014")
                || id.contains("s686") || id.contains("db_") || id.contains("霰弹")) {
            return "SHOTGUN";
        }
        if (id.contains("sniper") || id.contains("awp") || id.contains("m24")
                || id.contains("kar98") || id.contains("mosin") || id.contains("狙击")) {
            return "SNIPER";
        }
        if (id.contains("rpg") || id.contains("launcher") || id.contains("grenade")) {
            return "RPG";
        }
        return null;
    }
}
