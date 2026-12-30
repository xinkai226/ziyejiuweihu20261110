package com.ziyete.jiuwei.entity;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.registries.ForgeRegistries;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 恐怖模组的生物判定。
 *
 * 判定顺序：
 * 1. 怪物分类是 MONSTER —— 直接算敌对（原版僵尸、骷髅、绝大多数模组怪）
 * 2. 注册命名空间命中内置恐怖清单
 * 3. 注册命名空间命中 config/jiuwei-horror.txt 里后来追加的模组
 *
 * 以后装了新的恐怖模组，不用改代码：把 modid 写进 config/jiuwei-horror.txt
 * （一行一个，支持 # 注释），或者游戏里执行 /jiuwei horror add <modid>。
 */
public final class HorrorMobs {

    public static final List<String> HORROR_NAMESPACES = List.of(
            "scp", "scplockdown", "cave_dweller", "from_the_depths", "dweller",
            "horror", "nightmare", "the_grue", "grue", "midnight", "sons_of_sins",
            "backrooms", "herobrine", "the_man_from_the_fog", "fog", "man", "terror",
            "weeping_angels", "possession", "knocker", "the_knocker",
            "apollyon", "anomaly", "whos_there", "endofherobrine",
            // 0.4.131：蜘蛛恐惧（ARACHNID 2.0，含泰坦巨蟒）与蛇灾（Ophidiophobia，全套蛇）
            "arachnid", "ophidiophobia",
            // 0.4.165：The God（modid god）。它的 Seraphine / FallenGod 有 1000 血，
            // 且血量 ≤950 时 KickProcedure 会先把自己补满，枪械和普通武器永远磨不掉；
            // 放进名单后九尾主动接管，三击走 TrueDamage.erase 抹除（巨额伤害 + 强制清零）。
            "god");

    /**
     * 按"完整实体 ID"单独放行的几个怪（它们所在的模组里还有剧情 NPC，不能整包放进敌对清单）。
     * 虚假的治疗（Desiderio）的那只"树形"怪就是这里补的：它不是 MONSTER 分类，
     * 以前九尾不认它、玩家自己打又会被它的机制挡掉，表现就是"打不死"。
     */
    public static final Set<String> HORROR_IDS = Set.of(
            "desiderio:anomaly",
            "desiderio:desiderio",
            "desiderio:tree",
            "anomaly:anomaly_chase",
            "anomaly:anomaly_ghost",
            // 0.6.30：It's Not My Dog（itsnotmydog）的结局怪 Beast。
            // 那个模组整包按命名空间放进敌对清单会连剧情里的狗一起撕，所以只点名这只：
            // 它的普通伤害被剧情拦着（结局要走铁砧 / 对话选择），放进名单后九尾接管、三击真伤抹除。
            "itsnotmydog:beast");

    /**
     * 0.4.131：ARACHNID / Ophidiophobia 里混着“不是怪”的实体 ——
     * 蛇蛋（ophidiophobia:egg_*）、蛇的刷怪标记、蜘蛛断肢、毒镖。
     * 整包按命名空间放进来会被九尾当成猎物，尤其是蛇蛋会被直接撕掉，
     * 所以这几类单独排除，不进敌对判定。
     */
    private static final Set<String> HORROR_NON_HOSTILE = Set.of(
            "egg_", "_spawn", "severed_limb", "venom_dart");

    /** 完整实体 ID 的路径部分是否属于“不是怪”那一档 */
    private static boolean isNonHostilePath(String fullId) {
        int colon = fullId.indexOf(':');
        String path = colon >= 0 ? fullId.substring(colon + 1) : fullId;
        for (String mark : HORROR_NON_HOSTILE) {
            if (path.equals(mark)) {
                return true;
            }
            if (mark.endsWith("_") && path.startsWith(mark)) {
                return true;
            }
            if (mark.startsWith("_") && path.endsWith(mark)) {
                return true;
            }
        }
        return false;
    }

    /** config/jiuwei-horror.txt 里追加的命名空间 */
    private static final Set<String> EXTRA = new LinkedHashSet<>();
    /** config/jiuwei-horror-learned.txt 里按完整实体 ID 记录的行为学习结果 */
    private static final Set<String> LEARNED = new LinkedHashSet<>();
    private static boolean loaded;

    private HorrorMobs() {}

    public static Path configFile() {
        return FMLPaths.CONFIGDIR.get().resolve("jiuwei-horror.txt");
    }

    public static Path learnedFile() {
        return FMLPaths.CONFIGDIR.get().resolve("jiuwei-horror-learned.txt");
    }

    /** 读配置；文件不存在就生成一份带说明的空模板 */
    public static synchronized void reload() {
        EXTRA.clear();
        LEARNED.clear();
        readList(configFile(), EXTRA, true);
        readList(learnedFile(), LEARNED, false);
        loaded = true;
        com.mojang.logging.LogUtils.getLogger().info("[恐怖] 清单加载完成：额外命名空间 {} 个，行为学习 {} 个",
                EXTRA.size(), LEARNED.size());
    }

    private static void readList(Path file, Set<String> target, boolean writeTemplateIfMissing) {
        try {
            if (!Files.exists(file)) {
                if (writeTemplateIfMissing) {
                    Files.createDirectories(file.getParent());
                    Files.writeString(file, String.join("\n",
                            "# 九尾狐：额外恐怖模组清单（一行一个 modid，# 开头是注释）",
                            "# 例：scplockdown",
                            "# 加完在游戏里执行 /jiuwei horror reload 即可生效，不用重启",
                            ""), StandardCharsets.UTF_8);
                }
                return;
            }
            for (String raw : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                String line = raw.trim();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                int colon = line.indexOf(':');
                String id = (colon > 0 ? line.substring(0, colon) : line).trim().toLowerCase(Locale.ROOT);
                if (!id.isEmpty()) {
                    target.add(id);
                }
            }
        } catch (IOException e) {
            com.mojang.logging.LogUtils.getLogger().warn("[恐怖] 读取 {} 失败：{}", file, e.toString());
        }
    }

    private static void ensureLoaded() {
        if (!loaded) {
            reload();
        }
    }

    public static List<String> extraNamespaces() {
        ensureLoaded();
        return new ArrayList<>(EXTRA);
    }

    public static List<String> learnedTypes() {
        ensureLoaded();
        return new ArrayList<>(LEARNED);
    }

    /** 追加一个命名空间并落盘，返回是否新加 */
    public static synchronized boolean add(String modid) {
        ensureLoaded();
        String ns = modid.trim().toLowerCase(Locale.ROOT);
        if (ns.isEmpty()) {
            return false;
        }
        if (EXTRA.contains(ns)) {
            return false;
        }
        return appendLine(configFile(), ns, EXTRA);
    }

    private static synchronized boolean appendLine(Path file, String line, Set<String> set) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, line + System.lineSeparator(),
                    StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            set.add(line);
            return true;
        } catch (IOException e) {
            com.mojang.logging.LogUtils.getLogger().warn("[恐怖] 写入 {} 失败：{}", file, e.toString());
            return false;
        }
    }

    /**
     * 行为学习：谁打了玩家，就把这种生物的完整 ID 记下来。
     * 怪物分类已经是敌人、玩家自己、主人自己的宠物不记。
     */
    public static void learn(LivingEntity attacker, ServerPlayer victim) {
        if (attacker instanceof Player) {
            return;
        }
        if (attacker.getType().getCategory() == MobCategory.MONSTER) {
            return;
        }
        if (attacker instanceof OwnableEntity ownable && ownable.getOwner() == victim) {
            return;
        }
        ensureLoaded();
        String id = ForgeRegistries.ENTITY_TYPES.getKey(attacker.getType()).toString();
        if (LEARNED.contains(id) || LEARNED.size() >= 256) {
            return;
        }
        if (appendLine(learnedFile(), id, LEARNED)) {
            com.mojang.logging.LogUtils.getLogger().info("[恐怖] 行为学习：{} 打了玩家，已加入九尾狩猎名单", id);
            // 0.3.31：第一次认出"这个世界不该存在的东西"，给成就
            com.ziyete.jiuwei.util.JiuweiAdvancements.award(victim, "horror_learn", "learn");
        }
    }

    public static boolean isHorrorNamespace(Entity entity) {
        ensureLoaded();
        String full = ForgeRegistries.ENTITY_TYPES.getKey(entity.getType()).toString();
        // 蛋 / 刷怪标记 / 断肢 / 毒镖：不算恐怖生物，别让九尾去撕
        if (isNonHostilePath(full)) {
            return false;
        }
        String ns = ForgeRegistries.ENTITY_TYPES.getKey(entity.getType()).getNamespace();
        for (String id : HORROR_NAMESPACES) {
            if (ns.equals(id) || ns.contains(id)) {
                return true;
            }
        }
        for (String id : EXTRA) {
            if (ns.equals(id) || ns.contains(id)) {
                return true;
            }
        }
        return false;
    }

    /** 恐怖模组的怪、怪物分类生物、或行为学习过的生物 */
    public static boolean isHostileish(LivingEntity entity) {
        // Enemy 是原版给"敌对生物"的标记接口（僵尸、骷髅、绝大多数模组敌怪都实现了），
        // 比只看 MobCategory.MONSTER 更准：有些模组敌怪继承了 Monster 却注册成别的分类
        if (entity instanceof net.minecraft.world.entity.monster.Enemy) {
            return true;
        }
        if (entity.getType().getCategory() == MobCategory.MONSTER) {
            return true;
        }
        ensureLoaded();
        String id = ForgeRegistries.ENTITY_TYPES.getKey(entity.getType()).toString();
        return LEARNED.contains(id) || HORROR_IDS.contains(id) || isHorrorNamespace(entity);
    }

    /**
     * 通杀判定：活体走上面那套；不是活体实体的（虚假的治疗那种 Entity 子类，
     * 没有血量、没有 MobCategory）只按完整实体 ID / 命名空间认。
     * 注意：desiderio:fran_keel 是那包的剧情 NPC，不要在名单里放行。
     */
    public static boolean isHostileish(Entity entity) {
        if (entity instanceof LivingEntity living) {
            return isHostileish(living);
        }
        if (entity instanceof Player || entity instanceof JiuweiFoxEntity) {
            return false;
        }
        ensureLoaded();
        String id = ForgeRegistries.ENTITY_TYPES.getKey(entity.getType()).toString();
        return LEARNED.contains(id) || HORROR_IDS.contains(id) || isHorrorNamespace(entity);
    }

    /**
     * 终极技能 / 批量抹除用的判定：默认按敌对处理，只放过明确的"无害物"。
     *
     * 之所以不再逐一比对实体 ID：虚假的治疗那只树怪压根不是活体实体，
     * 也没有自己的名字规律，靠 ID 白名单永远会漏；这里反过来只排除确定不该杀的东西。
     */
    public static boolean isPurgeable(Entity e, Player player) {
        if (e == null || e == player || e instanceof Player || e instanceof JiuweiFoxEntity) {
            return false;
        }
        if (e.isRemoved() || !e.isAlive()) {
            return false;
        }
        // 掉落物 / 经验球 / 飞行物 / 挂画 / 船车 / 盔甲架
        if (e instanceof net.minecraft.world.entity.item.ItemEntity
                || e instanceof net.minecraft.world.entity.ExperienceOrb
                || e instanceof net.minecraft.world.entity.projectile.Projectile
                || e instanceof net.minecraft.world.entity.decoration.HangingEntity
                || e instanceof net.minecraft.world.entity.vehicle.Boat
                || e instanceof net.minecraft.world.entity.vehicle.AbstractMinecart
                || e instanceof net.minecraft.world.entity.decoration.ArmorStand) {
            return false;
        }
        // 动物、水生生物、村民：不杀
        if (e instanceof net.minecraft.world.entity.animal.Animal
                || e instanceof net.minecraft.world.entity.animal.WaterAnimal
                || e instanceof net.minecraft.world.entity.npc.AbstractVillager) {
            return false;
        }
        // 自己名下的宠物
        if (e instanceof OwnableEntity own
                && own.getOwnerUUID() != null && own.getOwnerUUID().equals(player.getUUID())) {
            return false;
        }
        // 创造/和平分类的实体会误伤装饰，但也别放走 MISC（非活体的怪就在这一档）
        if (e instanceof Mob mob && mob.getType().getCategory() == MobCategory.CREATURE) {
            return false;
        }
        return true;
    }

    /** 九尾可以下口的：不是玩家、不是同类、不是主人自己的宠物，且正在攻击或判定为敌对 */
    public static boolean isValidPrey(JiuweiFoxEntity fox, LivingEntity candidate) {
        if (!candidate.isAlive() || candidate.isDeadOrDying()) {
            return false;
        }
        // 猎杀任务的目标是玩家的活儿，狐狸不去抢
        if (com.ziyete.jiuwei.dialogue.HuntQuest.isGuarded(candidate)) {
            return false;
        }
        if (candidate instanceof Player || candidate instanceof JiuweiFoxEntity) {
            return false;
        }
        if (candidate == fox) {
            return false;
        }
        if (candidate instanceof OwnableEntity ownable && fox.getOwner() != null
                && ownable.getOwner() == fox.getOwner()) {
            return false;
        }
        boolean huntingOwnerOrFox = false;
        boolean huntingPlayer = false;
        if (candidate instanceof Mob mob) {
            LivingEntity target = mob.getTarget();
            huntingOwnerOrFox = target == fox || (fox.getOwner() != null && target == fox.getOwner());
            // 正在追任意玩家的怪也算敌人（多人联机时队友被追，九尾同样护）
            huntingPlayer = target instanceof Player;
        }
        return huntingOwnerOrFox || huntingPlayer || isHostileish(candidate);
    }

    /** /jiuwei horror scan：列出附近 32 格内生物的真实 ID、分类和当前判定（含不是活体的怪） */
    public static List<String> scanNearby(ServerPlayer player) {
        ensureLoaded();
        List<String> out = new ArrayList<>();
        for (Entity e : player.level().getEntitiesOfClass(Entity.class,
                player.getBoundingBox().inflate(32.0D),
                e -> e != player && !(e instanceof JiuweiFoxEntity)
                        && (e instanceof LivingEntity || isPurgeable(e, player)))) {
            String id = ForgeRegistries.ENTITY_TYPES.getKey(e.getType()).toString();
            boolean living = e instanceof LivingEntity;
            String verdict = isPurgeable(e, player) ? "九尾会打" : "中立";
            String extra = living ? "" : "  [非活体实体]";
            if (e instanceof Mob mob && mob.getTarget() == player) {
                verdict = "正在攻击你";
                extra = "（下次挨打会自动学习）";
            }
            out.add(String.format(Locale.ROOT, "%s  分类=%s  %s%s  距离=%d",
                    id, living ? e.getType().getCategory() : "none", verdict, extra,
                    (int) player.distanceTo(e)));
            if (out.size() >= 20) {
                break;
            }
        }
        if (out.isEmpty()) {
            out.add("附近 32 格内没有生物");
        }
        return out;
    }
}
