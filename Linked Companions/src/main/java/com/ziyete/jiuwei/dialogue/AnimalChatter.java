package com.ziyete.jiuwei.dialogue;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.Chicken;
import net.minecraft.world.entity.animal.Rabbit;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.entity.animal.horse.Horse;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 原版动物也会说话：链接状态下，玩家身边 10 格内的牲口偶尔来一句，顺手做个动作
 * （牛凑近、猪拱土、羊啃草、鸡扑腾、猫蹭腿、狼坐下、马打响鼻、兔子蹦一下）。
 * 30 秒内最多一次，不会刷屏。
 */
public final class AnimalChatter {

    private AnimalChatter() {}

    private static final int INTERVAL = 600;
    private static final Map<UUID, Integer> LAST = new HashMap<>();

    private static final String[] COW = {
            "哞——（它盯着你手里的麦子）",
            "哞。（慢慢往你这边挪了一步）",
            "哞……（低头继续嚼，尾巴甩了一下）"
    };
    private static final String[] PIG = {
            "哼哧哼哧。（在土里拱出一小块泥）",
            "哼。（鼻子对着你嗅了嗅）"
    };
    private static final String[] SHEEP = {
            "咩——（啃了一口草，抬眼看你）",
            "咩。（往群里挤了挤）"
    };
    private static final String[] CHICKEN = {
            "咕咕。（扑腾了两下翅膀）",
            "咯咯。（歪头看你，又低头啄地）"
    };
    private static final String[] RABBIT = {
            "（竖起耳朵，蹦了一下）",
            "（鼻子动了动，往后缩半步）"
    };
    private static final String[] CAT = {
            "喵。（绕着你脚边蹭了一圈）",
            "喵呜——（尾巴立起来）"
    };
    private static final String[] WOLF = {
            "呜……（坐下，盯着林子那边）",
            "汪。（喉咙里低低地响）"
    };
    private static final String[] HORSE = {
            "（打了个响鼻，前蹄刨了下地）",
            "咴——（甩头，鬃毛动了动）"
    };
    private static final String[] OTHER = {
            "（看了你一眼）",
            "（发出一声低低的响动）"
    };

    /** 玩家 tick 里每 100 tick 调一次 */
    public static void tick(ServerPlayer player) {
        tick(player, false);
    }

    /** 自检/调试用：跳过 30 秒限频，立刻挑一只动物开口，返回被挑中的那只 */
    public static Animal forceTick(ServerPlayer player) {
        return tick(player, true);
    }

    private static Animal tick(ServerPlayer player, boolean force) {
        if (!(player.level() instanceof ServerLevel level)) {
            return null;
        }
        int now = player.tickCount;
        Integer last = LAST.get(player.getUUID());
        if (!force && last != null && now - last < INTERVAL) {
            return null;
        }
        // 只有链接了才唠：九尾在的时候，林子里的东西才敢出声
        if (!com.ziyete.jiuwei.link.LinkState.isLinked(player)) {
            return null;
        }
        AABB box = player.getBoundingBox().inflate(10.0D);
        List<Animal> animals = level.getEntitiesOfClass(Animal.class, box, Animal::isAlive);
        if (animals.isEmpty()) {
            return null;
        }
        Animal animal = animals.get(player.getRandom().nextInt(animals.size()));
        String[] pool = poolFor(animal);
        String line = pool[player.getRandom().nextInt(pool.length)];

        LAST.put(player.getUUID(), now);
        act(level, player, animal);
        // kind 3 = 动物（JiuweiSubtitle.KIND_ANIMAL），这里写常量，别让公共代码碰客户端类
        BiomeFlavor.subtitle(player, animal.getDisplayName().getString(), line, 3);
        if (player.distanceTo(animal) < 4.0F) {
            // 近距离才给提示，免得字幕突然冒出来没头没尾
            player.displayClientMessage(net.minecraft.network.chat.Component
                    .literal("（" + animal.getDisplayName().getString() + "）")
                    .withStyle(ChatFormatting.DARK_GRAY), true);
        }
        return animal;
    }

    private static String[] poolFor(Animal animal) {
        return poolForType(net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES
                .getKey(animal.getType()).getPath());
    }

    /** 按实体 id 取台词池（自检也要用，所以放开） */
    public static String[] poolForType(String id) {
        return switch (id) {
            case "cow", "mooshroom" -> COW;
            case "pig" -> PIG;
            case "sheep" -> SHEEP;
            case "chicken" -> CHICKEN;
            case "rabbit" -> RABBIT;
            case "cat", "ocelot" -> CAT;
            case "wolf" -> WOLF;
            case "horse", "donkey", "mule", "skeleton_horse", "zombie_horse" -> HORSE;
            default -> OTHER;
        };
    }

    /** 小动作：不伤害玩家，只是让"它真的做了点什么" */
    private static void act(ServerLevel level, Player player, Animal animal) {
        if (animal instanceof Wolf wolf) {
            wolf.setInSittingPose(true);
        } else if (animal instanceof Chicken chicken) {
            chicken.setDeltaMovement(chicken.getDeltaMovement().add(0.0D, 0.42D, 0.0D));
            chicken.hasImpulse = true;
        } else if (animal instanceof Rabbit rabbit) {
            rabbit.setDeltaMovement(rabbit.getDeltaMovement().add(0.0D, 0.5D, 0.0D));
            rabbit.hasImpulse = true;
        } else if (animal instanceof Sheep) {
            level.sendParticles(ParticleTypes.HAPPY_VILLAGER, animal.getX(), animal.getY() + 0.4D,
                    animal.getZ(), 4, 0.25D, 0.15D, 0.25D, 0.0D);
        } else if (animal instanceof Horse horse) {
            horse.setDeltaMovement(horse.getDeltaMovement().add(0.0D, 0.12D, 0.0D));
        } else {
            // 牛 / 猪 / 猫：往玩家这边挪一小步，或者低头拱土
            double dx = player.getX() - animal.getX();
            double dz = player.getZ() - animal.getZ();
            double len = Math.sqrt(dx * dx + dz * dz);
            if (len > 0.8D && len < 8.0D) {
                animal.getLookControl().setLookAt(player, 30.0F, 30.0F);
                animal.setDeltaMovement(animal.getDeltaMovement()
                        .add(dx / len * 0.05D, 0.0D, dz / len * 0.05D));
                animal.hasImpulse = true;
            }
            if (animal.getType() == net.minecraft.world.entity.EntityType.PIG) {
                level.sendParticles(ParticleTypes.CRIT, animal.getX(), animal.getY() + 0.2D,
                        animal.getZ(), 5, 0.2D, 0.05D, 0.2D, 0.05D);
            }
        }
        // 出声（用原版的环境音，名字拿不准的就跳过，别为了一句叫声赌编译）
        String id = net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES
                .getKey(animal.getType()).getPath();
        net.minecraft.sounds.SoundEvent snd = switch (id) {
            case "cow", "mooshroom" -> net.minecraft.sounds.SoundEvents.COW_AMBIENT;
            case "pig" -> net.minecraft.sounds.SoundEvents.PIG_AMBIENT;
            case "sheep" -> net.minecraft.sounds.SoundEvents.SHEEP_AMBIENT;
            case "chicken" -> net.minecraft.sounds.SoundEvents.CHICKEN_AMBIENT;
            default -> null;
        };
        if (snd != null) {
            level.playSound(null, animal.blockPosition(), snd,
                    net.minecraft.sounds.SoundSource.NEUTRAL, 0.7F, 1.0F);
        }
    }
}
