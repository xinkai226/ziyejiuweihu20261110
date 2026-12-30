package com.ziyete.jiuwei.dialogue;

import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/**
 * 群系 / 地形台词与行为：
 * 走到哪片地，九尾就说那片地的话，顺手做个小动作（刨沙、抖雪、踩水、魂火照路……）。
 * 判断顺序：下界 / 末地 / 地下 → 具体群系 → 兜底按温度。
 */
public final class BiomeFlavor {

    private BiomeFlavor() {}

    public static final String[] DESERT = {
            "沙子下面空的，别踩中间那条脊。",
            "这地方没有水，省着喝。",
            "风一停，脚印就留到明天。"
    };

    public static final String[] BADLANDS = {
            "红土是烧过的，这里以前热得能点着火。",
            "岩层一层层削下去，找矿往低处走。"
    };

    public static final String[] SNOW = {
            "雪把声音吃了。有东西靠近，我先听见。",
            "踩着我的脚印走，别陷进去。",
            "这温度，火把撑不过一夜。"
    };

    public static final String[] FOREST = {
            "树太密，视线只有十几步。",
            "林子里的东西习惯从背后下手。",
            "木头够用，别砍太多。"
    };

    public static final String[] JUNGLE = {
            "藤蔓后面能藏人，也能藏别的。",
            "这地方的绿，太用力了。",
            "脚下留神，落叶下面全是根。"
    };

    public static final String[] SWAMP = {
            "水是死的，别喝。",
            "泥沼会拖住脚，走慢点。",
            "雾起来的时候，别离我超过十步。"
    };

    public static final String[] OCEAN = {
            "水那边看不到底。",
            "海上没遮挡，遇到就先退到岸。",
            "水花会把血腥味带出去很远。"
    };

    public static final String[] MOUNTAIN = {
            "风大，站不稳就往里靠。",
            "上面视野好，也容易被看见。",
            "石壁后面可能有洞，留意回声。"
    };

    public static final String[] CAVE = {
            "下面很黑。跟紧，我照路。",
            "回声不对，前面是空的。",
            "别挖脚底下那块，听着是浮的。"
    };

    public static final String[] NETHER = {
            "这地方的味道，是烧焦的铁。",
            "别在这儿久留，火会记住你。",
            "脚下的岩浆会动，别信它看着不动。"
    };

    public static final String[] END = {
            "这里没有风，也没有影子。",
            "别抬头看太久，它也在看你。",
            "这地方不属于谁的，包括我们。"
    };

    public static final String[] PLAINS = {
            "开阔地好走，也容易被围。",
            "风向变了，有味道过来。",
            "在这儿歇一会儿也行，我盯着。"
    };

    public static final String[] MUSHROOM = {
            "这些菌子长得太齐，不像自然长的。",
            "别乱吃，我不负责解毒。"
    };

    public static final String[] SAVANNA = {
            "草太高，脚下什么都看不见。",
            "这地方干，火一烧就是一大片。"
    };

    /** 当前群系的一段台词；没有对应就返回 null（交给后面的通用逻辑） */
    public static String[] linesFor(ServerLevel level, BlockPos pos) {
        if (level.dimension() == Level.NETHER) {
            return NETHER;
        }
        if (level.dimension() == Level.END) {
            return END;
        }
        if (!level.canSeeSky(pos) && pos.getY() < 50) {
            return CAVE;
        }
        String id = biomeId(level, pos);
        // 非主世界维度里读到 plains，基本是"区块还没到、拿到默认群系"的假值，别当成平原
        if (level.dimension() != Level.OVERWORLD && "plains".equals(id)) {
            return null;
        }
        if (id.contains("desert")) {
            return DESERT;
        }
        if (id.contains("badlands") || id.contains("mesa")) {
            return BADLANDS;
        }
        if (id.contains("snow") || id.contains("frozen") || id.contains("ice") || id.contains("grove")) {
            return SNOW;
        }
        if (id.contains("jungle")) {
            return JUNGLE;
        }
        if (id.contains("swamp") || id.contains("mangrove")) {
            return SWAMP;
        }
        if (id.contains("ocean") || id.contains("beach") || id.contains("river")) {
            return OCEAN;
        }
        if (id.contains("mushroom")) {
            return MUSHROOM;
        }
        if (id.contains("savanna")) {
            return SAVANNA;
        }
        if (id.contains("peak") || id.contains("slope") || id.contains("mountain")
                || id.contains("windswept") || id.contains("stony")) {
            return MOUNTAIN;
        }
        if (id.contains("forest") || id.contains("taiga")) {
            return FOREST;
        }
        if (id.contains("plains") || id.contains("meadow")) {
            return PLAINS;
        }
        return null;
    }

    /** 给 AI 的场景描述 */
    public static String sceneFor(ServerLevel level, BlockPos pos) {
        String[] pool = linesFor(level, pos);
        if (pool == NETHER) {
            return "在下界，四周是岩浆和烧焦的石头";
        }
        if (pool == END) {
            return "在末地，空旷没有风";
        }
        if (pool == CAVE) {
            return "在地下的洞穴里，光线很暗";
        }
        String id = biomeId(level, pos);
        if (pool == DESERT) {
            return "在沙漠里，晒得厉害";
        }
        if (pool == BADLANDS) {
            return "在红土台地，岩层裸露";
        }
        if (pool == SNOW) {
            return "在雪原或冰原，天很冷";
        }
        if (pool == FOREST) {
            return "在森林里，树很密";
        }
        if (pool == JUNGLE) {
            return "在丛林里，闷热潮湿";
        }
        if (pool == SWAMP) {
            return "在沼泽，水是浑的";
        }
        if (pool == OCEAN) {
            return "在水边或海上，视野开阔";
        }
        if (pool == MOUNTAIN) {
            return "在山地高处，风很大";
        }
        if (pool == PLAINS) {
            return "在平原，视野很开";
        }
        return "在野外（" + id + "）";
    }

    private static String biomeId(ServerLevel level, BlockPos pos) {
        return level.getBiome(pos).unwrapKey()
                .map(key -> key.location().getPath())
                .orElse("");
    }

    /** 小动作：每 3 秒一次，按群系撒点粒子 / 低吼，纯氛围，不改数值 */
    public static void tick(JiuweiFoxEntity fox, Player owner) {
        if (fox.level().isClientSide() || owner == null) {
            return;
        }
        if (fox.tickCount % 60 != 0) {
            return;
        }
        if (!(fox.level() instanceof ServerLevel level)) {
            return;
        }
        BlockPos pos = fox.blockPosition();
        // 先按维度/地形，再看群系
        if (level.dimension() == Level.NETHER) {
            spawn(level, fox, ParticleTypes.FLAME, 6, 0.02D);
            return;
        }
        if (level.dimension() == Level.END) {
            spawn(level, fox, ParticleTypes.PORTAL, 6, 0.05D);
            return;
        }
        if (!level.canSeeSky(pos) && pos.getY() < 50) {
            spawn(level, fox, ParticleTypes.SOUL_FIRE_FLAME, 5, 0.01D);
            return;
        }
        String id = biomeId(level, pos);
        if (level.dimension() != Level.OVERWORLD && "plains".equals(id)) {
            return;
        }
        if (id.contains("desert") || id.contains("badlands")) {
            // 刨沙：脚下一圈沙粒
            spawn(level, fox, ParticleTypes.CRIT, 8, 0.12D);
        } else if (id.contains("snow") || id.contains("frozen") || id.contains("ice")) {
            // 抖雪
            spawn(level, fox, ParticleTypes.SNOWFLAKE, 10, 0.08D);
        } else if (id.contains("ocean") || id.contains("beach") || id.contains("river")) {
            // 甩水
            spawn(level, fox, ParticleTypes.SPLASH, 8, 0.10D);
        } else if (id.contains("jungle") || id.contains("swamp")) {
            spawn(level, fox, ParticleTypes.SPORE_BLOSSOM_AIR, 6, 0.05D);
        } else if (id.contains("forest") || id.contains("taiga")) {
            spawn(level, fox, ParticleTypes.COMPOSTER, 4, 0.03D);
        } else if (id.contains("peak") || id.contains("slope") || id.contains("mountain")
                || id.contains("windswept")) {
            spawn(level, fox, ParticleTypes.CLOUD, 5, 0.05D);
        }
    }

    private static void spawn(ServerLevel level, JiuweiFoxEntity fox,
                              net.minecraft.core.particles.SimpleParticleType type,
                              int count, double speed) {
        level.sendParticles(type, fox.getX(), fox.getY() + 0.6D, fox.getZ(),
                count, 0.35D, 0.25D, 0.35D, speed);
    }

    /** 一句话同时给字幕（AnimalChatter / 别的系统复用） */
    public static void subtitle(ServerPlayer player, String name, String line, int kind) {
        com.ziyete.jiuwei.network.JiuweiNetwork.sendDialogue(player, name, line, kind);
    }

    /** 调试用：当前群系名 */
    public static Component describe(ServerLevel level, BlockPos pos) {
        return Component.literal(biomeId(level, pos));
    }
}
