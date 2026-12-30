package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import com.ziyete.jiuwei.network.JiuweiNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 客户端按键 -> 网络包。只在游戏内、无界面遮挡时响应，避免打字时误触发。
 *
 * F 键（准星要对着自己的九尾）：
 * - 单击 = 补给：护甲板 6 块进背包 + 背包里 tacz 枪械弹匣补满（不碰血/饥饿/氧气/护甲条）
 * - 按住 2 秒 = 打开九尾面板
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class JiuweiKeyHandler {

    /** 长按判定：40 tick = 2 秒 */
    private static final int HOLD_TICKS = 40;

    /** 自测开关：-Djiuwei.c4test=true 或环境变量 JIUWEI_C4TEST=1，不看视线直接点最近的 C4 */
    private static final boolean C4_TEST = Boolean.getBoolean("jiuwei.c4test")
            || "1".equals(System.getenv("JIUWEI_C4TEST"));

    /** 补给 / 开面板的交互距离：4 格内，远了不给 */
    public static final double INTERACT_RANGE = 4.0D;

    /** 救援倒地队友的距离上限：3 格 */
    public static final double RESCUE_RANGE = 3.0D;

    private static int panelHold;
    private static boolean holdFired;
    /** 正在按 F 救的实体 id，-1 = 没在救 */
    private static int rescueTargetId = -1;
    /** 空格键上一 tick 是否按下：用来抓"按下"这一瞬间 */
    private static boolean jumpWasDown;
    /** 落地后连着站了几个 tick：用来兜底"伞其实早就该收了，但收伞包丢了" */
    private static int groundTicks;
    /** 右键上一 tick 是否按下（持枪时 F+右键 开九尾锻造台） */
    private static boolean rightWasDown;
    /** 裸 X 键上一 tick 是否按下：自救写死认 X，不管"换天气"被改到哪个键 */
    private static boolean xWasDown;
    /** -Djiuwei.selfbar 调试：模拟按 X 的计时 */
    private static int selfBarClientTick = 0;
    /** 破坏目标任务：对着 C4 长按 F 的进度（tick）与正在点的那一格 */
    private static int c4Hold;
    private static net.minecraft.core.BlockPos c4HoldPos;

    private JiuweiKeyHandler() {}

    /** 准星对着的 C4（6 格内、并且真的是本模组的 C4 方块） */
    public static net.minecraft.core.BlockPos aimedC4() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            return null;
        }
        if (C4_TEST) {
            // 自测专用：不看视线，直接取身边最近的 C4（只为验证长按计时 -> 发包 -> 点燃这条链）
            return nearestC4(8.0D);
        }
        // 生存模式的原版准星只有 3 格，C4 允许 6 格内点，所以自己沿视线再打一条 6 格射线
        net.minecraft.world.phys.HitResult probe = mc.player.pick(6.0D, 1.0F, false);
        net.minecraft.world.phys.HitResult use = probe.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK
                ? probe
                : mc.hitResult;
        if (use instanceof net.minecraft.world.phys.BlockHitResult hit
                && com.ziyete.jiuwei.block.C4Block.isC4(mc.level.getBlockState(hit.getBlockPos()))
                && within(hit.getBlockPos(), 36.0D)) {
            return hit.getBlockPos();
        }
        // 准星压在 C4 边角/旁边时，用 14 度的锥形判定兜底，免得“明明对着却点不着”
        net.minecraft.core.BlockPos cone = nearestC4(6.0D);
        if (cone != null && inCone(cone, 14.0D)) {
            return cone;
        }
        return null;
    }

    private static boolean within(net.minecraft.core.BlockPos pos, double maxSq) {
        Minecraft mc = Minecraft.getInstance();
        double dx = mc.player.getX() - (pos.getX() + 0.5D);
        double dy = mc.player.getY() + 0.5D - (pos.getY() + 0.5D);
        double dz = mc.player.getZ() - (pos.getZ() + 0.5D);
        return dx * dx + dy * dy + dz * dz <= maxSq;
    }

    /** 身边最近的 C4 方块（客户端按已加载区块扫一圈，够近就返回） */
    public static net.minecraft.core.BlockPos nearestC4(double range) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            return null;
        }
        net.minecraft.core.BlockPos base = mc.player.blockPosition();
        int r = (int) Math.ceil(range);
        net.minecraft.core.BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        for (net.minecraft.core.BlockPos p : net.minecraft.core.BlockPos.betweenClosed(
                base.offset(-r, -r, -r), base.offset(r, r, r))) {
            if (!com.ziyete.jiuwei.block.C4Block.isC4(mc.level.getBlockState(p))) {
                continue;
            }
            if (!within(p, range * range)) {
                continue;
            }
            double d = mc.player.distanceToSqr(p.getX() + 0.5D, p.getY() + 0.5D, p.getZ() + 0.5D);
            if (d < bestD) {
                bestD = d;
                best = p.immutable();
            }
        }
        return best;
    }

    /** 视线方向与“到方块中心”的夹角是否在给定度数内 */
    private static boolean inCone(net.minecraft.core.BlockPos pos, double degrees) {
        Minecraft mc = Minecraft.getInstance();
        net.minecraft.world.phys.Vec3 eye = mc.player.getEyePosition();
        net.minecraft.world.phys.Vec3 look = mc.player.getViewVector(1.0F);
        net.minecraft.world.phys.Vec3 dir = new net.minecraft.world.phys.Vec3(
                pos.getX() + 0.5D - eye.x, pos.getY() + 0.5D - eye.y, pos.getZ() + 0.5D - eye.z).normalize();
        double dot = look.normalize().dot(dir);
        return Math.toDegrees(Math.acos(Math.min(1.0D, Math.max(-1.0D, dot)))) <= degrees;
    }

    /**
     * 准星对着的九尾（客户端侧只看"是不是自己的九尾"）。
     * 和服务器一致用锥形判定，避免"明明对着却提示没对准"。
     */
    public static JiuweiFoxEntity aimedFox() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            return null;
        }
        net.minecraft.world.phys.Vec3 eye = mc.player.getEyePosition();
        net.minecraft.world.phys.Vec3 look = mc.player.getLookAngle().normalize();
        java.util.List<JiuweiFoxEntity> candidates = mc.level.getEntitiesOfClass(JiuweiFoxEntity.class,
                mc.player.getBoundingBox().inflate(INTERACT_RANGE),
                fox -> isMyFox(fox) && fox.distanceTo(mc.player) <= INTERACT_RANGE);
        JiuweiFoxEntity best = null;
        double bestScore = Double.MAX_VALUE;
        for (JiuweiFoxEntity fox : candidates) {
            net.minecraft.world.phys.Vec3 dir = fox.getBoundingBox().getCenter().subtract(eye);
            double dist = dir.length();
            if (dist < 0.01D) {
                return fox;
            }
            // 合体（链接）状态下本体是隐身的、被拴在脚边：看不见的东西没法用准星去对，
            // 3 格内直接认，不然换维度/合体后长按 F 永远是"没对准"
            if (fox.isInvisible() && dist <= 3.0D) {
                return fox;
            }
            double cos = dir.normalize().dot(look);
            double allowDeg = Math.min(60.0D, 30.0D + 30.0D / Math.max(0.8D, dist));
            if (cos < Math.cos(Math.toRadians(allowDeg))) {
                continue;
            }
            double score = dist * (1.0D - cos);
            if (score < bestScore) {
                bestScore = score;
                best = fox;
            }
        }
        return best;
    }

    /**
     * 这只九尾是不是"我的"。
     *
     * 不能只靠 isOwnedBy（它是 living == getOwner() 的引用比较）：换维度后客户端会换一个
     * LocalPlayer 实例、九尾也是重新同步下来的新实体，引用对不上就会判定失败；
     * 所以再按 owner UUID 兜一层。
     */
    private static boolean isMyFox(JiuweiFoxEntity fox) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !fox.isAlive() || !fox.isTame()) {
            return false;
        }
        if (fox.isOwnedBy(mc.player)) {
            return true;
        }
        java.util.UUID owner = fox.getOwnerUUID();
        return owner != null && owner.equals(mc.player.getUUID());
    }

    /** 附近（不限准星方向）属于我的九尾，跨维度落点偏了时兜底用 */
    public static JiuweiFoxEntity nearbyOwnFox(double radius) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            return null;
        }
        java.util.List<JiuweiFoxEntity> list = mc.level.getEntitiesOfClass(JiuweiFoxEntity.class,
                mc.player.getBoundingBox().inflate(radius), JiuweiKeyHandler::isMyFox);
        JiuweiFoxEntity best = null;
        double bestDist = Double.MAX_VALUE;
        for (JiuweiFoxEntity fox : list) {
            double d = fox.distanceToSqr(mc.player);
            if (d < bestDist) {
                bestDist = d;
                best = fox;
            }
        }
        return best;
    }

    /**
     * 长按 F 能不能开面板。
     *
     * 原来只认"准星对着 4 格内的九尾"，跨维度之后九尾的落点/朝向、以及合体时的隐身本体
     * 都会让这个判定落空（表现为长按 F 完全没反应）。现在放宽成三种任一成立即可：
     * 准星对着 / 已链接合体 / 8 格内有自己的九尾。
     *
     * 0.6.26：上场的是霜风狼时同样认——准星对着 / 8 格内有自己的霜风狼。
     */
    public static boolean canOpenPanel() {
        if (aimedFox() != null) {
            return true;
        }
        if (aimedSquadFox() != null) {
            return true;
        }
        if (aimedWolf() != null) {
            return true;
        }
        if (JiuweiClientState.isLinked()) {
            return true;
        }
        return nearbyOwnFox(8.0D) != null || nearbyOwnWolf(8.0D) != null;
    }

    /** 这只霜风狼是不是"我的"（按主人 UUID 判，换维度换了 LocalPlayer 实例也不会错） */
    private static boolean isMyWolf(com.ziyete.jiuwei.entity.FrostwolfEntity wolf) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || wolf == null || !wolf.isAlive()) {
            return false;
        }
        java.util.UUID owner = wolf.getOwnerUUID();
        return owner != null && owner.equals(mc.player.getUUID());
    }

    /**
     * 准星对着的霜风狼（自己绑定的那只）。
     * 判定口径和九尾一致：4 格内 + 锥形，隐身（合体态停在脚下）时 3 格内直接认。
     */
    public static com.ziyete.jiuwei.entity.FrostwolfEntity aimedWolf() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            return null;
        }
        net.minecraft.world.phys.Vec3 eye = mc.player.getEyePosition();
        net.minecraft.world.phys.Vec3 look = mc.player.getLookAngle().normalize();
        java.util.List<com.ziyete.jiuwei.entity.FrostwolfEntity> candidates =
                mc.level.getEntitiesOfClass(com.ziyete.jiuwei.entity.FrostwolfEntity.class,
                        mc.player.getBoundingBox().inflate(INTERACT_RANGE),
                        w -> isMyWolf(w) && w.distanceTo(mc.player) <= INTERACT_RANGE);
        com.ziyete.jiuwei.entity.FrostwolfEntity best = null;
        double bestScore = Double.MAX_VALUE;
        for (com.ziyete.jiuwei.entity.FrostwolfEntity wolf : candidates) {
            net.minecraft.world.phys.Vec3 dir = wolf.getBoundingBox().getCenter().subtract(eye);
            double dist = dir.length();
            if (dist < 0.01D) {
                return wolf;
            }
            if (wolf.isInvisible() && dist <= 3.0D) {
                return wolf;
            }
            double cos = dir.normalize().dot(look);
            double allowDeg = Math.min(60.0D, 30.0D + 30.0D / Math.max(0.8D, dist));
            if (cos < Math.cos(Math.toRadians(allowDeg))) {
                continue;
            }
            double score = dist * (1.0D - cos);
            if (score < bestScore) {
                bestScore = score;
                best = wolf;
            }
        }
        return best;
    }

    /** 附近（不限准星方向）属于自己的霜风狼，跨维度落点偏了时兜底用 */
    public static com.ziyete.jiuwei.entity.FrostwolfEntity nearbyOwnWolf(double radius) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            return null;
        }
        java.util.List<com.ziyete.jiuwei.entity.FrostwolfEntity> list =
                mc.level.getEntitiesOfClass(com.ziyete.jiuwei.entity.FrostwolfEntity.class,
                        mc.player.getBoundingBox().inflate(radius), JiuweiKeyHandler::isMyWolf);
        com.ziyete.jiuwei.entity.FrostwolfEntity best = null;
        double bestDist = Double.MAX_VALUE;
        for (com.ziyete.jiuwei.entity.FrostwolfEntity wolf : list) {
            double d = wolf.distanceToSqr(mc.player);
            if (d < bestDist) {
                bestDist = d;
                best = wolf;
            }
        }
        return best;
    }

    /**
     * 准星对着的"队友的九尾"（不是我的，但主人跟我一队）。
     * 用于"打开队友的九尾面板"：面板里的设置/技能/补给/升级/连杀配置都作用在自己的九尾上，
     * 只有行囊不打开。
     */
    public static JiuweiFoxEntity aimedSquadFox() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            return null;
        }
        if (!com.ziyete.jiuwei.client.SquadClientState.hasSquad()) {
            return null;
        }
        net.minecraft.world.phys.Vec3 eye = mc.player.getEyePosition();
        net.minecraft.world.phys.Vec3 look = mc.player.getLookAngle().normalize();
        java.util.List<JiuweiFoxEntity> candidates = mc.level.getEntitiesOfClass(JiuweiFoxEntity.class,
                mc.player.getBoundingBox().inflate(INTERACT_RANGE),
                fox -> fox.isAlive() && fox.isTame() && !isMyFox(fox)
                        && fox.distanceTo(mc.player) <= INTERACT_RANGE
                        && isSquadMateFox(fox));
        JiuweiFoxEntity best = null;
        double bestScore = Double.MAX_VALUE;
        for (JiuweiFoxEntity fox : candidates) {
            net.minecraft.world.phys.Vec3 dir = fox.getBoundingBox().getCenter().subtract(eye);
            double dist = dir.length();
            if (dist < 0.01D) {
                return fox;
            }
            if (dir.normalize().dot(look) < Math.cos(Math.toRadians(60.0D))) {
                continue;
            }
            double score = dist;
            if (score < bestScore) {
                bestScore = score;
                best = fox;
            }
        }
        return best;
    }

    /** 这只九尾的主人是不是我队友（按主人 UUID 在客户端玩家列表里查名字，再比对队伍名单） */
    private static boolean isSquadMateFox(JiuweiFoxEntity fox) {
        Minecraft mc = Minecraft.getInstance();
        java.util.UUID owner = fox.getOwnerUUID();
        if (owner == null || mc.level == null) {
            return false;
        }
        for (net.minecraft.client.player.AbstractClientPlayer p : mc.level.players()) {
            if (p != null && owner.equals(p.getUUID())) {
                String name = p.getName().getString();
                for (String n : com.ziyete.jiuwei.client.SquadClientState.members()) {
                    if (n.equalsIgnoreCase(name)) {
                        return true;
                    }
                }
                return false;
            }
        }
        return false;
    }

    /**
     * 准星对着的、倒地的其他玩家（客户端判定：3 格内 + 35° 锥形）。
     * 倒地玩家会被服务端强制摆成 SWIMMING 趴姿，客户端就用这个姿态认人，
     * 真正的“是不是倒地”由服务端复核。
     */
    public static net.minecraft.world.entity.player.Player aimedDownedPlayer() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            return null;
        }
        net.minecraft.world.phys.Vec3 eye = mc.player.getEyePosition();
        net.minecraft.world.phys.Vec3 look = mc.player.getLookAngle().normalize();
        java.util.List<net.minecraft.world.entity.player.Player> candidates =
                mc.level.getEntitiesOfClass(net.minecraft.world.entity.player.Player.class,
                        mc.player.getBoundingBox().inflate(RESCUE_RANGE),
                        other -> other != mc.player && other.isAlive()
                                && other.getPose() == net.minecraft.world.entity.Pose.SWIMMING
                                && other.distanceTo(mc.player) <= RESCUE_RANGE);
        net.minecraft.world.entity.player.Player best = null;
        double bestScore = Double.MAX_VALUE;
        for (net.minecraft.world.entity.player.Player other : candidates) {
            net.minecraft.world.phys.Vec3 dir = other.getBoundingBox().getCenter().subtract(eye);
            double dist = dir.length();
            if (dist < 0.01D) {
                return other;
            }
            double cos = dir.normalize().dot(look);
            if (cos < Math.cos(Math.toRadians(35.0D))) {
                continue;
            }
            double score = dist * (1.0D - cos);
            if (score < bestScore) {
                bestScore = score;
                best = other;
            }
        }
        return best;
    }

    /** 现在是不是正按着 F 在救人（给 HUD 提示用） */
    public static boolean isRescueHolding() {
        return rescueTargetId != -1;
    }

    /**
     * 准星对着的"任务紫夜"：红衣学姐任务里现身的那个演员——未驯服、variant=1、
     * 4 格内、锥形判定。玩家自己的紫夜是驯服过的，不会被误认成任务对象。
     */
    public static JiuweiFoxEntity aimedQuestActor() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            return null;
        }
        net.minecraft.world.phys.Vec3 eye = mc.player.getEyePosition();
        net.minecraft.world.phys.Vec3 look = mc.player.getLookAngle().normalize();
        java.util.List<JiuweiFoxEntity> candidates = mc.level.getEntitiesOfClass(JiuweiFoxEntity.class,
                mc.player.getBoundingBox().inflate(INTERACT_RANGE),
                fox -> fox.isAlive() && !fox.isTame() && fox.getVariant() == 1
                        && fox.distanceTo(mc.player) <= INTERACT_RANGE);
        for (JiuweiFoxEntity fox : candidates) {
            net.minecraft.world.phys.Vec3 dir = fox.getBoundingBox().getCenter().subtract(eye);
            double dist = dir.length();
            if (dist < 0.01D) {
                return fox;
            }
            double cos = dir.normalize().dot(look);
            if (cos >= Math.cos(Math.toRadians(60.0D))) {
                return fox;
            }
        }
        return null;
    }

    /** 是不是正在长按 F 蓄面板（还没到 2 秒）—— 给读条用 */
    public static boolean isPanelHolding() {
        return panelHold > 0 && !holdFired;
    }

    /** 长按进度 0~1（HUD 画读条用） */
    public static float panelProgress() {
        return Math.min(1.0F, panelHold / (float) HOLD_TICKS);
    }

    /** 开九尾面板：长按 F 到点、右键，两条路都走这里 */
    private static void openPanel() {
        // 瞄着队友的九尾开的：进"借用面板"（设置都作用于自己的九尾，行囊不开）
        JiuweiFoxEntity squadFox = aimedSquadFox();
        if (aimedFox() == null && squadFox != null) {
            JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.BagActionPacket(127, false, 0));
            String ownerName = "";
            net.minecraft.world.entity.Entity ownerEntity = squadFox.getOwner();
            if (ownerEntity != null) {
                ownerName = ownerEntity.getName().getString();
            }
            Minecraft.getInstance().setScreen(new com.ziyete.jiuwei.client.ui.JiuweiPanelScreen(
                    com.ziyete.jiuwei.client.ui.JiuweiPanelScreen.Tab.SKILL, ownerName));
            return;
        }
        JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.BagActionPacket(127, false, 0));
        Minecraft.getInstance().setScreen(new com.ziyete.jiuwei.client.ui.JiuweiPanelScreen(
                com.ziyete.jiuwei.client.ui.JiuweiPanelScreen.Tab.BAG));
    }

    /**
     * 客户端缓降：本地玩家的速度是客户端自己算的，服务端改 motion 每 tick 都会被客户端移动包盖掉，
     * 所以必须在这里（玩家物理计算之前）先把竖直速度压到接近 0，让这一 tick 的重力也加不快。
     */
    /**
     * 0.6.76 Q/E 战术槽分流。
     *
     * @return true = 这次按键已经被槽吃掉，别再走伙伴技能
     */
    private static boolean tacticSlotKey(int which) {
        // 合体态：槽一律让位给伙伴技能（面板里可预装，解链后生效）
        if (JiuweiClientState.isLinked()) {
            return false;
        }
        if (!TacticalClientState.ready()) {
            return false;
        }
        // 空槽：不吞键，回落原本的伙伴技能键（避免把原玩法弄没）
        if (!TacticalClientState.filled(which)) {
            return false;
        }
        // SSC 技能：交客户端代发（按槽里记的能力键精确触发，拿不到才回落 1/2）
        if (TacticalClientState.isSkill(which)) {
            boolean ok = com.ziyete.jiuwei.compat.SscDispatch.pressSkill(which,
                    TacticalClientState.skillBindKey(which));
            if (!ok) {
                // 0.6.80：代发不了就当场说清楚，并且**不再把这次按键漏给伙伴技能**。
                // 漏过去只会让服务端弹「先链接九尾才能释放 Q / E」，玩家看着像战术槽没生效。
                say((TacticalClientState.skillName(which).isEmpty()
                        ? (which == 0 ? "Q" : "E") + " 槽的能力"
                        : TacticalClientState.skillName(which))
                        + " 没有独立按键（被动或需条件触发），按不出来");
            }
            return true;
        }
        TacticalClientState.requestTrigger(which);
        return true;
    }

    /** 往玩家头顶飘一条客户端提示（取不到玩家就静默） */
    private static void say(String text) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.player.displayClientMessage(net.minecraft.network.chat.Component.literal(text), true);
        }
    }

    private static void clampParachute() {
        Minecraft mc = Minecraft.getInstance();
        net.minecraft.world.entity.player.Player p = mc.player;
        if (p == null || !com.ziyete.jiuwei.client.JiuweiClientState.isParachuteOpen()) {
            return;
        }
        if (p.onGround() || p.isInWater() || p.isInLava() || p.isPassenger()) {
            return;
        }
        // 玩家身上有原版「缓降」效果：交给原版，别用伞的速度把它顶回 0.10
        if (p.hasEffect(net.minecraft.world.effect.MobEffects.SLOW_FALLING)) {
            return;
        }
        net.minecraft.world.phys.Vec3 m = p.getDeltaMovement();
        double cap = com.ziyete.jiuwei.link.Parachute.OPEN_FALL_SPEED;
        if (m.y < -cap) {
            p.setDeltaMovement(m.x, -cap, m.z);
        }
    }

    /**
     * 撤离点：站在点旁边、准星指向这个点，单击 F 起倒计时。
     *
     * 0.6.76 起由「互动 F」的单击分支调用，自己不再读按键点击；
     * 调用方已经确认"这一次是一次真的短按 F"。
     *
     * @return true 表示这一次 F 被撤离点用掉了，后面的交任务/补给不要再执行
     */
    private static boolean evacPointKey() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.screen != null) {
            return false;
        }
        if (com.ziyete.jiuwei.client.JiuweiClientState.isDowned()) {
            return false;
        }
        int[] near = com.ziyete.jiuwei.client.EvacPointClient.nearest(EVAC_RANGE);
        if (near == null) {
            return false;                          // 附近没有撤离点：不占用这次 F
        }
        if (crosshairOnFox()) {
            return false;                          // 准星压在九尾身上：F 归九尾
        }
        // 光"站在 16 格内"不够：准星没指向这个点就不许撤离。
        if (!evacAimedAt(near)) {
            return false;                          // 没对准：这次 F 不算撤离
        }
        JiuweiNetwork.sendEvacActivate(near[0], near[1], near[3]);
        return true;
    }

    /** 撤离点视线判定：远近都要求水平朝向大致对着点，远处再加整条视线的夹角与遮挡检查 */
    private static final double EVAC_AIM_DEG = 30.0D;
    /** 站在点上（这个距离内）只查水平朝向：低头看脚下光圈 / 抬头看光柱都算对准 */
    private static final double EVAC_AIM_CLOSE = 6.0D;
    /** 客户端撤离点作用距离，和服务端 32 格的余量对应 */
    public static final double EVAC_RANGE = 16.0D;

    /**
     * 准星是不是真的指向这个撤离点（HUD 提示也用它，保证"看到的提示"和"按下去会怎样"一致）。
     *
     * @param point EvacPointClient 的点：{type, x, y, z}
     */
    public static boolean evacAimedAt(int[] point) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || point == null || point.length < 4) {
            return false;
        }
        net.minecraft.world.phys.Vec3 eye = mc.player.getEyePosition();
        net.minecraft.world.phys.Vec3 look = mc.player.getViewVector(1.0F);
        net.minecraft.world.phys.Vec3 dir = new net.minecraft.world.phys.Vec3(
                point[1] + 0.5D - eye.x, point[2] + 0.6D - eye.y, point[3] + 0.5D - eye.z);
        double dist = dir.length();
        if (dist > EVAC_RANGE + 0.5D) {
            return false;
        }
        double flatLen = Math.hypot(dir.x, dir.z);
        double lookFlat = Math.hypot(look.x, look.z);
        if (flatLen > 0.6D && lookFlat > 1.0E-4D) {
            double cosFlat = (look.x * dir.x + look.z * dir.z) / (lookFlat * flatLen);
            if (Math.toDegrees(Math.acos(clampUnit(cosFlat))) > EVAC_AIM_DEG) {
                return false;                      // 水平方向都不朝这边：肯定不是对着撤离点
            }
        }
        if (dist <= EVAC_AIM_CLOSE) {
            return true;
        }
        double cos = (look.x * dir.x + look.y * dir.y + look.z * dir.z) / (look.length() * dist);
        if (Math.toDegrees(Math.acos(clampUnit(cos))) > EVAC_AIM_DEG) {
            return false;
        }
        // 遮挡：视线在到达撤离点之前先撞上方块（隔墙/隔楼板）就不算看得见
        net.minecraft.world.phys.HitResult hit = mc.player.pick(dist, 1.0F, false);
        if (hit instanceof net.minecraft.world.phys.BlockHitResult blockHit) {
            return blockHit.getLocation().distanceTo(eye) >= dist - 0.8D;
        }
        return true;
    }

    private static double clampUnit(double v) {
        return Math.min(1.0D, Math.max(-1.0D, v));
    }

    /** 硬判定：准星射线是不是真的命中九尾实体（不看角度、不看隐形狐狸） */
    public static boolean crosshairOnFoxEntity() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && mc.level != null && mc.crosshairPickEntity instanceof JiuweiFoxEntity;
    }

    /**
     * 准星 6 格内压在辐射信标上时，F 等价于右键：
     * 直接让 gameMode 走一次 useItemOn，服务端那边的 use() 就把人送进辐射区。
     * 这样不用新开一条网络包，信标与 /jiuwei rad 共用同一套落点逻辑。
     *
     * @return true 表示这次 F 已经被信标吃掉，后面的撤离点逻辑不要再处理
     */
    private static boolean radiationBeaconKey(Minecraft mc) {
        if (mc.player == null || mc.level == null) {
            return false;
        }
        net.minecraft.world.phys.HitResult probe = mc.player.pick(6.0D, 1.0F, false);
        if (!(probe instanceof net.minecraft.world.phys.BlockHitResult hit)) {
            return false;
        }
        if (!mc.level.getBlockState(hit.getBlockPos()).is(JiuweiMod.RADIATION_BEACON.get())) {
            return false;
        }
        // 0.6.76：F 只剩 PANEL 一条 mapping，这里不再自己读点击计数，
        // 由"互动 F 单击"分支在真按下时调用本方法，所以进到这里就直接走一次 useItemOn。
        mc.gameMode.useItemOn(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND, hit);
        return true;
    }

    /**
     * 准星是不是真的压在九尾身上。
     *
     * 不能直接用 aimedFox()：那个函数带"合体隐身在 3 格内直接认"的兜底（长按开面板要用），
     * 玩家一旦链接九尾，狐狸就隐身在脚边，会把每一次 F 都判成"对着九尾"，撤离永远按不出来。
     * 这里只看两种硬证据：射线真的打中狐狸实体，或者视线在 21 度以内正对着一只没隐身的狐狸。
     */
    public static boolean crosshairOnFox() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            return false;
        }
        if (mc.crosshairPickEntity instanceof JiuweiFoxEntity) {
            return true;
        }
        net.minecraft.world.phys.Vec3 eye = mc.player.getEyePosition();
        net.minecraft.world.phys.Vec3 look = mc.player.getLookAngle().normalize();
        for (JiuweiFoxEntity fox : mc.level.getEntitiesOfClass(JiuweiFoxEntity.class,
                mc.player.getBoundingBox().inflate(8.0D), fox -> !fox.isInvisible())) {
            net.minecraft.world.phys.Vec3 dir = fox.getBoundingBox().getCenter().subtract(eye);
            double dist = dir.length();
            if (dist < 0.01D || dist > 8.0D) {
                continue;
            }
            if (dir.normalize().dot(look) >= 0.93D) {
                return true;
            }
        }
        return false;
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        com.ziyete.jiuwei.client.JiuweiScreenGuard.tick();
        if (event.phase == TickEvent.Phase.END) {
            com.ziyete.jiuwei.compat.SscDispatch.clientTick();
            com.ziyete.jiuwei.client.JiuweiClientState.tickSelfRescue();
            com.ziyete.jiuwei.client.JiuweiClientState.tickUltimate();
            com.ziyete.jiuwei.client.SkillClientState.tick();
        }
        if (event.phase == TickEvent.Phase.START) {
            clampParachute();
            return;
        }
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        // 连杀模组的键位：每套方案只在启动后自动应用一次，
        // 免得"升级完忘了点重置，按键照旧冲突"
        com.ziyete.jiuwei.compat.KillstreakKeyLayout.autoApplyOnce();
        com.ziyete.jiuwei.compat.KillstreakAutoTune.autoApplyOnce();
        com.ziyete.jiuwei.compat.KillstreakViewPerf.tick();
        // 内存页的自动清理：只在堆占用超阈值时动手，最快 60 秒一次
        com.ziyete.jiuwei.client.MemoryOptimizer.tick();
        com.ziyete.jiuwei.client.EvacPointBeaconClient.tick();
        // 透墙浮标 / 指路条的取点：每 tick 按当前维度和距离重算一次
        com.ziyete.jiuwei.client.JiuweiPointMarks.tick();
        Minecraft mc = Minecraft.getInstance();
        // 调试用（-Djiuwei.selfbar=true）：自动关掉挡在前面的界面（模组更新提示页等），
        // 否则 HUD 里 mc.screen != null 的判断会让整块 HUD 不画，截不到读条
        if (Boolean.getBoolean("jiuwei.selfbar")) {
            selfBarClientTick++;
            if (mc.screen != null && mc.level != null) {
                mc.setScreen(null);
            }
        }
        if (mc.player == null || mc.level == null) {
            panelHold = 0;
            holdFired = false;
            jumpWasDown = false;
            return;
        }

        // 九尾铁砧：持 TACZ 枪时右键被枪吃掉，按住 F + 右键 才开锻造台
        boolean rightDown = mc.screen == null && mc.mouseHandler.isRightPressed();
        if (rightDown && !rightWasDown && JiuweiKeys.PANEL.isDown()) {
            net.minecraft.world.phys.HitResult hr = mc.hitResult;
            if (hr instanceof net.minecraft.world.phys.BlockHitResult) {
                net.minecraft.core.BlockPos anvilPos =
                        ((net.minecraft.world.phys.BlockHitResult) hr).getBlockPos();
                boolean onJiuweiAnvil = mc.level.getBlockState(anvilPos)
                        .is(com.ziyete.jiuwei.JiuweiMod.JIUWEI_ANVIL.get());
                boolean gun = com.ziyete.jiuwei.item.TaczLink.gunIdOf(mc.player.getMainHandItem()) != null
                        || com.ziyete.jiuwei.item.TaczLink.gunIdOf(mc.player.getOffhandItem()) != null;
                if (onJiuweiAnvil && gun) {
                    JiuweiNetwork.CHANNEL.sendToServer(
                            new JiuweiNetwork.OpenForgeRequestPacket(anvilPos));
                }
            }
        }
        rightWasDown = rightDown;
        // 空格：每次"按下"发一次，服务端判双击开伞 / 单击收伞
        boolean jumpDown = mc.screen == null && mc.options.keyJump.isDown();
        if (jumpDown && !jumpWasDown) {
            JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.ParachutePacket());
            com.mojang.logging.LogUtils.getLogger().info(
                    "[伞] 客户端发按键：本地open={} y={} onGround={} screen={}",
                    com.ziyete.jiuwei.client.JiuweiClientState.isParachuteOpen(),
                    String.format(java.util.Locale.ROOT, "%.2f", mc.player.getY()),
                    mc.player.onGround(), mc.screen == null ? "无" : mc.screen.getClass().getSimpleName());
        }
        jumpWasDown = jumpDown;

        // 落地兜底：人已经站地上了，客户端还记着"伞开着" → 收伞包多半丢了。
        // 站够 5 tick 就按一次空格逻辑主动让服务端收伞，同时把本地状态清掉，
        // 免得一直按伞的缓降速度 clamp（玩家看到的就是"落地了还在慢慢飘"）。
        if (mc.player.onGround() && com.ziyete.jiuwei.client.JiuweiClientState.isParachuteOpen()) {
            groundTicks++;
            if (groundTicks >= 5) {
                groundTicks = 0;
                JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.ParachutePacket());
                com.ziyete.jiuwei.client.JiuweiClientState.setParachute(false);
            }
        } else {
            groundTicks = 0;
        }

        // 倒地：Q 求救 / C 放弃 / X 自救；其余按键全屏蔽
        if (com.ziyete.jiuwei.client.JiuweiClientState.isDowned()) {
            // 别的模组开了界面（恐怖模组的死亡/重生过场等）：不吃按键，按键全交出去，避免两边抢
            if (com.ziyete.jiuwei.client.JiuweiScreenGuard.anyForeignScreen()) {
                panelHold = 0;
                holdFired = false;
                if (rescueTargetId != -1) {
                    JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.RescueHoldPacket(rescueTargetId, false));
                    rescueTargetId = -1;
                }
                return;
            }
            // 求救沿用 Q（现在 Q 是小技能1：冰弹），倒地时按 Q 发求救
            while (JiuweiKeys.ICE.consumeClick()) {
                JiuweiNetwork.CHANNEL.sendToServer(
                        new JiuweiNetwork.DownedActionPacket(JiuweiNetwork.DownedActionPacket.ACTION_SOS));
            }
            // 放弃改成"长按 C 3 秒"：以前是单击 C 直接放弃，玩家单击经常一发就被别的模组/输入法吃掉，
            // 表现为"按 C 没反应"。现在按裸 C 累加 tick，满 60 tick（3 秒）才发，中途松手归零。
            while (JiuweiKeys.SLIDE.consumeClick()) { }   // 只吞掉"滑铲"这个快捷键，避免倒地时触发滑铲
            boolean rawC = mc.screen == null
                    && com.mojang.blaze3d.platform.InputConstants.isKeyDown(
                            mc.getWindow().getWindow(), org.lwjgl.glfw.GLFW.GLFW_KEY_C);
            if (Boolean.getBoolean("jiuwei.selfbar")) {
                if (Boolean.getBoolean("jiuwei.giveupfull")) {
                    // 验证用：一直按着，满 60 tick 真的把放弃发出去
                    rawC = true;
                } else {
                    // 调试：假装按住 C（半个周期），只涨到 24 tick 就松开，永远不会真的放弃，方便截红条
                    rawC = (selfBarClientTick % 50) < 25;
                    if (com.ziyete.jiuwei.client.JiuweiClientState.getGiveUpTicks() >= 24) {
                        com.ziyete.jiuwei.client.JiuweiClientState.resetGiveUp();
                    }
                }
            }
            com.ziyete.jiuwei.client.JiuweiClientState.tickGiveUp(rawC);
            if (com.ziyete.jiuwei.client.JiuweiClientState.isGiveUpReady()) {
                JiuweiNetwork.CHANNEL.sendToServer(
                        new JiuweiNetwork.DownedActionPacket(JiuweiNetwork.DownedActionPacket.ACTION_GIVE_UP));
                com.ziyete.jiuwei.client.JiuweiClientState.resetGiveUp();
            }
            // 调试用（-Djiuwei.selfbar=true）：每 40 tick 模拟一次"按 X 自救"，
            // 走的完全是真实链路（发包 + 本地置读条），专门用来截蓝色读条
            if (Boolean.getBoolean("jiuwei.selfbar")) {
                if (selfBarClientTick % 5 == 0) {
                    JiuweiNetwork.CHANNEL.sendToServer(
                            new JiuweiNetwork.DownedActionPacket(JiuweiNetwork.DownedActionPacket.ACTION_SELF_RESCUE));
                    com.ziyete.jiuwei.client.JiuweiClientState.beginSelfRescue();
                }
            }
            // 自救写死认 X：底部条上写的就是 X，可"大技能"这个键位玩家可能改成了别的（B 等），
            // 那样按 X 根本没绑定、一点反应都没有 —— 所以这里直接读裸 X 键。
            // 原版死亡界面开着时也算：那个界面会吃掉按键，玩家会觉得"按一下没反应、得长按"
            boolean rawX = (mc.screen == null
                    || mc.screen instanceof net.minecraft.client.gui.screens.DeathScreen)
                    && JiuweiKeys.SMITE.getKey().getValue() != org.lwjgl.glfw.GLFW.GLFW_KEY_X
                    && com.mojang.blaze3d.platform.InputConstants.isKeyDown(
                            mc.getWindow().getWindow(), org.lwjgl.glfw.GLFW.GLFW_KEY_X);
            // 自救是长按：按住 X 不放才读条，松手立刻中断（单击不会触发）
            boolean holdX = rawX || JiuweiKeys.SMITE.isDown();
            while (JiuweiKeys.SMITE.consumeClick()) { }
            if (holdX) {
                if (!xWasDown) {
                    JiuweiNetwork.CHANNEL.sendToServer(
                            new JiuweiNetwork.DownedActionPacket(JiuweiNetwork.DownedActionPacket.ACTION_SELF_RESCUE));
                } else if (mc.player != null && mc.player.tickCount % 5 == 0) {
                    // 心跳：按住期间每 5 tick 补一条，服务端 2 秒收不到就当松手
                    JiuweiNetwork.CHANNEL.sendToServer(
                            new JiuweiNetwork.DownedActionPacket(JiuweiNetwork.DownedActionPacket.ACTION_SELF_RESCUE));
                }
                com.ziyete.jiuwei.client.JiuweiClientState.beginSelfRescue();
            } else if (xWasDown) {
                JiuweiNetwork.CHANNEL.sendToServer(
                        new JiuweiNetwork.DownedActionPacket(JiuweiNetwork.DownedActionPacket.ACTION_SELF_RELEASE));
                com.ziyete.jiuwei.client.JiuweiClientState.stopSelfRescue();
            }
            xWasDown = holdX;
            while (JiuweiKeys.LINK.consumeClick()) { }
            while (JiuweiKeys.WEATHER.consumeClick()) { }
            while (JiuweiKeys.ULTIMATE.consumeClick()) { }
            while (JiuweiKeys.PANEL.consumeClick()) { }
            panelHold = 0;
            holdFired = false;
            if (rescueTargetId != -1) {
                JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.RescueHoldPacket(rescueTargetId, false));
                rescueTargetId = -1;
            }
            return;
        }

        // 准星对着倒地队友（3 格内）：F 变成"按住救援"，此时不再补給/开面板
        xWasDown = false;
        com.ziyete.jiuwei.client.JiuweiClientState.resetGiveUp();
        net.minecraft.world.entity.player.Player downedTarget = mc.screen == null
                ? aimedDownedPlayer() : null;
        if (downedTarget != null) {
            while (JiuweiKeys.PANEL.consumeClick()) { }
            panelHold = 0;
            holdFired = false;
            if (JiuweiKeys.PANEL.isDown()) {
                if (rescueTargetId != downedTarget.getId() || mc.player.tickCount % 5 == 0) {
                    JiuweiNetwork.CHANNEL.sendToServer(
                            new JiuweiNetwork.RescueHoldPacket(downedTarget.getId(), true));
                    rescueTargetId = downedTarget.getId();
                }
            } else if (rescueTargetId != -1) {
                JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.RescueHoldPacket(rescueTargetId, false));
                rescueTargetId = -1;
            }
        } else if (rescueTargetId != -1) {
            // 看开了 / 走远了：立刻告诉服务端停手
            JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.RescueHoldPacket(rescueTargetId, false));
            rescueTargetId = -1;
        }

        boolean down = mc.screen == null && JiuweiKeys.PANEL.isDown();
        // 把 KeyMapping 的点击缓存清掉，免得和单击逻辑打架
        while (JiuweiKeys.PANEL.consumeClick()) { }

        if (mc.screen != null) {
            if (!down) {
                panelHold = 0;
                holdFired = false;
            }
            c4Hold = 0;
            c4HoldPos = null;
            return;
        }

        if (downedTarget != null) {
            // 正在做救援 F：不补給、不开面板，直接往下走其它按键
            panelHold = 0;
            holdFired = false;
            c4Hold = 0;
            c4HoldPos = null;
        } else if (mc.screen == null && JiuweiKeys.PANEL.isDown() && aimedC4() != null) {
            // 破坏目标任务：准星对着 C4，长按 F 两秒点燃（点着之前不开面板、不补弹）
            net.minecraft.core.BlockPos target = aimedC4();
            panelHold = 0;
            holdFired = false;
            if (target == null) {
                c4Hold = 0;
                c4HoldPos = null;
            } else {
                if (c4HoldPos == null || !c4HoldPos.equals(target)) {
                    c4HoldPos = target;
                    c4Hold = 0;
                }
                c4Hold++;
                int pct = Math.min(100, c4Hold * 100 / HOLD_TICKS);
                if (pct < 100) {
                    mc.player.displayClientMessage(Component.literal(
                            "点燃 C4… " + pct + "%（按住 F 别松）"), true);
                }
                if (c4Hold >= HOLD_TICKS) {
                    JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.C4IgnitePacket(target));
                    c4Hold = 0;
                    c4HoldPos = null;
                }
            }
        } else if (down) {
            panelHold++;
            if (!holdFired && panelHold >= HOLD_TICKS) {
                holdFired = true;
                if (canOpenPanel()) {
                    openPanel();
                } else {
                    com.mojang.logging.LogUtils.getLogger().info(
                            "[面板] 长按 F 没开：准星没对准、未链接、8 格内也没有自己的九尾");
                }
                // 没对准就什么都不做：准星旁会有悬浮提示，不再用聊天/行动栏刷屏
            }
        } else {
            if (panelHold > 0 && !holdFired) {
                // 0.6.76：F 只剩这一条 mapping，短按的优先级在这里一次分派：
                // 辐射信标（准星压在信标上，等价右键）> 撤离点（对着点撤）> 交任务 > 补给
                if (!radiationBeaconKey(mc) && !evacPointKey()) {
                    JiuweiFoxEntity questActor = aimedQuestActor();
                    if (questActor != null) {
                        JiuweiNetwork.CHANNEL.sendToServer(
                                new JiuweiNetwork.QuestSubmitPacket(questActor.getId()));
                    } else {
                        // 一律发包：近了补，远了由服务端回一句"走到 4 格内"，不再静默
                        JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.RefillPacket());
                    }
                }
            }
            panelHold = 0;
            holdFired = false;
        }

        if (com.ziyete.jiuwei.compat.KillstreakCompat.busyWithInput()) {
            // 连杀模组占着输入（炮艇 / 遥控 / 平板瞄准 / 呼叫演出）时，我方技能键与轮盘键一律让位：
            // 只把点击缓存吞掉，不退化成"按了没反应还留在队列里下次触发"
            while (JiuweiKeys.LINK.consumeClick()) { }
            while (JiuweiKeys.ICE.consumeClick()) { }
            while (JiuweiKeys.WEATHER.consumeClick()) { }
            while (JiuweiKeys.SMITE.consumeClick()) { }
            while (JiuweiKeys.ULTIMATE.consumeClick()) { }
            while (JiuweiKeys.SLIDE.consumeClick()) { }
            while (JiuweiKeys.STREAK.consumeClick()) { }
        } else {
            while (JiuweiKeys.LINK.consumeClick()) {
                JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.LinkPacket());
            }
            // 技能栏：Q 吟唱 / E 形态技能 / X 大技能（只装备两个小技能，冰锥已退役）
            // 0.6.76：Q/E 先问战术槽 —— 合体态让位给伙伴技能，未链接且槽里装了东西才接管
            while (JiuweiKeys.ICE.consumeClick()) {
                if (!tacticSlotKey(0)) {
                    JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.SkillPacket(JiuweiNetwork.SKILL_SLOT_CHANT));
                }
            }
            while (JiuweiKeys.WEATHER.consumeClick()) {
                if (!tacticSlotKey(1)) {
                    JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.SkillPacket(JiuweiNetwork.SKILL_SLOT_A));
                }
            }
            while (JiuweiKeys.SMITE.consumeClick()) {
                JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.SkillPacket(JiuweiNetwork.SKILL_SLOT_ULT));
            }
            // K：终极轮盘（击杀 30 只之后才能放）
            while (JiuweiKeys.ULTIMATE.consumeClick()) {
                Minecraft.getInstance().setScreen(
                        new com.ziyete.jiuwei.client.ui.JiuweiUltimateWheelScreen());
            }
            while (JiuweiKeys.SLIDE.consumeClick()) {
                JiuweiNetwork.CHANNEL.sendToServer(new JiuweiNetwork.SlidePacket());
            }
            // U：连杀轮盘。没装 Killstreaks 时这个键根本不注册，这里也一律不弹提示、不开空界面
            if (com.ziyete.jiuwei.compat.KillstreakCompat.installed()) {
                while (JiuweiKeys.STREAK.consumeClick()) {
                    Minecraft.getInstance().setScreen(
                            new com.ziyete.jiuwei.client.ui.StreakWheelScreen());
                }
            }
        }
    }
}

