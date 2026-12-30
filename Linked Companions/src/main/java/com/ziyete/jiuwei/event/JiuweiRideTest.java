package com.ziyete.jiuwei.event;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import com.ziyete.jiuwei.link.FoxBinding;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 骑乘/掀人自检（只在 -Djiuwei.ridetest=true 时生效）。
 *
 * 单人环境没有第二个玩家，所以用僵尸当"骑手"：
 * 1) 服务端把僵尸按到玩家绑定的九尾背上（和玩家右键走的是同一套 startRiding）
 * 2) 让僵尸以攻击者身份打玩家一下（mobAttack 伤害源，和玩家近战/枪械走的是同一条 LivingHurtEvent）
 * 3) 读僵尸的 vehicle：应当已经被掀下来
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class JiuweiRideTest {

    private static final boolean ENABLED = Boolean.getBoolean("jiuwei.ridetest");

    private static int t;
    private static Zombie rider;
    private static JiuweiFoxEntity fox;
    private static ServerPlayer owner;

    private JiuweiRideTest() {}

    private static String vehicleName(Entity e) {
        return e.getVehicle() == null ? "无" : e.getVehicle().getType().toShortString();
    }

    private static String passengers(JiuweiFoxEntity f) {
        StringBuilder sb = new StringBuilder();
        for (Entity e : f.getPassengers()) {
            if (sb.length() > 0) {
                sb.append("/");
            }
            sb.append(e.getType().toShortString());
        }
        return sb.length() == 0 ? "空" : sb.toString();
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (!ENABLED || event.phase != TickEvent.Phase.END) {
            return;
        }
        t++;
        if (t == 120) {
            for (ServerPlayer p : event.getServer().getPlayerList().getPlayers()) {
                JiuweiFoxEntity f = FoxBinding.getBound(p);
                if (f != null) {
                    owner = p;
                    fox = f;
                    break;
                }
            }
            if (fox == null) {
                com.mojang.logging.LogUtils.getLogger().info("[骑乘自检] 没找到已绑定的九尾，跳过");
                return;
            }
            rider = EntityType.ZOMBIE.create(fox.level());
            if (rider == null) {
                return;
            }
            rider.moveTo(fox.getX() + 0.8D, fox.getY(), fox.getZ());
            rider.setPersistenceRequired();
            // 别让它自己动手，攻击改成 t=160 显式触发
            rider.setNoAi(true);
            fox.level().addFreshEntity(rider);
            boolean ok = rider.startRiding(fox, true);
            com.mojang.logging.LogUtils.getLogger().info("[骑乘自检] 僵尸上背={} 乘客={}",
                    ok, passengers(fox));
        }
        if (t == 200 && rider != null && fox != null && owner != null) {
            com.mojang.logging.LogUtils.getLogger().info("[骑乘自检] 攻击前：骑手 vehicle={} 乘客={}",
                    vehicleName(rider), passengers(fox));
            owner.hurt(owner.level().damageSources().mobAttack(rider), 1.0F);
            com.mojang.logging.LogUtils.getLogger().info("[骑乘自检] 攻击后：骑手 vehicle={} 乘客={}",
                    vehicleName(rider), passengers(fox));
        }
        if (t == 260 && rider != null) {
            rider.discard();
        }
    }
}
