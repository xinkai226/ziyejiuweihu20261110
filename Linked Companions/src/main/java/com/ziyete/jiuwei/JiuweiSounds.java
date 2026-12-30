package com.ziyete.jiuwei;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * 模组音效注册。唱片走 record 分类，so 需要在 sounds.json 里标 stream。
 */
public final class JiuweiSounds {

    public static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, JiuweiMod.MODID);

    /** 唱片：C.R.E.A.M. (COD Remix)，3 分 25 秒 */
    public static final RegistryObject<SoundEvent> MUSIC_DISC_CREAM = SOUNDS.register("music_disc_cream",
            () -> SoundEvent.createVariableRangeEvent(
                    new ResourceLocation(JiuweiMod.MODID, "music_disc_cream")));

    /** 护甲板归零那一下的碎裂声 */
    public static final RegistryObject<SoundEvent> PLATE_BREAK = SOUNDS.register("plate_break",
            () -> SoundEvent.createFixedRangeEvent(
                    new ResourceLocation(JiuweiMod.MODID, "plate_break"), 24.0F));

    /** 核战警报：终极技能读秒和落地时放，10 秒循环唤 */
    public static final RegistryObject<SoundEvent> SIREN = SOUNDS.register("siren",
            () -> SoundEvent.createFixedRangeEvent(
                    new ResourceLocation(JiuweiMod.MODID, "siren"), 160.0F));

    /** 无人机 / 穿梭机引擎声：自爆幻翼锁定后循环播放 */
    public static final RegistryObject<SoundEvent> PHANTOM_DRONE = SOUNDS.register("phantom_drone",
            () -> SoundEvent.createFixedRangeEvent(
                    new ResourceLocation(JiuweiMod.MODID, "phantom_drone"), 48.0F));

    /** 电话来电铃声（老式拨号电话，右键话机时直接播） */
    public static final RegistryObject<SoundEvent> PHONE_RING = SOUNDS.register("phone_ring",
            () -> SoundEvent.createVariableRangeEvent(
                    new ResourceLocation(JiuweiMod.MODID, "phone_ring")));

    /** 新的一天清晨曲子（原 mistsubtitles:samanthassoul） */
    public static final RegistryObject<SoundEvent> DAY_MORNING = SOUNDS.register("day_morning",
            () -> SoundEvent.createVariableRangeEvent(
                    new ResourceLocation(JiuweiMod.MODID, "day_morning")));

    /** 给某个玩家单独放清晨曲子（RECORDS 频道，音量/音高 1.0，只他听得见） */
    public static void playDayMorning(net.minecraft.server.level.ServerPlayer player) {
        DAY_MORNING.ifPresent(sound -> player.playNotifySound(sound,
                net.minecraft.sounds.SoundSource.RECORDS, 1.0F, 1.0F));
    }

    /** 放警报（独立方法，方便以后改音量/音高） */
    public static void playSiren(net.minecraft.world.level.Level level, double x, double y, double z,
                                 float volume, float pitch) {
        level.playSound(null, x, y, z, SIREN.get(),
                net.minecraft.sounds.SoundSource.PLAYERS, volume, pitch);
    }

    /** 播放护甲碎裂声（护甲板归零时调用） */
    public static void playPlateBreak(net.minecraft.world.level.Level level,
                                      net.minecraft.core.BlockPos pos, double x, double y, double z) {
        level.playSound(null, x, y, z, PLATE_BREAK.get(), net.minecraft.sounds.SoundSource.PLAYERS,
                1.0F, 1.0F);
    }

    private JiuweiSounds() {}
}
