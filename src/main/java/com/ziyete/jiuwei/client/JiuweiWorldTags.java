package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.JiuweiMod;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 高空地名标签（参考 COD 战区空中看到的 FACTORY / HEADQUARTERS）。
 *
 * 0.4.37 世界空间 3D 文字 + 屏幕空间防重叠：
 * 1) 每条地名高度 = 「它自己脚下那一列地面方块 y + FLOAT_ABOVE」，玩家离地不足 SHOW_ABOVE 隐藏
 * 2) AFTER_ENTITIES 里用 Font.drawInBatch 画进世界：M0*T(相对相机)*camera.rotation()*S，
 *    billboard 始终正对相机；NORMAL 深度测试，会被地形挡住，不是 HUD 置顶
 * 3) 绘制期把雾推到极远，高空标签不被雾色冲淡
 * 4) 先把每个标签投影到屏幕像素坐标、算包围盒；屏幕外 / 贴边的丢弃，再按距离近优先做矩形碰撞，
 *    重叠的远标签直接不画，避免多条字叠成一团
 * 5) 修饰语 4 来源（真实群系 / 结构 / 自然地貌 / 人文聚落）哈希轮换，避免在海洋上空全是「海洋·xxx」
 *
 * 兼容：测试实例 Forge 47.4.16 的 RenderLevelStageEvent.getPoseStack() 返回 PoseStack，
 * 编译用的 47.4.29 返回 Matrix4f（字节码描述符不同），用反射取运行时对象，仅用于诊断。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class JiuweiWorldTags {

    /** 地名绝对高度 = 「它自己脚下那一列的地面方块 y」+ FLOAT_ABOVE（地面在 50，字就在 150） */
    private static final int FLOAT_ABOVE = 100;
    /** 玩家 y 高于自己脚下地面多少格才显示：低于这层就不出字，站在地上不会冒一片字 */
    private static final int SHOW_ABOVE = 100;
    private static final int STEP = 64;
    private static final int RANGE = 320;
    private static final int MIN_DIST = 96;
    private static final long REFRESH_TICKS = 100L;
    /** 字色：亮青绿 */
    private static final int TAG_COLOR = 0xFF66FFA0;
    /** 目标屏幕字高（实际帧缓冲像素，汉字字形约占字体行高 8/9） */
    private static final float TARGET_PX = 30.0F;
    /** 世界缩放上下限（1 字体像素 = scale 个方块；实体名牌是 0.025，这里是高空大标牌） */
    private static final float SCALE_MIN = 0.6F;
    private static final float SCALE_MAX = 4.0F;
    /** 屏幕边缘留白与标签间碰撞外扩（像素） */
    private static final float EDGE_PAD = 10.0F;
    private static final float COLLIDE_PAD = 7.0F;

    /**
     * 固定地名库（180 个，全部群系共用一批）：
     * - 中式自然通名：青山、柳溪、三道沟这类山水沟岭
     * - 中式人文聚落：马家屯、永安镇、龙王庙这类村寨庙铺
     * - 国外音译地名：厄尔多、格里姆斯比这类
     * - 国外通名组合：厄尔多堡、巴拉姆顿、洛萨郡这种 -burg / -ton / -shire 的音译
     */
    private static final String[] PLACES = {
            // 中式自然（60）
            "青山", "白水", "柳溪", "石桥", "松岭", "枫林", "梅谷", "竹坞", "龙泉", "玉泉",
            "金沙", "黄土岗", "乱石滩", "三道沟", "五里铺", "双塔", "独松", "月牙湾", "回龙湾", "清风岭",
            "寒山", "白石沟", "红石岭", "青石桥", "白马坡", "黑龙潭", "卧牛山", "马鞍岭", "凤凰台", "燕子坞",
            "蝴蝶谷", "麒麟岗", "白虎岭", "青龙峡", "朱雀崖", "玄武潭", "云雾山", "松花岭", "翠屏山", "赤水河",
            "银河沟", "梅子溪", "桃花源", "杏花村", "梨树沟", "桑树坪", "杨柳河", "梧桐岭", "槐树庄", "枣林铺",
            "桐树湾", "石岭子", "沙河沿", "黑土坡", "白桦岭", "红松沟", "青松岭", "翠竹坡", "绿水湾", "金鸡岭",
            // 中式人文（40）
            "马家屯", "杨家湾", "李家坳", "张家沟", "王家营", "刘家堡", "陈家坪", "高老庄", "太平村", "永安镇",
            "永宁堡", "长乐坊", "平安寨", "丰乐集", "兴隆场", "福寿屯", "顺河店", "清凉寺", "观音庙", "龙王庙",
            "土地庙", "山神庙", "城隍庙", "关帝庙", "三官庙", "双龙寺", "宝塔寺", "白云观", "清风观", "望江楼",
            "钟鼓楼", "鼓楼街", "十字街", "南关厢", "北门里", "西门铺", "东关镇", "后街村", "前屯子", "新立屯",
            // 国外音译（50）
            "厄尔多", "巴拉姆", "科瑞恩", "塔西亚", "瓦兰", "塞壬", "洛萨", "格里芬", "卡赞", "涅瓦",
            "多玛", "佩兰", "萨迦", "霍尔", "伊斯塔", "诺兰", "雷文", "乌尔", "奥兰", "温特",
            "奥德里奇", "格里姆斯比", "瓦伦丁", "诺森伯兰", "海伯利安", "阿卡迪亚", "塔尔塔罗斯", "米诺斯", "埃兰", "塞浦路斯",
            "阿尔比恩", "洛林", "佛兰德", "勃艮第", "阿基坦", "诺曼底", "莱茵", "多瑙", "喀尔巴阡", "伊比利亚",
            "安达卢西亚", "加泰罗尼亚", "普罗旺斯", "香槟", "布列塔尼", "诺维亚", "塞尔维亚", "瓦尔登", "艾森堡", "赫尔辛",
            // 国外通名（30）
            "厄尔多堡", "巴拉姆顿", "科瑞恩维尔", "塔西亚堡", "瓦兰港", "塞壬堡", "洛萨郡", "格里芬顿", "卡赞港", "涅瓦堡",
            "多玛郡", "佩兰顿", "萨迦堡", "霍尔郡", "伊斯塔港", "诺兰堡", "雷文顿", "乌尔郡", "奥兰港", "温特堡",
            "奥德里奇顿", "瓦伦丁堡", "诺森伯兰郡", "阿卡迪亚港", "米诺斯堡", "埃兰郡", "洛林堡", "莱茵港", "多瑙堡", "诺曼底郡"
    };

    /** 结构修饰语：建筑 / 遗迹类型（客户端拿不到真实结构数据，按哈希点缀） */
    private static final String[] STRUCTS = {"矿洞", "废墟", "哨站", "要塞", "村落", "遗迹", "塔楼", "营地"};

    /** 自然地貌修饰语（与 PLACES 不重复，避免在海洋上空全是「海洋·xxx」） */
    private static final String[] NATURE_PREFIX = {
            "滨海", "湖心", "山坳", "河谷", "林间", "雪原", "荒原", "高地", "半岛", "群岛",
            "峡湾", "绿洲", "戈壁", "沼泽", "丘陵", "台地", "峡谷", "盆地", "岬角", "滩涂",
            "溪谷", "林海", "沙洲", "崖壁"
    };

    /** 人文聚落修饰语 */
    private static final String[] HUMAN_PREFIX = {
            "老屯", "新屯", "前村", "后村", "东堡", "西堡", "南营", "北寨", "上庄", "下庄",
            "老街", "新街", "渡口", "驿站", "关卡", "码头", "集市", "书院", "祠堂", "磨坊",
            "船坞", "客栈", "货栈", "瞭望台"
    };

    private static final List<Tag> TAGS = new ArrayList<>();
    private static long lastRefresh = -REFRESH_TICKS * 2;
    private static double lastX;
    private static double lastZ;
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("jiuwei-tags");
    private static int cachedGround = Integer.MIN_VALUE;
    private static long cachedTick = -1L;
    private static double cachedPlayerY;
    private static boolean diagLogged;
    private static long lastLogTick = -1L;
    private static long lastLogTick2 = -1L;
    /** 缓存反射拿到的 getPoseStack 方法，避免每帧查找 */
    private static Method poseStackGetter;

    private JiuweiWorldTags() {}

    private static final class Tag {
        final double x;
        final double y;
        final double z;
        final String name;

        Tag(double x, double y, double z, String name) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.name = name;
        }
    }

    /** 一个通过投影 / 包围盒筛选、待绘制的标签 */
    private static final class Candidate {
        final Tag tag;
        final Matrix4f matrix;
        final int width;
        final float sx;
        final float sy;
        final float wPx;
        final float hPx;
        final float depth;

        Candidate(Tag tag, Matrix4f matrix, int width, float sx, float sy, float wPx, float hPx, float depth) {
            this.tag = tag;
            this.matrix = matrix;
            this.width = width;
            this.sx = sx;
            this.sy = sy;
            this.wPx = wPx;
            this.hPx = hPx;
            this.depth = depth;
        }
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (!diagLogged) {
            diagLogged = true;
            LOG.info("[tags] world-space entry ok, player={} screen={} hideGui={}",
                    mc.player != null, mc.screen != null, mc.options.hideGui);
        }
        if (mc.player == null || mc.level == null || mc.screen != null || mc.options.hideGui) {
            return;
        }
        // 连杀模组占着输入（炮艇 / 遥控 / 平板瞄准 / 进场演出）时，别叠加我们这层世界字：
        // 那几种视角是它自己再渲染一遍世界，我们这层每帧要给一堆生物算投影+画字，很吃帧
        if (com.ziyete.jiuwei.compat.KillstreakCompat.busyWithInput()) {
            return;
        }

        int px = mc.player.blockPosition().getX();
        int pz = mc.player.blockPosition().getZ();
        long gt = mc.level.getGameTime();
        int ground = playerGround(mc, px, pz, gt);
        double diff = mc.player.getY() - ground;
        logIfDue(gt, "playerY=" + String.format("%.2f", mc.player.getY()) + " ground=" + ground
                + " diff=" + String.format("%.2f", diff) + " need=" + SHOW_ABOVE + " tags=" + TAGS.size());
        if (diff < SHOW_ABOVE) {
            TAGS.clear();
            return;
        }
        refreshIfNeeded(mc, px, pz);
        if (TAGS.isEmpty()) {
            return;
        }

        Camera cam = event.getCamera();
        Vec3 eye = cam.getPosition();
        float yawDeg = cam.getYRot();
        float pitchDeg = cam.getXRot();
        double yaw = Math.toRadians(yawDeg);
        double pitch = Math.toRadians(pitchDeg);
        double cp = Math.cos(pitch);
        double sp = Math.sin(pitch);
        // 视线方向（用来做相机前方裁剪）
        double fx = -Math.sin(yaw) * cp;
        double fy = -sp;
        double fz = Math.cos(yaw) * cp;

        double fov = mc.options.fov().get();
        double tanV = Math.tan(Math.toRadians(fov * 0.5));
        int winW = mc.getWindow().getWidth();
        int winH = mc.getWindow().getHeight();
        float aspect = (float) winW / (float) winH;

        // 视图旋转 M0 = Rx(pitch) * Ry(yaw+180)，与 GameRenderer.renderLevel 一致
        Matrix4f view = new Matrix4f()
                .rotationX((float) Math.toRadians(pitchDeg))
                .mul(new Matrix4f().rotationY((float) Math.toRadians(yawDeg + 180.0F)));
        Matrix4f billboard = new Matrix4f().rotation(cam.rotation());

        // 诊断：事件传入 PoseStack 的原始矩阵（仅日志）
        String rawDesc = "no-ps";
        PoseStack ps = acquirePoseStack(event);
        if (ps != null) {
            Matrix4f r = ps.last().pose();
            rawDesc = String.format("raw=(%.2f,%.2f,%.2f|%.2f,%.2f,%.2f|%.2f,%.2f,%.2f)",
                    r.m00(), r.m01(), r.m02(), r.m10(), r.m11(), r.m12(), r.m20(), r.m21(), r.m22());
        }

        // 绘制期间把雾推到极远，避免高空标签被雾色冲淡；endBatch 后恢复
        float oldFogStart = RenderSystem.getShaderFogStart();
        float oldFogEnd = RenderSystem.getShaderFogEnd();
        RenderSystem.setShaderFogStart(-1000.0F);
        RenderSystem.setShaderFogEnd(1_000_000.0F);

        // ---------- 阶段 1：投影 + 包围盒，收集候选 ----------
        List<Candidate> candidates = new ArrayList<>();
        int behind = 0;
        int offscreen = 0;
        for (Tag t : TAGS) {
            double dx = t.x - eye.x;
            double dy = t.y - eye.y;
            double dz = t.z - eye.z;
            double zc = dx * fx + dy * fy + dz * fz;
            if (zc < 4.0) {
                behind++;
                continue;
            }

            // 相机空间坐标（M0 * rel），depth 为沿视线的正深度
            Vector3f cs = new Vector3f((float) dx, (float) dy, (float) dz);
            view.transformPosition(cs);
            float depth = -cs.z;
            if (depth < 4.0F) {
                behind++;
                continue;
            }

            // 距离自适应缩放
            double worldH = TARGET_PX * 2.0 * depth * tanV / (double) winH;
            float scale = (float) (worldH / 9.0);
            if (scale < SCALE_MIN) {
                scale = SCALE_MIN;
            } else if (scale > SCALE_MAX) {
                scale = SCALE_MAX;
            }

            int w = mc.font.width(t.name);

            // 投影到屏幕像素（y 向下）
            float ndcX = cs.x / (depth * (float) tanV * aspect);
            float ndcY = cs.y / (depth * (float) tanV);
            float sx = (ndcX * 0.5F + 0.5F) * winW;
            float sy = (1.0F - (ndcY * 0.5F + 0.5F)) * winH;

            // 屏幕包围盒（像素）
            float wPx = (w * scale) * winW / (2.0F * depth * (float) tanV * aspect);
            float hPx = 9.0F * scale * winH / (2.0F * depth * (float) tanV);

            // 整个包围盒必须在屏幕内（留边），避免边缘被裁掉半个字
            if (sx - wPx / 2.0F < EDGE_PAD || sx + wPx / 2.0F > winW - EDGE_PAD
                    || sy - hPx / 2.0F < EDGE_PAD || sy + hPx / 2.0F > winH - EDGE_PAD) {
                offscreen++;
                continue;
            }

            Matrix4f matrix = new Matrix4f(view)
                    .translate((float) dx, (float) dy, (float) dz)
                    .mul(billboard)
                    .scale(-scale, -scale, scale);
            candidates.add(new Candidate(t, matrix, w, sx, sy, wPx, hPx, depth));
        }

        // ---------- 阶段 2：近优先排序 + 矩形碰撞去重 ----------
        candidates.sort(Comparator.comparingDouble(c -> c.depth));
        List<Candidate> visible = new ArrayList<>();
        List<float[]> placed = new ArrayList<>();
        int overlapped = 0;
        for (Candidate c : candidates) {
            float x0 = c.sx - c.wPx / 2.0F - COLLIDE_PAD;
            float y0 = c.sy - c.hPx / 2.0F - COLLIDE_PAD;
            float x1 = c.sx + c.wPx / 2.0F + COLLIDE_PAD;
            float y1 = c.sy + c.hPx / 2.0F + COLLIDE_PAD;
            boolean hit = false;
            for (float[] r : placed) {
                if (x0 < r[2] && x1 > r[0] && y0 < r[3] && y1 > r[1]) {
                    hit = true;
                    break;
                }
            }
            if (hit) {
                overlapped++;
                continue;
            }
            placed.add(new float[]{x0, y0, x1, y1});
            visible.add(c);
        }

        // ---------- 阶段 3：绘制 ----------
        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();
        for (Candidate c : visible) {
            // NORMAL = 深度测试（被地形 / 实体遮挡）；FULL_BRIGHT 始终亮绿
            // y 偏移半个行高，让文字几何中心对齐世界锚点 t（ground+100），投影包围盒也以 t 为中心
            mc.font.drawInBatch(c.tag.name, -c.width * 0.5F, -mc.font.lineHeight * 0.5F, TAG_COLOR, false,
                    c.matrix, buffer, Font.DisplayMode.NORMAL, 0, LightTexture.FULL_BRIGHT);
        }
        buffer.endBatch();

        RenderSystem.setShaderFogStart(oldFogStart);
        RenderSystem.setShaderFogEnd(oldFogEnd);

        logIfDue2(gt, "vis=" + visible.size() + " cand=" + candidates.size()
                + " behind=" + behind + " off=" + offscreen + " overlap=" + overlapped
                + " pitch=" + String.format("%.1f", pitchDeg)
                + (visible.isEmpty() ? "" : " firstD=" + String.format("%.1f", visible.get(0).depth)
                        + " firstWpx=" + Math.round(visible.get(0).wPx)
                        + " firstHpx=" + Math.round(visible.get(0).hPx))
                + " " + rawDesc);
    }

    /**
     * 反射取事件里的 PoseStack（仅诊断用）：
     * 47.4.16 返回 com.mojang.blaze3d.vertex.PoseStack（直接用）；
     * 47.4.29 返回 org.joml.Matrix4f（包进一个新的 PoseStack 再用）。
     */
    private static PoseStack acquirePoseStack(RenderLevelStageEvent event) {
        try {
            if (poseStackGetter == null) {
                poseStackGetter = event.getClass().getMethod("getPoseStack");
            }
            Object value = poseStackGetter.invoke(event);
            if (value instanceof PoseStack) {
                return (PoseStack) value;
            }
            if (value instanceof Matrix4f) {
                PoseStack wrapped = new PoseStack();
                wrapped.last().pose().set((Matrix4f) value);
                return wrapped;
            }
            LOG.warn("[tags] unexpected poseStack type: {}", value == null ? "null" : value.getClass().getName());
        } catch (Throwable t) {
            LOG.error("[tags] acquirePoseStack failed", t);
        }
        return null;
    }

    /** 每满 100 tick 打一行，避免每帧刷屏 */
    private static boolean logIfDue(long gt, String msg) {
        if (lastLogTick < 0L || gt - lastLogTick >= 100L) {
            lastLogTick = gt;
            LOG.info("[tags] " + msg);
            return true;
        }
        return false;
    }

    /** 第二条日志的独立计时（同一 tick 内可以打两行不同内容） */
    private static boolean logIfDue2(long gt, String msg) {
        if (lastLogTick2 < 0L || gt - lastLogTick2 >= 100L) {
            lastLogTick2 = gt;
            LOG.info("[tags] " + msg);
            return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- 地面高度与采样

    /**
     * 从 fromY 往下找第一个有碰撞体积的方块，作为"这一列的地面"。
     * 不用 heightmap：这个存档/dimension 下 getHeight 一直返回世界最低 y（-64），
     * 会把"离地"误算成 128 格，站地面也会冒出一片地名。
     */
    private static int groundBelow(Minecraft mc, int x, int z, int fromY) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        int minY = mc.level.getMinBuildHeight();
        int start = Math.min(fromY, mc.level.getMaxBuildHeight() - 1);
        for (int y = start; y >= minY; y--) {
            p.set(x, y, z);
            if (!mc.level.getBlockState(p).getCollisionShape(mc.level, p).isEmpty()) {
                return y;
            }
        }
        return Integer.MIN_VALUE;
    }

    /** 玩家脚下地面高度，缓存 1 秒，避免每帧往下扫一长串方块 */
    private static int playerGround(Minecraft mc, int px, int pz, long gt) {
        if (cachedGround == Integer.MIN_VALUE || gt - cachedTick >= 20L
                || Math.abs(mc.player.getY() - cachedPlayerY) > 25.0) {
            int g = groundBelow(mc, px, pz, (int) Math.floor(mc.player.getY()));
            cachedGround = g == Integer.MIN_VALUE ? mc.level.getMinBuildHeight() : g;
            cachedTick = gt;
            cachedPlayerY = mc.player.getY();
        }
        return cachedGround;
    }

    private static void refreshIfNeeded(Minecraft mc, int px, int pz) {
        long now = mc.level.getGameTime();
        if (now - lastRefresh < REFRESH_TICKS
                && Math.abs(mc.player.getX() - lastX) < MIN_DIST
                && Math.abs(mc.player.getZ() - lastZ) < MIN_DIST) {
            return;
        }
        lastRefresh = now;
        lastX = mc.player.getX();
        lastZ = mc.player.getZ();
        TAGS.clear();
        int scanTop = (int) mc.player.getY() + 64;
        for (int dx = -RANGE; dx <= RANGE; dx += STEP) {
            for (int dz = -RANGE; dz <= RANGE; dz += STEP) {
                double d = Math.sqrt((double) dx * dx + (double) dz * dz);
                if (d < MIN_DIST || d > RANGE) {
                    continue;
                }
                int x = px + dx;
                int z = pz + dz;
                if (!mc.level.hasChunkAt(new BlockPos(x, 64, z))) {
                    continue;
                }
                int surf = groundBelow(mc, x, z, scanTop);
                if (surf == Integer.MIN_VALUE) {
                    continue;
                }
                int y = surf + FLOAT_ABOVE;
                BlockPos at = new BlockPos(x, y, z);
                var holder = mc.level.getBiome(at);
                String biomeName = holder.unwrapKey()
                        .map(k -> net.minecraft.network.chat.Component.translatable(
                                "biome." + k.location().getNamespace() + "." + k.location().getPath()).getString())
                        .orElse("荒野");
                TAGS.add(new Tag(x, y, z, label(x, z, biomeName)));
            }
        }
    }

    /**
     * 两段式命名：修饰语 + 固定地名词，例如「滨海·厄尔多」「哨站·巴拉姆」。
     * 修饰语按坐标哈希在 4 个来源间轮换，避免在同一群系（如大片海洋）上空全是同一个前缀：
     * 0 真实群系名 / 1 结构名 / 2 自然地貌 / 3 人文聚落。
     * 固定词由坐标哈希决定，同一坐标永远同一个名字。
     */
    private static String label(int x, int z, String biomeName) {
        int h = (x * 73856093) ^ (z * 19349663);
        String place = PLACES[Math.floorMod(h, PLACES.length)];
        int kind = Math.floorMod(h, 4);
        String prefix;
        if (kind == 0) {
            prefix = (biomeName == null || biomeName.isEmpty()) ? "荒野" : biomeName;
        } else if (kind == 1) {
            prefix = STRUCTS[Math.floorMod(h / 11 + 5, STRUCTS.length)];
        } else if (kind == 2) {
            prefix = NATURE_PREFIX[Math.floorMod(h / 7 + 3, NATURE_PREFIX.length)];
        } else {
            prefix = HUMAN_PREFIX[Math.floorMod(h / 13 + 1, HUMAN_PREFIX.length)];
        }
        return prefix + "·" + place;
    }
}
