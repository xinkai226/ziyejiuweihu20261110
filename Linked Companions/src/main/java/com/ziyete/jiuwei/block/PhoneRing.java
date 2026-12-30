package com.ziyete.jiuwei.block;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.JiuweiSounds;
import com.ziyete.jiuwei.dialogue.CaptureQuest;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * 话机"响铃"逻辑：玩家走到没接取的话机附近，它每隔 20 秒自己响一次。
 * 接取后话机消失，就不会再响。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID)
public final class PhoneRing {

    /** 世界里所有还立着的话机：维度 -> 坐标 */
    public static final Map<net.minecraft.resources.ResourceKey<Level>, Set<BlockPos>> LOCATIONS = new HashMap<>();
    /** 每台话机上次响铃的时间 */
    private static final Map<String, Long> LAST = new HashMap<>();

    private PhoneRing() {}

    public static void track(ServerLevel level, BlockPos pos) {
        LOCATIONS.computeIfAbsent(level.dimension(), k -> new HashSet<>()).add(pos);
    }

    public static void untrack(ServerLevel level, BlockPos pos) {
        Set<BlockPos> set = LOCATIONS.get(level.dimension());
        if (set != null) {
            set.remove(pos);
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (event.getServer().getTickCount() % 20 != 0) {
            return;
        }
        for (ServerLevel level : event.getServer().getAllLevels()) {
            Set<BlockPos> set = LOCATIONS.get(level.dimension());
            if (set == null || set.isEmpty()) {
                continue;
            }
            java.util.Iterator<BlockPos> it = set.iterator();
            while (it.hasNext()) {
                BlockPos pos = it.next();
                BlockState st = level.getBlockState(pos);
                if (!st.is(JiuweiMod.PHONE.get())) {
                    it.remove();
                    continue;
                }
                ServerPlayer near = level.getNearestPlayer(
                        pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D, 12.0D, false) instanceof ServerPlayer sp
                        ? sp : null;
                if (near == null) {
                    continue;
                }
                if (CaptureQuest.isBusy(near) || com.ziyete.jiuwei.dialogue.HuntQuest.isBusy(near)) {
                    continue;
                }
                String key = level.dimension().location() + "@" + pos.asLong();
                long now = level.getGameTime();
                long last = LAST.getOrDefault(key, -999L);
                if (now - last < 360L) {
                    continue;
                }
                LAST.put(key, now);
                level.playSound(null, pos, JiuweiSounds.PHONE_RING.get(), SoundSource.BLOCKS, 1.1F, 1.0F);
            }
        }
    }
}
