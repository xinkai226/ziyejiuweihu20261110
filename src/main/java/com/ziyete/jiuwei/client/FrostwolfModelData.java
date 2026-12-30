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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 霜风狼模型数据：直接读 bbmodel 抠出来的三角面 + 关键帧。
 * 不走 GeckoLib，因为 GeckoLib 4.8.6 只解析 poly_mesh、不烘焙不渲染。
 */
public final class FrostwolfModelData {
    public static final String NS = "jiuwei";
    public static final ResourceLocation[] TEXTURES = new ResourceLocation[]{
            rl("frostwolf/textures/tex0.png"),
            rl("frostwolf/textures/tex1.png"),
            rl("frostwolf/textures/tex2.png"),
            rl("frostwolf/textures/tex3.png"),
            rl("frostwolf/textures/tex4.png"),
    };

    private static ResourceLocation rl(String p) {
        return new ResourceLocation(NS, p);
    }

    public static final class Bone {
        public String name;
        public String parentName;
        public int parent = -1;
        public float px, py, pz;
        public float rx, ry, rz;
        /** [贴图索引] -> 扁平三角数组，每个三角 3 顶点 × (x,y,z,u,v) = 15 个 float */
        public float[][] tris = new float[TEXTURES.length][];
    }

    public static final class Chan {
        /** 每个关键帧：[time, x, y, z] */
        public float[][] keys;
    }

    public static final class Anim {
        public String name;
        public float length;
        public boolean loop;
        public final Map<String, Chan> rotation = new HashMap<>();
        public final Map<String, Chan> position = new HashMap<>();
        public final Map<String, Chan> scale = new HashMap<>();
    }

    public static final class Model {
        public Bone[] bones = new Bone[0];
        public Map<String, Integer> index = new HashMap<>();
        public final Map<String, Anim> anims = new LinkedHashMap<>();
        public int[][] texSize = new int[TEXTURES.length][];
    }

    private static Model MODEL;
    private static boolean FAILED;

    public static final org.slf4j.Logger LOG =
            org.slf4j.LoggerFactory.getLogger("jiuwei-frostwolf");

    public static Model get() {
        if (MODEL != null || FAILED) {
            return MODEL;
        }
        try {
            MODEL = load();
        } catch (Throwable t) {
            FAILED = true;
            com.ziyete.jiuwei.client.FrostwolfModelData.LOG.error("[霜风狼] 模型加载失败", t);
        }
        return MODEL;
    }

    private static JsonObject readJson(ResourceLocation rl) throws Exception {
        Resource r = Minecraft.getInstance().getResourceManager().getResource(rl).orElseThrow();
        try (InputStreamReader rdr = new InputStreamReader(r.open(), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(rdr).getAsJsonObject();
        }
    }

    private static float f(JsonElement e) {
        return e == null || e.isJsonNull() ? 0F : e.getAsFloat();
    }

    private static Model load() throws Exception {
        Model m = new Model();
        JsonObject root = readJson(rl("frostwolf/model.json"));

        JsonArray ts = root.getAsJsonArray("texture_size");
        for (int i = 0; i < TEXTURES.length && i < ts.size(); i++) {
            JsonArray a = ts.get(i).getAsJsonArray();
            m.texSize[i] = new int[]{a.get(0).getAsInt(), a.get(1).getAsInt()};
        }

        JsonArray bones = root.getAsJsonArray("bones");
        List<Bone> list = new ArrayList<>();
        for (JsonElement be : bones) {
            JsonObject b = be.getAsJsonObject();
            Bone bone = new Bone();
            bone.name = b.get("name").getAsString();
            bone.parentName = b.has("parent") && !b.get("parent").isJsonNull() ? b.get("parent").getAsString() : null;
            JsonArray pv = b.getAsJsonArray("pivot");
            bone.px = f(pv.get(0));
            bone.py = f(pv.get(1));
            bone.pz = f(pv.get(2));
            JsonArray rr = b.getAsJsonArray("rotation");
            bone.rx = f(rr.get(0));
            bone.ry = f(rr.get(1));
            bone.rz = f(rr.get(2));

            JsonArray tris = b.getAsJsonArray("tris");
            List<float[]> tmp = new ArrayList<>();
            int[] counts = new int[TEXTURES.length];
            List<List<Float>> buckets = new ArrayList<>();
            for (int i = 0; i < TEXTURES.length; i++) {
                buckets.add(new ArrayList<>());
            }
            for (JsonElement te : tris) {
                JsonArray t = te.getAsJsonArray();
                int tex = t.get(0).getAsInt();
                if (tex < 0 || tex >= TEXTURES.length) {
                    tex = 0;
                }
                List<Float> bucket = buckets.get(tex);
                counts[tex]++;
                for (int i = 1; i < t.size(); i++) {
                    bucket.add(t.get(i).getAsFloat());
                }
            }
            for (int i = 0; i < TEXTURES.length; i++) {
                List<Float> bucket = buckets.get(i);
                float[] arr = new float[bucket.size()];
                for (int k = 0; k < arr.length; k++) {
                    arr[k] = bucket.get(k);
                }
                bone.tris[i] = arr;
            }
            list.add(bone);
        }
        m.bones = list.toArray(new Bone[0]);
        for (int i = 0; i < m.bones.length; i++) {
            m.index.put(m.bones[i].name, i);
        }
        for (int i = 0; i < m.bones.length; i++) {
            Bone b = m.bones[i];
            Integer pi = b.parentName == null ? null : m.index.get(b.parentName);
            b.parent = pi == null ? -1 : pi;
        }

        JsonObject anims = readJson(rl("frostwolf/animations.json")).getAsJsonObject("animations");
        for (Map.Entry<String, JsonElement> e : anims.entrySet()) {
            JsonObject a = e.getValue().getAsJsonObject();
            Anim an = new Anim();
            an.name = e.getKey();
            an.length = f(a.get("length"));
            an.loop = a.has("loop") && a.get("loop").getAsBoolean();
            JsonObject bn = a.getAsJsonObject("bones");
            if (bn != null) {
                for (Map.Entry<String, JsonElement> be2 : bn.entrySet()) {
                    JsonObject ch = be2.getValue().getAsJsonObject();
                    String boneName = be2.getKey();
                    putChan(an, boneName, ch, "rotation", an.rotation);
                    putChan(an, boneName, ch, "position", an.position);
                    putChan(an, boneName, ch, "scale", an.scale);
                }
            }
            m.anims.put(an.name, an);
        }
        LOG.info("[霜风狼] 模型载入：{} 骨头 / {} 动画", m.bones.length, m.anims.size());
        return m;
    }

    private static void putChan(Anim an, String boneName, JsonObject ch, String name, Map<String, Chan> target) {
        JsonElement el = ch.get(name);
        if (el == null || !el.isJsonArray()) {
            return;
        }
        JsonArray arr = el.getAsJsonArray();
        float[][] keys = new float[arr.size()][];
        for (int i = 0; i < arr.size(); i++) {
            JsonArray k = arr.get(i).getAsJsonArray();
            float[] key = new float[4];
            for (int j = 0; j < 4 && j < k.size(); j++) {
                key[j] = k.get(j).getAsFloat();
            }
            keys[i] = key;
        }
        Chan c = new Chan();
        c.keys = keys;
        target.put(boneName, c);
    }

    /** 采样：线性插值，越界按首尾（循环则回卷） */
    public static void sample(Chan c, float t, float[] out) {
        float[][] k = c.keys;
        if (k == null || k.length == 0) {
            return;
        }
        if (k.length == 1 || t <= k[0][0]) {
            out[0] = k[0][1];
            out[1] = k[0][2];
            out[2] = k[0][3];
            return;
        }
        float last = k[k.length - 1][0];
        if (t >= last) {
            float[] e = k[k.length - 1];
            out[0] = e[1];
            out[1] = e[2];
            out[2] = e[3];
            return;
        }
        for (int i = 0; i < k.length - 1; i++) {
            float t0 = k[i][0];
            float t1 = k[i + 1][0];
            if (t >= t0 && t <= t1) {
                float d = t1 - t0;
                float w = d <= 1.0E-4F ? 0F : (t - t0) / d;
                out[0] = k[i][1] + (k[i + 1][1] - k[i][1]) * w;
                out[1] = k[i][2] + (k[i + 1][2] - k[i][2]) * w;
                out[2] = k[i][3] + (k[i + 1][3] - k[i][3]) * w;
                return;
            }
        }
        float[] e = k[k.length - 1];
        out[0] = e[1];
        out[1] = e[2];
        out[2] = e[3];
    }
}
