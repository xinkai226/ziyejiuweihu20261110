package com.ziyete.jiuwei.link;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 0.6.17：YSM（Yes Steve Model）模型临时共享。
 * <p>
 * 目的（用户口径）：
 * <ul>
 *   <li>玩家把自己本地 {@code config/yes_steve_model/custom/<模型>} 上传到服务端；</li>
 *   <li>服务端落到 <b>auth</b> 目录（不是 custom），只给上传者本人授权
 *       {@code /ysm auth <player> add <modelId>}，再 {@code /ysm model reload} 分发给所有客户端；</li>
 *   <li>效果：别人看得见他穿这个模型，但未授权 → 别人的选择列表里不显示；</li>
 *   <li>临时性：玩家离线满 60 分钟（真实时间）→ 服务端删目录、撤销授权、重新 reload；</li>
 *   <li>本地那份 {@code custom} 永远不碰（用户明确要求）。</li>
 * </ul>
 * 上传走 {@code /jiuwei ysm push <模型ID>}（客户端打包成分块字节流），服务端在内存里收齐再解压。
 */
public final class YsmShare {

    /** 离线多久后撤掉临时模型（真实时间） */
    public static final long OFFLINE_LIMIT_MS = 60L * 60L * 1000L;
    /** 单个模型包上限（解压前） */
    public static final int MAX_ZIP_BYTES = 128 * 1024 * 1024;
    private static final String DATA_NAME = "jiuwei_ysm_share";
    /** 上传会话（服务端内存，进程重启即丢，未收完的包作废） */
    private static final Map<UUID, Session> SESSIONS = new HashMap<>();
    /** 实际生效的离线时限；正式值是 {@link #OFFLINE_LIMIT_MS}，只有测试探针会临时改小 */
    private static long limitMs = OFFLINE_LIMIT_MS;
    private static int reconcileTick;
    private static int markTick;

    private YsmShare() {
    }

    /** 上传会话 */
    public static final class Session {
        public final String modelId;
        public final int totalChunks;
        public final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        public int received;
        public long startedAt = System.currentTimeMillis();

        Session(String modelId, int totalChunks) {
            this.modelId = modelId;
            this.totalChunks = totalChunks;
        }
    }

    /** 一条共享记录 */
    public static final class Entry {
        public final String modelId;
        public final UUID owner;
        public final String ownerName;
        public long lastSeen;
        public final long uploaded;

        Entry(String modelId, UUID owner, String ownerName, long lastSeen, long uploaded) {
            this.modelId = modelId;
            this.owner = owner;
            this.ownerName = ownerName;
            this.lastSeen = lastSeen;
            this.uploaded = uploaded;
        }
    }

    public static Path root() {
        return FMLPaths.CONFIGDIR.get().resolve("yes_steve_model");
    }

    public static Path authDir(String modelId) {
        return root().resolve("auth").resolve(modelId);
    }

    /** 我们自己登记的标记目录：{@code config/yes_steve_model/jiuwei_share/<模型ID>.txt}
     *  <p>存在的意义：{@link Data} 只在世界存档里，进程被硬杀（或存档没保存）时登记会丢，
     *  但 auth 目录已经落盘 → 变成谁也清不掉的孤儿目录。标记文件把归属写进磁盘，
     *  启动/每秒对账时能恢复登记并继续按离线计时清理。 */
    public static Path markDir() {
        return root().resolve("jiuwei_share");
    }

    private static Path markFile(String modelId) {
        return markDir().resolve(modelId + ".txt");
    }

    private static void writeMark(Entry e) {
        try {
            Files.createDirectories(markDir());
            Files.writeString(markFile(e.modelId),
                    "owner=" + e.owner + "\n"
                            + "ownerName=" + e.ownerName + "\n"
                            + "uploaded=" + e.uploaded + "\n"
                            + "lastSeen=" + e.lastSeen + "\n");
        } catch (IOException ignored) {
        }
    }

    private static void deleteMark(String modelId) {
        try {
            Files.deleteIfExists(markFile(modelId));
        } catch (IOException ignored) {
        }
    }

    // ------------------------------------------------------------------ 开关

    public static boolean allowed(MinecraftServer server) {
        return server == null || data(server).allowUpload();
    }

    public static void setAllowed(MinecraftServer server, boolean on) {
        if (server != null) {
            data(server).setAllowUpload(on);
            com.mojang.logging.LogUtils.getLogger().info("[YSM] 上传闸门：{}", on ? "开" : "关");
        }
    }

    // ------------------------------------------------------------------ 上传

    /** 模型 ID 只允许字母数字下划线短横 */
    public static boolean validId(String id) {
        return id != null && id.length() >= 1 && id.length() <= 64 && id.matches("[A-Za-z0-9_\\-]+");
    }

    /** 第一步：开一个上传会话 */
    public static String begin(ServerPlayer player, String modelId, int totalChunks) {
        if (!validId(modelId)) {
            return "模型 ID 不合法（只能用字母、数字、下划线、短横）：" + modelId;
        }
        MinecraftServer server = player.getServer();
        if (!allowed(server)) {
            return "服务器已关闭 YSM 模型上传（OP 可用 /jiuwei ysm upload on 打开）";
        }
        if (totalChunks <= 0 || totalChunks > 32768) {
            return "分块数异常：" + totalChunks;
        }
        SESSIONS.put(player.getUUID(), new Session(modelId, totalChunks));
        return null;
    }

    /** 第二步：收一块数据；返回 null = 正常，否则是错误文本 */
    public static String chunk(ServerPlayer player, int index, byte[] payload) {
        Session s = SESSIONS.get(player.getUUID());
        if (s == null) {
            return "没有进行中的上传，请重新执行 /jiuwei ysm push";
        }
        if (index != s.received) {
            SESSIONS.remove(player.getUUID());
            return "分块顺序错乱（期望 " + s.received + "，收到 " + index + "），已取消上传";
        }
        if (s.bytes.size() + payload.length > MAX_ZIP_BYTES) {
            SESSIONS.remove(player.getUUID());
            return "模型包太大（上限 " + (MAX_ZIP_BYTES / 1024 / 1024) + " MB），已取消上传";
        }
        s.bytes.write(payload, 0, payload.length);
        s.received++;
        return null;
    }

    /** 第三步：收齐了，解压落盘 + 授权 + 重载 */
    public static String finish(ServerPlayer player) {
        Session s = SESSIONS.get(player.getUUID());
        if (s == null) {
            return "没有进行中的上传";
        }
        SESSIONS.remove(player.getUUID());
        if (s.received != s.totalChunks) {
            return "分块没收全（" + s.received + "/" + s.totalChunks + "），已取消上传";
        }
        MinecraftServer server = player.getServer();
        if (server == null) {
            return "服务端不可用";
        }
        String modelId = s.modelId;
        Path target = authDir(modelId);
        String err = unzip(s.bytes.toByteArray(), target);
        if (err != null) {
            return "解压失败：" + err;
        }
        long now = System.currentTimeMillis();
        data(server).put(new Entry(modelId, player.getUUID(), player.getName().getString(), now, now));
        writeMark(data(server).get(modelId));
        String authMsg = runYsm(server, "ysm auth " + player.getName().getString() + " add " + modelId);
        String reloadMsg = runYsm(server, "ysm model reload");
        com.mojang.logging.LogUtils.getLogger().info(
                "[YSM] {} 上传模型 {}（{} 字节），auth=[{}] reload=[{}]",
                player.getName().getString(), modelId, s.bytes.size(), authMsg, reloadMsg);
        StringBuilder msg = new StringBuilder();
        msg.append("已接管模型 ").append(modelId).append("：服务端 auth 落盘 + reload 完成。");
        msg.append("别人能看到你穿这个模型，但列表里看不到（只授权了你本人）。");
        msg.append("离线满 ").append(OFFLINE_LIMIT_MS / 60000L).append(" 分钟自动撤下。");
        if (authMsg != null && authMsg.toLowerCase().contains("unknown")) {
            msg.append(" ⚠ 服务端似乎没装 YSM（授权命令没认）。");
        }
        return msg.toString();
    }

    /** 零依赖地把 zip 解到目录（每层做路径校验，防 zip slip） */
    private static String unzip(byte[] zip, Path target) {
        try {
            Files.createDirectories(target);
            try (InputStream in = new ByteArrayInputStream(zip);
                 ZipInputStream zis = new ZipInputStream(in)) {
                ZipEntry e;
                long total = 0;
                while ((e = zis.getNextEntry()) != null) {
                    String name = e.getName().replace('\\', '/');
                    if (name.contains("..") || name.startsWith("/")) {
                        deleteDir(target);
                        return "包里有非法路径：" + e.getName();
                    }
                    Path out = target.resolve(name);
                    if (e.isDirectory()) {
                        Files.createDirectories(out);
                        continue;
                    }
                    total += e.getSize() > 0 ? e.getSize() : 0;
                    if (total > MAX_ZIP_BYTES) {
                        deleteDir(target);
                        return "解压后体积超上限";
                    }
                    Files.createDirectories(out.getParent());
                    Files.copy(zis, out, StandardCopyOption.REPLACE_EXISTING);
                }
            }
            // 空目录也要能判出模型 ID
            return null;
        } catch (IOException ex) {
            deleteDir(target);
            return ex.getMessage();
        }
    }

    // ------------------------------------------------------------------ 撤下

    public static void remove(MinecraftServer server, String modelId, String why) {
        if (server == null || modelId == null) {
            return;
        }
        Entry entry = data(server).get(modelId);
        deleteDir(authDir(modelId));
        deleteMark(modelId);
        runYsm(server, "ysm model reload");
        if (entry != null) {
            runYsm(server, "ysm auth " + entry.ownerName + " remove " + modelId);
            data(server).remove(modelId);
        }
        // 告诉在线客户端这个模型下线了（客户端据此提示，或自己清 cache）
        com.ziyete.jiuwei.network.JiuweiNetwork.CHANNEL.send(
                net.minecraftforge.network.PacketDistributor.ALL.noArg(),
                new com.ziyete.jiuwei.network.YsmEvictPacket(modelId));
        com.mojang.logging.LogUtils.getLogger().info("[YSM] 撤下模型 {}（{}）", modelId, why);
    }

    public static List<Entry> list(MinecraftServer server) {
        return server == null ? List.of() : data(server).all();
    }

    // ------------------------------------------------------------------ 定时

    /** 每 20 tick：刷新在线作者的 lastSeen；离线超时就撤下 */
    public static void tickServer(MinecraftServer server) {
        if (server == null) {
            return;
        }
        probe(server);
        if (++reconcileTick % 5 == 0) {
            reconcile(server);
        }
        Data d = data(server);
        List<Entry> all = d.all();
        long now = System.currentTimeMillis();
        List<String> expired = new ArrayList<>();
        for (Entry e : all) {
            ServerPlayer p = server.getPlayerList().getPlayer(e.owner);
            if (p != null) {
                d.touch(e.modelId, now);
            } else if (now - e.lastSeen >= limitMs) {
                expired.add(e.modelId);
            }
        }
        for (String id : expired) {
            remove(server, id, "作者离线超过 " + (limitMs / 60000L) + " 分钟");
        }
        // 每 60 秒把在线条目的 lastSeen 落到标记文件，硬杀后恢复时不会误判成"早就离线"
        if (++markTick % 60 == 0) {
            for (Entry e : d.all()) {
                if (server.getPlayerList().getPlayer(e.owner) != null) {
                    writeMark(e);
                }
            }
        }
    }

    /** 登记表与磁盘对账：标记在、登记丢 → 恢复；登记在、auth 目录没了 → 移除 */
    private static void reconcile(MinecraftServer server) {
        Data d = data(server);
        Path md = markDir();
        if (Files.isDirectory(md)) {
            try (Stream<Path> s = Files.list(md)) {
                for (Path p : s.toList()) {
                    String name = p.getFileName().toString();
                    if (!name.endsWith(".txt")) {
                        continue;
                    }
                    String id = name.substring(0, name.length() - 4);
                    if (d.get(id) != null || !Files.isDirectory(authDir(id))) {
                        continue;
                    }
                    String owner = "";
                    String ownerName = "";
                    long uploaded = 0L;
                    long seen = 0L;
                    for (String line : Files.readAllLines(p)) {
                        int eq = line.indexOf('=');
                        if (eq < 0) {
                            continue;
                        }
                        String k = line.substring(0, eq).trim();
                        String v = line.substring(eq + 1).trim();
                        if ("owner".equals(k)) {
                            owner = v;
                        } else if ("ownerName".equals(k)) {
                            ownerName = v;
                        } else if ("uploaded".equals(k)) {
                            uploaded = Long.parseLong(v);
                        } else if ("lastSeen".equals(k)) {
                            seen = Long.parseLong(v);
                        }
                    }
                    if (owner.isEmpty() || seen <= 0L) {
                        continue;
                    }
                    Entry e = new Entry(id, UUID.fromString(owner), ownerName, seen, uploaded);
                    d.put(e);
                    com.mojang.logging.LogUtils.getLogger().info(
                            "[YSM] 从标记文件恢复登记：{}（作者 {}）", id, ownerName);
                }
            } catch (Exception ignored) {
            }
        }
        for (Entry e : d.all()) {
            if (!Files.isDirectory(authDir(e.modelId))) {
                d.remove(e.modelId);
                deleteMark(e.modelId);
                com.mojang.logging.LogUtils.getLogger().info(
                        "[YSM] auth 目录已不在，清掉登记：{}", e.modelId);
            }
        }
    }

    /** 玩家退出：把他的 lastSeen 冻结在这里（tick 会继续算） */
    public static void onLogout(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        Data d = data(server);
        for (Entry e : d.all()) {
            if (e.owner.equals(player.getUUID())) {
                d.touch(e.modelId, System.currentTimeMillis());
            }
        }
    }

    // ------------------------------------------------------------------ 内部

    /** 调试探针：游戏目录放 {@code jiuwei_ysm_cmd.txt}，内容 list / remove <模型ID> / reload，执行一次即删 */
    private static void probe(MinecraftServer server) {
        try {
            Path p = FMLPaths.GAMEDIR.get().resolve("jiuwei_ysm_cmd.txt");
            if (!Files.isRegularFile(p)) {
                return;
            }
            String cmd = Files.readString(p).trim();
            Files.deleteIfExists(p);
            if (cmd.isEmpty()) {
                return;
            }
            if (cmd.startsWith("remove ")) {
                remove(server, cmd.substring("remove ".length()).trim(), "探针");
            } else if (cmd.startsWith("raw ")) {
                com.mojang.logging.LogUtils.getLogger().info("[YSM探针] raw=[{}]",
                        runYsm(server, cmd.substring("raw ".length()).trim()));
            } else if (cmd.startsWith("limit ")) {
                try {
                    long minutes = Long.parseLong(cmd.substring("limit ".length()).trim());
                    limitMs = Math.max(1L, minutes) * 60000L;
                    com.mojang.logging.LogUtils.getLogger().info("[YSM探针] 离线时限临时改成 {} 分钟", minutes);
                } catch (NumberFormatException ignored) {
                }
            } else if (cmd.equals("reload")) {
                runYsm(server, "ysm model reload");
            }
            List<Entry> all = list(server);
            com.mojang.logging.LogUtils.getLogger().info(
                    "[YSM探针] cmd={} 条目={} allow={}", cmd, all.size(), allowed(server));
            for (Entry e : all) {
                com.mojang.logging.LogUtils.getLogger().info(
                        "[YSM探针] 条目 {} owner={} 最后在线={} auth目录={}",
                        e.modelId, e.ownerName, e.lastSeen, Files.isDirectory(authDir(e.modelId)));
            }
        } catch (Exception ignored) {
        }
    }

    /** 执行一条 YSM 指令，返回（尽量）反馈文本；失败不抛 */
    private static String runYsm(MinecraftServer server, String command) {
        try {
            var src = server.createCommandSourceStack();
            int result = server.getCommands().performPrefixedCommand(src, command);
            return "ok(" + result + ")";
        } catch (Throwable t) {
            return t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
        }
    }

    private static void deleteDir(Path dir) {
        if (dir == null || !Files.exists(dir)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                }
            });
        } catch (IOException ignored) {
        }
    }

    private static Data data(MinecraftServer server) {
        ServerLevel overworld = server.overworld();
        return overworld.getDataStorage().computeIfAbsent(Data::load, Data::new, DATA_NAME);
    }

    /** 世界存档：共享模型登记 + 上传闸门 */
    public static class Data extends SavedData {

        private boolean allowUpload = true;
        private final Map<String, Entry> entries = new HashMap<>();

        public static Data load(CompoundTag tag) {
            Data d = new Data();
            d.allowUpload = !tag.contains("allow") || tag.getBoolean("allow");
            ListTag list = tag.getList("models", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag one = list.getCompound(i);
                try {
                    d.entries.put(one.getString("id"), new Entry(
                            one.getString("id"),
                            UUID.fromString(one.getString("owner")),
                            one.getString("name"),
                            one.getLong("seen"),
                            one.getLong("up")));
                } catch (IllegalArgumentException ignored) {
                }
            }
            return d;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            tag.putBoolean("allow", allowUpload);
            ListTag list = new ListTag();
            for (Entry e : entries.values()) {
                CompoundTag one = new CompoundTag();
                one.putString("id", e.modelId);
                one.putString("owner", e.owner.toString());
                one.putString("name", e.ownerName);
                one.putLong("seen", e.lastSeen);
                one.putLong("up", e.uploaded);
                list.add(one);
            }
            tag.put("models", list);
            return tag;
        }

        public boolean allowUpload() {
            return allowUpload;
        }

        public void setAllowUpload(boolean on) {
            this.allowUpload = on;
            setDirty();
        }

        public Entry get(String modelId) {
            return entries.get(modelId);
        }

        public void put(Entry e) {
            entries.put(e.modelId, e);
            setDirty();
        }

        public void remove(String modelId) {
            if (entries.remove(modelId) != null) {
                setDirty();
            }
        }

        public void touch(String modelId, long when) {
            Entry e = entries.get(modelId);
            if (e != null && when - e.lastSeen > 1000L) {
                e.lastSeen = when;
                setDirty();
            }
        }

        public List<Entry> all() {
            return new ArrayList<>(entries.values());
        }
    }
}
