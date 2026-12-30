package com.ziyete.jiuwei.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 冰刃（旋转武器 bbmodel）的三角面数据：单贴图、单骨骼，动画由渲染层自转 */
public final class BladeModelData {

    public static final ResourceLocation TEX = new ResourceLocation("jiuwei", "frostwolf/blade/textures/tex0.png");

    public static final class Model {
        public float[] tris = new float[0];
        public int texW = 1024;
        public int texH = 1024;
    }

    private static Model MODEL;
    private static boolean FAILED;

    public static Model get() {
        if (MODEL != null || FAILED) {
            return MODEL;
        }
        try {
            MODEL = load();
        } catch (Throwable t) {
            FAILED = true;
            FrostwolfModelData.LOG.error("[霜风狼] 冰刃模型加载失败", t);
        }
        return MODEL;
    }

    private static Model load() throws Exception {
        Model m = new Model();
        ResourceLocation rl = new ResourceLocation("jiuwei", "frostwolf/blade/model.json");
        Resource r = Minecraft.getInstance().getResourceManager().getResource(rl).orElseThrow();
        JsonObject root;
        try (InputStreamReader rdr = new InputStreamReader(r.open(), StandardCharsets.UTF_8)) {
            root = JsonParser.parseReader(rdr).getAsJsonObject();
        }
        JsonArray size = root.getAsJsonArray("texture_size");
        if (size != null && size.size() > 0) {
            JsonArray a = size.get(0).getAsJsonArray();
            m.texW = a.get(0).getAsInt();
            m.texH = a.get(1).getAsInt();
        }
        List<Float> flat = new ArrayList<>();
        for (JsonElement be : root.getAsJsonArray("bones")) {
            JsonObject b = be.getAsJsonObject();
            for (JsonElement te : b.getAsJsonArray("tris")) {
                JsonArray t = te.getAsJsonArray();
                for (int i = 1; i < t.size(); i++) {
                    flat.add(t.get(i).getAsFloat());
                }
            }
        }
        m.tris = new float[flat.size()];
        for (int i = 0; i < m.tris.length; i++) {
            m.tris[i] = flat.get(i);
        }
        FrostwolfModelData.LOG.info("[霜风狼] 冰刃模型载入：{} 三角", m.tris.length / 15);
        return m;
    }

    private BladeModelData() {}
}
