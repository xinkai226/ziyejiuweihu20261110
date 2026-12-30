package com.ziyete.jiuwei.link;

import com.ziyete.jiuwei.item.TaczLink;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 玩家自己的语音台词（走屏幕下方字幕，名字是玩家名）。
 *
 * 频率控制：同一玩家有一条"公共冷却"——普通台词（换弹/发现怪物）至少隔 6 秒，
 * 情绪台词（好险 / 救命）各自单独计冷却，避免刷屏。
 */
public final class PlayerLines {

    private static final org.slf4j.Logger LOG = com.mojang.logging.LogUtils.getLogger();

    private static final String TAG_CD = "jiuwei:line_cd";
    private static final String TAG_SEEN_TYPE = "jiuwei:seen_mob";
    private static final String TAG_SEEN_TIME = "jiuwei:seen_mob_time";
    private static final String TAG_SAFE_CD = "jiuwei:line_safe_cd";
    private static final String TAG_RELOAD_AMMO = "jiuwei:reload_prev";

    /** 普通台词的最短间隔：120 tick = 6 秒 */
    private static final int CHATTER_GAP = 120;
    /** "好险"这种：30 秒最多一次 */
    private static final int SAFE_GAP = 600;
    /** 发现怪物的播报间隔：20 秒 */
    private static final int SPOT_GAP = 400;

    private static final String[] RELOAD_LINES = {
            "正在换弹，掩护我",
            "换弹中",
            "换弹中，请求掩护"
    };

    private static final Map<UUID, Integer> LAST_AMMO = new HashMap<>();

    private PlayerLines() {}

    private static long now(ServerPlayer player) {
        return player.level().getGameTime();
    }

    private static boolean ready(ServerPlayer player, String tag, long gap) {
        long last = player.getPersistentData().getLong(tag);
        long t = now(player);
        if (last > 0 && t - last < gap) {
            return false;
        }
        player.getPersistentData().putLong(tag, t);
        return true;
    }

    /** 发一条以玩家名义说的字幕（浅蓝名字 + 白字），附近 32 格的人都能听见 */
    public static void say(ServerPlayer player, String line) {
        com.ziyete.jiuwei.network.JiuweiNetwork.sendDialogueNear(player,
                player.getName().getString(), line, 2, 32.0D);
    }

    public static void sayChatter(ServerPlayer player, String line) {
        if (ready(player, TAG_CD, CHATTER_GAP)) {
            say(player, line);
        }
    }

    /**
     * 每 tick 盯着主手的 tacz 枪：弹量突然变多 = 换完弹了。
     * 只在"真的在打枪"的场景才有，所以用 6 秒公共冷却压频率。
     */
    public static void tickReload(ServerPlayer player) {
        if (!TaczLink.available()) {
            return;
        }
        ItemStack stack = player.getMainHandItem();
        int cur = TaczLink.currentAmmo(stack);
        if (cur < 0) {
            LAST_AMMO.remove(player.getUUID());
            return;
        }
        Integer prev = LAST_AMMO.put(player.getUUID(), cur);
        if (prev == null || cur <= prev) {
            return;
        }
        // 弹量从 0（或很低）回到一大截，才算换弹完成
        if (prev <= 1 || cur - prev >= 5) {
            sayChatter(player, RELOAD_LINES[player.getRandom().nextInt(RELOAD_LINES.length)]);
        }
    }

    /** 残血脱战回血时的一句"好险" */
    public static void lowHealthRecovered(ServerPlayer player) {
        if (ready(player, TAG_SAFE_CD, SAFE_GAP)) {
            say(player, "好险，差点命没了");
        }
    }

    /** 附近出现新的敌对生物时播报一次："发现僵尸出没" */
    public static void tickSpotHostile(ServerPlayer player) {
        if (player.tickCount % 40 != 0) {
            return;
        }
        AABB box = player.getBoundingBox().inflate(16.0D);
        List<Monster> monsters = player.level().getEntitiesOfClass(Monster.class, box,
                m -> m.isAlive() && m.getType().getCategory() == MobCategory.MONSTER);
        if (monsters.isEmpty()) {
            return;
        }
        LivingEntity nearest = monsters.get(0);
        EntityType<?> type = nearest.getType();
        long t = now(player);
        long lastSeen = player.getPersistentData().getLong(TAG_SEEN_TIME);
        String seen = player.getPersistentData().getString(TAG_SEEN_TYPE);
        String id = net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES.getKey(type).toString();
        if (seen.equals(id) && t - lastSeen < SPOT_GAP) {
            return;
        }
        player.getPersistentData().putString(TAG_SEEN_TYPE, id);
        player.getPersistentData().putLong(TAG_SEEN_TIME, t);
        sayChatter(player, "发现" + nearest.getDisplayName().getString() + "出没");
    }

    /**
     * 用掉一个物品时的自述：护甲板 / 药剂。
     * 走 6 秒公共冷却——连打三块板只喊一句，不至于刷屏。
     */
    public static void tickUseItem(ServerPlayer player, ItemStack stack) {
        if (stack.isEmpty()) {
            return;
        }
        boolean plate = stack.getItem() instanceof com.ziyete.jiuwei.item.ArmorPlateItem;
        boolean drink = !plate && (stack.getItem() instanceof net.minecraft.world.item.PotionItem
                || stack.getItem() == com.ziyete.jiuwei.JiuweiMod.UNDYING_POTION.get()
                || stack.getUseAnimation() == net.minecraft.world.item.UseAnim.DRINK);
        if (plate) {
            sayChatter(player, "正在使用护甲板");
        } else if (drink) {
            sayChatter(player, "正在服用药剂");
        } else {
            return;
        }
        LOG.info("[台词] {} 用掉 {} -> {}", player.getName().getString(), stack.getItem(),
                plate ? "护甲板" : "药剂");
    }

    /** 不死图腾 / 免死符触发时的惊叹（不看公共冷却，但 10 秒内只喊一次） */
    public static void savedFromDeath(ServerPlayer player) {
        if (ready(player, TAG_SAFE_CD, 200)) {
            say(player, "挖糙！还好留了一手！");
        }
    }
}
