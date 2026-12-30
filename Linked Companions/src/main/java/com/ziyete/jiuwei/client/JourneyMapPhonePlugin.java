package com.ziyete.jiuwei.client;

import com.mojang.logging.LogUtils;
import journeymap.api.v2.client.IClientAPI;
import journeymap.api.v2.client.IClientPlugin;
import journeymap.api.v2.client.display.DisplayType;
import journeymap.api.v2.client.display.MarkerOverlay;
import journeymap.api.v2.client.display.PolygonOverlay;
import journeymap.api.v2.client.model.MapImage;
import journeymap.api.v2.client.model.MapPolygon;
import journeymap.api.v2.client.model.ShapeProperties;
import journeymap.api.v2.common.Context;
import journeymap.api.v2.common.JourneyMapPlugin;
import journeymap.api.v2.common.waypoint.Waypoint;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;

/**
 * 旅行地图（JourneyMap）联动：把模组刷出来的每一台话机标在地图上。
 *
 * 用地图的"图形/标记"，不是玩家路点：路点会进旅行地图的路点管理器、和玩家自己建的标点混在一起；
 * 图形只画在绘图层上，话机被接单消耗后直接撤掉，不在玩家路点里留任何东西。
 *
 * 注意：旅行地图的 Overlay 第一个构造参数取的是"模组名"，不是随便的分组名，
 * 传错会被它当成另一个模组、图形永远画不出来，所以这里统一用 MOD_ID。
 */
@JourneyMapPlugin(apiVersion = "1.20.1-2.0.0", dependencies = {}, require = false)
public class JourneyMapPhonePlugin implements IClientPlugin {

    private static final Logger LOG = LogUtils.getLogger();
    private static final String MOD_ID = "jiuwei";
    private static final String ICON_PATH = "textures/gui/phone_marker.png";
    private static final String EVAC_ICON_PATH = "textures/gui/map_evac.png";
    private static final String EVAC_URGENT_ICON_PATH = "textures/gui/map_evac_urgent.png";
    private static final int ICON_SIZE = 32;
    /** 撤离点图标在地图上画多大（像素）：32 太小，缩远一点就看不见了 */
    private static final int EVAC_DISPLAY = 48;
    /** 撤离点地面色块半边长（格）：低缩放下靠这块色块也能一眼找到 */
    private static final double EVAC_PLAZA_HALF = 5.0;
    private static final int EVAC_GREEN = 0x33FF66;
    private static final int EVAC_YELLOW = 0xFFC21A;
    private static final double PLAZA_SIZE = 2.0;

    private static final int GREEN = 0x33FF66;

    private static IClientAPI api;
    private static MapImage phoneIcon;
    private static MapImage evacIcon;
    private static MapImage evacUrgentIcon;
    private static com.mojang.blaze3d.platform.NativeImage phoneImage;
    private static ResourceKey<Level> lastDim;
    /** 辐射圈只有一块，存起来好按需替换 */
    private static PolygonOverlay radOverlay;
    /** 辐射源中心那枚图标（静默期/扩散期都指在源头上） */
    private static MarkerOverlay radMarker;
    private static MapImage radMapIcon;
    /** 地图圈日志节流：5 秒最多一条 */
    private static long lastRadLogMs;
    private static final String RAD_ICON_PATH = "textures/gui/map_rad.png";
    private static final int RAD_ICON_DISPLAY = 40;
    private static final int RAD_SEGMENTS = 36;
    private static final int RAD_FILL = 0xFF5A0A;
    private static final int RAD_STROKE = 0xFF7A1A;
    /** 静默期只标泄漏源，用紫色，和平时的橙红扩散圈分开 */
    private static final int RAD_PURPLE_FILL = 0x7A2BD0;
    private static final int RAD_PURPLE_STROKE = 0xA05CFF;

    @Override
    public String getModId() {
        return MOD_ID;
    }

    @Override
    public void initialize(IClientAPI clientApi) {
        api = clientApi;
        LOG.info("[phone] 旅行地图插件已挂上");
        refresh();
    }

    public static void refresh() {
        redraw();
    }

    /** 撤离点表变了（EvacPointsPacket 推过来）时重画，话机和撤离点一起重建 */
    public static void refreshEvac() {
        redraw();
    }

    /**
     * 只重画辐射圈（每秒被 {@link RadiationHud} 按变化率调一次）。
     * 不 removeAll，避免把话机、撤离点一起抹掉再画。
     */
    public static void refreshRad() {
        IClientAPI a = api;
        if (a == null) {
            return;
        }
        try {
            if (radOverlay != null) {
                a.remove(radOverlay);
                radOverlay = null;
            }
            if (radMarker != null) {
                a.remove(radMarker);
                radMarker = null;
            }
            drawRadZone(a);
        } catch (Throwable t) {
            LOG.warn("[phone] 旅行地图画辐射圈失败：{}", t.toString());
        }
    }

    /**
     * 辐射圈：36 边形近似一个圆。
     *
     * <p>0.6.10 修：原来只画 phase 1/2/3，静默期（phase 0）什么都不画，玩家刚部署下来
     * 在地图上根本看不到辐射源在哪。现在静默期也画一个紫色 R50 的圈，并在圆心挂一枚
     * ☢ 图标（"辐射源"），扩散/全图阶段才换成橙红色大圈。
     */
    private static void drawRadZone(IClientAPI a) throws Exception {
        float r = RadiationHud.zoneRadius();
        int phase = RadiationHud.zonePhase();
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        if (!mc.level.dimension().location().getPath().equals("radiation_zone")) {
            return;
        }
        // phase 3 是消退期，圈已经不存在；phase 0 是静默期，要照出来
        if (phase < 0 || phase == 3) {
            return;
        }
        if (r < 1.0F) {
            r = 50.0F;
        }
        boolean idle = phase == 0;
        float cx = RadiationHud.zoneX();
        float cz = RadiationHud.zoneZ();
        int y = 64;
        List<BlockPos> pts = new ArrayList<>();
        for (int i = 0; i < RAD_SEGMENTS; i++) {
            double ang = i * Math.PI * 2.0D / RAD_SEGMENTS;
            pts.add(new BlockPos((int) Math.round(cx + Math.cos(ang) * r), y,
                    (int) Math.round(cz + Math.sin(ang) * r)));
        }
        ShapeProperties shape = new ShapeProperties()
                .setStrokeColor(idle ? RAD_PURPLE_STROKE : RAD_STROKE)
                .setStrokeOpacity(0.95f)
                .setStrokeWidth(idle ? 2.0f : 3.0f)
                .setFillColor(idle ? RAD_PURPLE_FILL : RAD_FILL)
                .setFillOpacity(idle ? 0.22f : (phase == 2 ? 0.42f : 0.28f));
        PolygonOverlay poly = new PolygonOverlay(MOD_ID, mc.level.dimension(), shape,
                new MapPolygon(pts));
        poly.setTitle(idle ? "辐射源" : "辐射区");
        poly.setLabel(idle ? "辐射源 R" + (int) r : "辐射区 R" + (int) r);
        poly.setDisplayOrder(900);
        poly.setMinZoom(0).setMaxZoom(Integer.MAX_VALUE);
        poly.setActiveUIs(Context.UI.Fullscreen, Context.UI.Minimap);
        poly.setActiveMapTypes(Context.MapType.Day, Context.MapType.Night, Context.MapType.Topo,
                Context.MapType.Biome, Context.MapType.Underground);
        a.show(poly);
        radOverlay = poly;

        // 圆心图标：地图缩到最远也有一枚 ☢ 钉在源头上，不至于只剩一小块紫色
        BlockPos center = new BlockPos((int) Math.round(cx), y, (int) Math.round(cz));
        MarkerOverlay marker = new MarkerOverlay(MOD_ID, center, radIcon());
        marker.setDimension(mc.level.dimension());
        marker.setTitle(idle ? "辐射源" : "辐射区中心");
        marker.setLabel((int) r > 60 ? "辐射区中心" : "辐射源");
        marker.setDisplayOrder(905);
        marker.setMinZoom(0).setMaxZoom(Integer.MAX_VALUE);
        marker.setActiveUIs(Context.UI.Fullscreen, Context.UI.Minimap);
        marker.setActiveMapTypes(Context.MapType.Day, Context.MapType.Night, Context.MapType.Topo,
                Context.MapType.Biome, Context.MapType.Underground);
        a.show(marker);
        radMarker = marker;
        long nowMs = System.currentTimeMillis();
        if (nowMs - lastRadLogMs > 5000L) {
            lastRadLogMs = nowMs;
            LOG.info("[rad] 地图圈已画 phase={} 半径={} 中心=({}, {}) 圆心图标已挂", phase, (int) r, (int) cx, (int) cz);
        }
    }

    private static MapImage radIcon() {
        if (radMapIcon == null) {
            radMapIcon = new MapImage(new ResourceLocation(MOD_ID, RAD_ICON_PATH), ICON_SIZE, ICON_SIZE)
                    .setDisplayWidth(RAD_ICON_DISPLAY).setDisplayHeight(RAD_ICON_DISPLAY).centerAnchors().setBlur(false);
            LOG.info("[rad] 辐射源图标已就绪（{}）", RAD_ICON_PATH);
        }
        return radMapIcon;
    }

    private static void redraw() {
        IClientAPI a = api;
        if (a == null) {
            return;
        }
        try {
            purgeOldWaypoints(a);
            a.removeAll(MOD_ID, DisplayType.Marker);
            a.removeAll(MOD_ID, DisplayType.Polygon);
            radOverlay = null;
            drawPhones(a);
            drawEvac(a);
            drawRadZone(a);
        } catch (Throwable t) {
            LOG.warn("[phone] 旅行地图画标记失败：{}", t.toString());
        }
    }

    private static void drawPhones(IClientAPI a) throws Exception {
        List<BlockPos> spots = PhoneWaypointClient.spots();
        if (spots.isEmpty()) {
            return;
        }
        ResourceKey<Level> dim = dimOf(PhoneWaypointClient.dimension());
        lastDim = dim;

        int index = 1;
        for (BlockPos pos : spots) {
            a.show(buildMarker(dim, pos, index));
            a.show(buildPlaza(dim, pos, index));
            index++;
        }
        LOG.info("[phone] 话机标记已刷新 {} 台（维度 {}）", spots.size(), PhoneWaypointClient.dimension());
    }

    /** 地图上的撤离点：绿色普通人人都画，黄色紧急点只画服务端发给我的那几个 */
    private static void drawEvac(IClientAPI a) throws Exception {
        List<int[]> pts = EvacPointClient.points();
        if (pts.isEmpty()) {
            return;
        }
        ResourceKey<Level> dim = dimOf(EvacPointClient.dimension());
        for (int[] p : pts) {
            BlockPos pos = new BlockPos(p[1], p[2], p[3]);
            boolean urgent = p[0] == 1;
            a.show(buildEvacMarker(dim, pos, urgent));
            a.show(buildEvacPlaza(dim, pos, urgent));
        }
        LOG.info("[evac] 撤离点图标已刷新 {} 个（维度 {}）", pts.size(), EvacPointClient.dimension());
    }

    private static ResourceKey<Level> dimOf(String id) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null && mc.level.dimension().location().toString().equals(id)) {
            return mc.level.dimension();
        }
        return ResourceKey.create(Registries.DIMENSION, new ResourceLocation(id));
    }

    private static ResourceKey<Level> liveDim() {
        return dimOf(PhoneWaypointClient.dimension());
    }

    private static MarkerOverlay buildEvacMarker(ResourceKey<Level> dim, BlockPos pos, boolean urgent) {
        MarkerOverlay marker = new MarkerOverlay(MOD_ID, pos, evacIcon(urgent));
        marker.setDimension(dim);
        marker.setTitle(urgent ? "紧急撤离" : "撤离点");
        JiuweiMapLabels.apply(marker, urgent ? "紧急" : "撤离",
                (urgent ? "紧急撤离 " : "普通撤离 ") + pos.getX() + "," + pos.getZ());
        marker.setDisplayOrder(960);
        marker.setMinZoom(0).setMaxZoom(Integer.MAX_VALUE);
        marker.setActiveUIs(Context.UI.Fullscreen, Context.UI.Minimap);
        marker.setActiveMapTypes(Context.MapType.Day, Context.MapType.Night, Context.MapType.Topo,
                Context.MapType.Biome, Context.MapType.Underground);
        return marker;
    }

    /** 地面上一块半透明色块：地图缩远时图标再大也可能被地形纹理吃掉，色块更醒目 */
    private static PolygonOverlay buildEvacPlaza(ResourceKey<Level> dim, BlockPos pos, boolean urgent) {
        int color = urgent ? EVAC_YELLOW : EVAC_GREEN;
        ShapeProperties shape = new ShapeProperties()
                .setStrokeColor(color).setStrokeOpacity(0.95f).setStrokeWidth(2.0f)
                .setFillColor(color).setFillOpacity(0.22f);
        double half = EVAC_PLAZA_HALF;
        int y = pos.getY();
        MapPolygon area = new MapPolygon(
                new BlockPos((int) Math.floor(pos.getX() - half), y, (int) Math.floor(pos.getZ() - half)),
                new BlockPos((int) Math.floor(pos.getX() + half), y, (int) Math.floor(pos.getZ() - half)),
                new BlockPos((int) Math.floor(pos.getX() + half), y, (int) Math.floor(pos.getZ() + half)),
                new BlockPos((int) Math.floor(pos.getX() - half), y, (int) Math.floor(pos.getZ() + half)));
        PolygonOverlay plaza = new PolygonOverlay(MOD_ID, dim, shape, area);
        plaza.setTitle(urgent ? "紧急撤离" : "撤离点");
        JiuweiMapLabels.apply(plaza, urgent ? "紧急" : "撤离", urgent ? "紧急撤离" : "撤离点");
        plaza.setDisplayOrder(961);
        plaza.setMinZoom(0).setMaxZoom(Integer.MAX_VALUE);
        plaza.setActiveUIs(Context.UI.Fullscreen, Context.UI.Minimap);
        plaza.setActiveMapTypes(Context.MapType.Day, Context.MapType.Night, Context.MapType.Topo,
                Context.MapType.Biome, Context.MapType.Underground);
        return plaza;
    }

    private static MapImage evacIcon(boolean urgent) {
        if (urgent) {
            if (evacUrgentIcon == null) {
                evacUrgentIcon = new MapImage(new ResourceLocation(MOD_ID, EVAC_URGENT_ICON_PATH),
                        ICON_SIZE, ICON_SIZE)
                        .setDisplayWidth(EVAC_DISPLAY).setDisplayHeight(EVAC_DISPLAY).centerAnchors().setBlur(false);
                LOG.info("[evac] 紧急撤离图标已就绪（{}）", EVAC_URGENT_ICON_PATH);
            }
            return evacUrgentIcon;
        }
        if (evacIcon == null) {
            evacIcon = new MapImage(new ResourceLocation(MOD_ID, EVAC_ICON_PATH),
                    ICON_SIZE, ICON_SIZE)
                    .setDisplayWidth(EVAC_DISPLAY).setDisplayHeight(EVAC_DISPLAY).centerAnchors().setBlur(false);
            LOG.info("[evac] 撤离点图标已就绪（{}）", EVAC_ICON_PATH);
        }
        return evacIcon;
    }

    private static MarkerOverlay buildMarker(ResourceKey<Level> dim, BlockPos pos, int index) {
        MarkerOverlay marker = new MarkerOverlay(MOD_ID, pos, icon());
        marker.setDimension(dim);
        marker.setTitle("话机");
        JiuweiMapLabels.apply(marker, "话机", "话机 " + index + "（" + pos.getX() + "," + pos.getZ() + "）");
        marker.setDisplayOrder(950);
        marker.setMinZoom(0).setMaxZoom(Integer.MAX_VALUE);
        marker.setActiveUIs(Context.UI.Fullscreen, Context.UI.Minimap);
        marker.setActiveMapTypes(Context.MapType.Day, Context.MapType.Night, Context.MapType.Topo,
                Context.MapType.Biome, Context.MapType.Underground);
        return marker;
    }

    /** 地面上的绿框 + 手机图标贴图，保证任何缩放级别下都有一块能看见的绿色标记 */
    private static PolygonOverlay buildPlaza(ResourceKey<Level> dim, BlockPos pos, int index) {
        ShapeProperties shape = new ShapeProperties()
                .setStrokeColor(GREEN).setStrokeOpacity(0.95f).setStrokeWidth(1.5f)
                .setFillColor(GREEN).setFillOpacity(0.18f)
                .setImage(iconImage())
                .setTextureScaleX(1.0).setTextureScaleY(1.0);
        double half = PLAZA_SIZE;
        int y = pos.getY();
        MapPolygon area = new MapPolygon(
                new BlockPos((int) Math.floor(pos.getX() - half), y, (int) Math.floor(pos.getZ() - half)),
                new BlockPos((int) Math.floor(pos.getX() + half), y, (int) Math.floor(pos.getZ() - half)),
                new BlockPos((int) Math.floor(pos.getX() + half), y, (int) Math.floor(pos.getZ() + half)),
                new BlockPos((int) Math.floor(pos.getX() - half), y, (int) Math.floor(pos.getZ() + half)));
        PolygonOverlay plaza = new PolygonOverlay(MOD_ID, dim, shape, area);
        plaza.setTitle("话机");
        JiuweiMapLabels.apply(plaza, "话机", "话机 " + index);
        plaza.setDisplayOrder(950);
        plaza.setMinZoom(0).setMaxZoom(Integer.MAX_VALUE);
        plaza.setActiveUIs(Context.UI.Fullscreen, Context.UI.Minimap);
        plaza.setActiveMapTypes(Context.MapType.Day, Context.MapType.Night, Context.MapType.Topo,
                Context.MapType.Biome, Context.MapType.Underground);
        return plaza;
    }

    /** 0.4.46 首测版曾把话机塞进玩家路点列表，按名字把残留清掉（不管是哪个 modId 挂上去的） */
    private static void purgeOldWaypoints(IClientAPI a) {
        try {
            for (Waypoint wp : a.getAllWaypoints()) {
                String name = wp.getName();
                if (name != null && name.startsWith("话机")) {
                    a.removeWaypoint(wp.getModId(), wp);
                }
            }
            a.removeAllWaypoints(MOD_ID);
        } catch (Throwable ignored) {
        }
    }

    private static com.mojang.blaze3d.platform.NativeImage iconImage() {
        if (phoneImage == null) {
            try {
                try (var in = Minecraft.getInstance().getResourceManager()
                        .open(new ResourceLocation(MOD_ID, ICON_PATH))) {
                    phoneImage = com.mojang.blaze3d.platform.NativeImage.read(in);
                }
                LOG.info("[phone] 话机图标位图已加载");
            } catch (Throwable t) {
                LOG.warn("[phone] 话机图标位图加载失败：{}", t.toString());
            }
        }
        return phoneImage;
    }

    private static MapImage icon() {
        if (phoneIcon == null) {
            phoneIcon = new MapImage(new ResourceLocation(MOD_ID, ICON_PATH), ICON_SIZE, ICON_SIZE)
                    .setDisplayWidth(ICON_SIZE).setDisplayHeight(ICON_SIZE).centerAnchors().setBlur(false);
            LOG.info("[phone] 话机地图图标已就绪（{}）", ICON_PATH);
        }
        return phoneIcon;
    }

    /** 自测探针：只在设置了 JIUWEI_PHONEPROBE 时被调用，正式游玩不产生日志 */
    public static void probe() {
        IClientAPI a = api;
        if (a == null) {
            return;
        }
        try {
            int stored = countStored(a);
            Minecraft mc = Minecraft.getInstance();
            LOG.info("[phone] 探针：登记条目={} 世界维度={} 标记维度同一实例={}", stored,
                    mc.level == null ? "无" : mc.level.dimension(),
                    mc.level != null && mc.level.dimension() == lastDim);
        } catch (Throwable t) {
            LOG.info("[phone] 探针失败 {}", t.toString());
        }
    }

    private static int countStored(IClientAPI a) {
        try {
            java.lang.reflect.Field f = a.getClass().getDeclaredField("plugins");
            f.setAccessible(true);
            Object plugins = f.get(a);
            Object wrapper = ((java.util.Map<?, ?>) plugins).get(MOD_ID);
            if (wrapper == null) {
                return -1;
            }
            java.lang.reflect.Field regF = wrapper.getClass().getDeclaredField("overlayRegistry");
            regF.setAccessible(true);
            Object reg = regF.get(wrapper);
            java.lang.reflect.Field entriesF = reg.getClass().getDeclaredField("entriesByKey");
            entriesF.setAccessible(true);
            return ((java.util.Map<?, ?>) entriesF.get(reg)).size();
        } catch (Throwable t) {
            return -2;
        }
    }
}
