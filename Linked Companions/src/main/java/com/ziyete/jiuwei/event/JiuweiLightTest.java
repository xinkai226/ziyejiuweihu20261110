package com.ziyete.jiuwei.event;

import com.mojang.logging.LogUtils;
import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 九尾照明自检（只在 -Djiuwei.lighttest=true 时生效）：
 * t=150 在玩家旁放一只绑定九尾（停 AI，别乱飞）
 * t=190 读九尾脚下是否是亮度 15 的光方块
 * t=200 把九尾挪 3 格
 * t=240 读新位置有光、旧位置已还原成空气
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class JiuweiLightTest {

    private static final org.slf4j.Logger LOG = LogUtils.getLogger();
    private static final boolean ENABLED = Boolean.getBoolean("jiuwei.lighttest");

    private static int t;
    private static JiuweiFoxEntity fox;
    private static BlockPos oldPos;
    private static net.minecraft.world.phys.Vec3 anchor;

    private JiuweiLightTest() {}

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (!ENABLED || event.phase != TickEvent.Phase.END) {
            return;
        }
        if (event.getServer().getPlayerList().getPlayers().isEmpty()) {
            return;
        }
        t++;
        ServerPlayer player = event.getServer().getPlayerList().getPlayers().get(0);
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }

        // 九尾自己的飞行逻辑会一直飘，测试期间把它钉在一个空中锚点
        if (anchor != null && fox != null && t >= 150 && t <= 260) {
            fox.setPos(anchor.x, anchor.y, anchor.z);
            fox.setDeltaMovement(0.0D, 0.0D, 0.0D);
        }

        if (t == 150) {
            fox = JiuweiMod.JIUWEI_FOX.get().create(level);
            if (fox == null) {
                LOG.info("[照明测] 九尾创建失败");
                return;
            }
            // 放在玩家正上方 3 格、确定是空气的位置
            net.minecraft.world.phys.Vec3 at = new net.minecraft.world.phys.Vec3(
                    player.getX(), player.getY() + 3.0D, player.getZ());
            fox.moveTo(at.x, at.y, at.z, 0.0F, 0.0F);
            level.addFreshEntity(fox);
            fox.tame(player);
            fox.setNoAi(true);
            anchor = at;
        }

        if (t == 186 && fox != null) {
            BlockPos lit = lightPos(fox);
            var st = lit == null ? null : level.getBlockState(lit);
            LOG.info("[照明测] 186 诊断：tickCount={} 光位置={} 是光方块={} 亮度={}",
                    fox.tickCount, lit, st != null && st.is(Blocks.LIGHT),
                    st != null && st.is(Blocks.LIGHT) ? st.getValue(LightBlock.LEVEL) : -1);
        }

        if (t == 190 && fox != null) {
            BlockPos lit = lightPos(fox);
            var state = lit == null ? null : level.getBlockState(lit);
            LOG.info("[照明测] 九尾脚下={} 是光方块={} 亮度={}",
                    state == null ? "-" : state.getBlock(),
                    state != null && state.is(Blocks.LIGHT),
                    state != null && state.is(Blocks.LIGHT) ? state.getValue(LightBlock.LEVEL) : -1);
        }

        if (t == 200 && fox != null) {
            oldPos = lightPos(fox);
            anchor = new net.minecraft.world.phys.Vec3(fox.getX() + 3.0D, fox.getY(), fox.getZ());
            LOG.info("[照明测] 九尾挪了 3 格，原光位置={}", oldPos);
        }

        if (t == 240 && fox != null) {
            BlockPos lit = lightPos(fox);
            var nowState = lit == null ? null : level.getBlockState(lit);
            var oldState = oldPos == null ? null : level.getBlockState(oldPos);
            LOG.info("[照明测] 新光位置={} 是光方块={} 亮度={} ／ 旧位置 是空气={}",
                    lit,
                    nowState != null && nowState.is(Blocks.LIGHT),
                    nowState != null && nowState.is(Blocks.LIGHT) ? nowState.getValue(LightBlock.LEVEL) : -1,
                    oldState != null && oldState.isAir());
        }
    }

    private static BlockPos lightPos(JiuweiFoxEntity f) {
        long tag = f.getPersistentData().getLong("jiuwei:light_pos");
        return tag == 0L ? null : BlockPos.of(tag);
    }
}
