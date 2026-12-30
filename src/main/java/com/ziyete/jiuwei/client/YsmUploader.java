package com.ziyete.jiuwei.client;

import com.ziyete.jiuwei.network.JiuweiNetwork;
import com.ziyete.jiuwei.network.YsmUploadPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 0.6.17：客户端把本地 {@code config/yes_steve_model/custom/<模型ID>} 打包成分块上传给服务端。
 * <p>
 * 本地这份不动（用户要求），服务端另存到 auth 并只给上传者授权。
 */
public final class YsmUploader {

    private static final int CHUNK = 32 * 1024;

    private YsmUploader() {
    }

    public static Path customDir() {
        return FMLPaths.CONFIGDIR.get().resolve("yes_steve_model").resolve("custom");
    }

    /** 打包并上传；返回给玩家看的提示 */
    public static String push(String modelId) {
        Minecraft mc = Minecraft.getInstance();
        Path dir = customDir().resolve(modelId);
        if (!Files.isDirectory(dir)) {
            return "本地没有这个模型：config/yes_steve_model/custom/" + modelId;
        }
        byte[] zip;
        try {
            zip = zipDir(dir);
        } catch (IOException e) {
            return "打包失败：" + e.getMessage();
        }
        if (zip.length == 0) {
            return "模型目录是空的：" + modelId;
        }
        int total = (zip.length + CHUNK - 1) / CHUNK;
        JiuweiNetwork.CHANNEL.sendToServer(YsmUploadPacket.begin(modelId, total));
        for (int i = 0; i < total; i++) {
            int from = i * CHUNK;
            int len = Math.min(CHUNK, zip.length - from);
            byte[] part = new byte[len];
            System.arraycopy(zip, from, part, 0, len);
            JiuweiNetwork.CHANNEL.sendToServer(YsmUploadPacket.data(modelId, i, part));
        }
        JiuweiNetwork.CHANNEL.sendToServer(YsmUploadPacket.end(modelId));
        if (mc.player != null) {
            mc.player.displayClientMessage(Component.literal(
                    "[YSM] 已提交 " + modelId + "（" + (zip.length / 1024) + " KB / " + total + " 块），等服务端回执"),
                    false);
        }
        return null;
    }

    /** 列出本地 custom 里有哪些模型，方便玩家确认 ID */
    public static List<String> localModels() {
        Path dir = customDir();
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> walk = Files.list(dir)) {
            return walk.filter(Files::isDirectory).map(p -> p.getFileName().toString()).sorted().toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    private static byte[] zipDir(Path dir) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(bos);
             Stream<Path> walk = Files.walk(dir)) {
            for (Path p : walk.toList()) {
                if (Files.isDirectory(p)) {
                    continue;
                }
                String name = dir.relativize(p).toString().replace('\\', '/');
                zos.putNextEntry(new ZipEntry(name));
                zos.write(Files.readAllBytes(p));
                zos.closeEntry();
            }
        }
        return bos.toByteArray();
    }
}
