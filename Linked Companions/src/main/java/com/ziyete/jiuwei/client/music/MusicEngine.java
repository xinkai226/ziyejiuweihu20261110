package com.ziyete.jiuwei.client.music;

import com.ziyete.jiuwei.client.music.MusicTrack.Kind;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Control;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.FloatControl;
import javax.sound.sampled.SourceDataLine;
import java.io.BufferedInputStream;
import java.io.FileInputStream;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 独立于游戏音频系统的播放器：自带线程、自带音量、走系统默认输出设备。
 * 所有解码/网络操作都在这个线程里，绝不碰渲染线程。
 */
public class MusicEngine {

    private static final MusicEngine INSTANCE = new MusicEngine();

    public static MusicEngine get() { return INSTANCE; }

    private final List<MusicTrack> queue = new CopyOnWriteArrayList<>();
    private volatile int index = -1;
    private volatile MusicTrack current;
    private volatile boolean playing;
    private volatile boolean paused;
    private volatile boolean stopRequested;
    private volatile String error;
    /** 一次性提示（例如「已自动跳过 2 个失效电台」），8 秒后自动消失 */
    private volatile String notice;
    private volatile long noticeAt;
    /** 连续跳台计数：电台 404 / 连不上时自动换台，连续 3 次就停，避免无尽扫台 */
    private volatile int skipStreak;
    private volatile long positionMs;
    private volatile long durationMs = -1;

    private Thread worker;
    private volatile SourceDataLine line;
    private volatile int volume = 60;

    private HttpClient http;

    private MusicEngine() {
        volume = MusicConfig.get().volume;
    }

    private synchronized HttpClient http() {
        if (http == null) {
            http = HttpClient.newBuilder()
                    .version(HttpClient.Version.HTTP_1_1)
                    .connectTimeout(Duration.ofSeconds(10))
                    .followRedirects(HttpClient.Redirect.NORMAL)
                    .build();
        }
        return http;
    }

    // ---------------------------------------------------------------- queue

    public void setQueue(List<MusicTrack> tracks, int startIndex) {
        queue.clear();
        if (tracks != null) queue.addAll(tracks);
        index = Math.max(-1, Math.min(startIndex, queue.size() - 1));
        skipStreak = 0;
        notice = null;
    }

    public List<MusicTrack> queue() { return new ArrayList<>(queue); }

    public int index() { return index; }

    public MusicTrack current() { return current; }

    public boolean isPlaying() { return playing && current != null; }

    public boolean isPaused() { return paused; }

    public String error() { return error; }

    public String notice() {
        String n = notice;
        if (n == null) return null;
        if (System.currentTimeMillis() - noticeAt > 8000L) {
            notice = null;
            return null;
        }
        return n;
    }

    public void clearNotice() {
        notice = null;
    }

    public long positionMs() { return positionMs; }

    public long durationMs() { return durationMs; }

    public int volume() { return volume; }

    public synchronized void playIndex(int i) {
        if (i < 0 || i >= queue.size()) return;
        index = i;
        skipStreak = 0;
        play(queue.get(i));
    }

    /** 自动跳过失效电台用：不重置 skipStreak，避免死循环扫台 */
    private void autoSkipNext() {
        if (queue.isEmpty()) return;
        index = (index + 1) % queue.size();
        play(queue.get(index));
    }

    public void playNext() {
        if (queue.isEmpty()) return;
        playIndex((index + 1) % queue.size());
    }

    public void playPrev() {
        if (queue.isEmpty()) return;
        playIndex(index <= 0 ? queue.size() - 1 : index - 1);
    }

    public synchronized void play(MusicTrack t) {
        if (t == null) return;
        stopInternal();
        current = t;
        paused = false;
        playing = true;
        error = null;
        positionMs = 0;
        durationMs = t.durationMs;
        stopRequested = false;

        worker = new Thread(() -> runPlay(t), "jiuwei-music");
        worker.setDaemon(true);
        worker.start();
    }

    public synchronized void togglePause() {
        SourceDataLine l = line;
        if (l == null) {
            // 没有打开的回放线（已停止 / 正等流）：清掉暂停态，别让播放线程卡在 waitWhilePaused
            paused = false;
            return;
        }
        if (paused) {
            paused = false;
            try { l.start(); } catch (Exception ignored) {}
        } else {
            paused = true;
            try { l.stop(); } catch (Exception ignored) {}
        }
    }

    public synchronized void stop() {
        stopRequested = true;
        paused = false;
        SourceDataLine l = line;
        if (l != null) {
            try { l.flush(); } catch (Exception ignored) {}
            try { l.stop(); } catch (Exception ignored) {}
            try { l.close(); } catch (Exception ignored) {}
        }
        line = null;
        playing = false;
        current = null;
        positionMs = 0;
    }

    private void stopInternal() {
        stopRequested = true;
        paused = false;
        SourceDataLine l = line;
        if (l != null) {
            try { l.close(); } catch (Exception ignored) {}
        }
        line = null;
        Thread w = worker;
        if (w != null && w != Thread.currentThread()) {
            try { w.join(400); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
        }
        worker = null;
    }

    public void setVolume(int v) {
        volume = Math.max(0, Math.min(100, v));
        MusicConfig.get().volume = volume;
        applyVolume();
    }

    private void applyVolume() {
        SourceDataLine l = line;
        if (l == null) return;
        try {
            if (l.isControlSupported(FloatControl.Type.MASTER_GAIN)) {
                FloatControl g = (FloatControl) l.getControl(FloatControl.Type.MASTER_GAIN);
                float min = g.getMinimum(), max = g.getMaximum();
                float db = volume <= 0 ? min : (float) (min + (max - min) * (volume / 100.0) * 0.85);
                g.setValue(Math.max(min, Math.min(max, db)));
            } else if (l.isControlSupported(FloatControl.Type.VOLUME)) {
                FloatControl g = (FloatControl) l.getControl(FloatControl.Type.VOLUME);
                g.setValue(Math.max(0f, Math.min(1f, volume / 100f)));
            }
        } catch (Exception ignored) {
        }
    }

    // ---------------------------------------------------------------- worker

    /**
     * 暂停时把播放线程停在这里：不再继续读流、也不往 line 里写，恢复后接着写手里这一块。
     *
     * <p>以前只靠 line.stop() 静音，播放线程会一直往已经停住的回放线里写，写满后卡在 write 里；
     * 一旦底层驱动在这种状态下抛异常，线程就走到 finally，被当成「自然播完」→ 自动下一首。
     * 现在暂停只由这个循环控制，线程不会死，也就不会跳歌。
     */
    private void waitWhilePaused() {
        while (paused && !stopRequested) {
            try {
                Thread.sleep(15);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private void runPlay(MusicTrack t) {
        AudioInputStream ais = null;
        boolean retried = false;
        boolean permanent = false;
        try {
            ais = openStream(t);
            if (ais == null) {
                error = "打开音频失败";
                playing = false;
                return;
            }
            AudioFormat src = ais.getFormat();
            AudioFormat pcm = new AudioFormat(
                    AudioFormat.Encoding.PCM_SIGNED,
                    src.getSampleRate() > 0 ? src.getSampleRate() : 44100f,
                    16, 2, 4,
                    src.getSampleRate() > 0 ? src.getSampleRate() : 44100f,
                    false);
            AudioInputStream pcmStream;
            if (src.getEncoding().equals(AudioFormat.Encoding.PCM_SIGNED) && src.getSampleSizeInBits() == 16) {
                pcmStream = ais;
                pcm = src;
            } else {
                pcmStream = AudioSystem.getAudioInputStream(pcm, ais);
            }

            long frames = pcmStream.getFrameLength();
            if (frames > 0 && pcm.getFrameRate() > 0) {
                durationMs = (long) (frames * 1000.0 / pcm.getFrameRate());
            }

            DataLine.Info info = new DataLine.Info(SourceDataLine.class, pcm);
            if (!AudioSystem.isLineSupported(info)) {
                error = "声卡不支持该音频格式";
                playing = false;
                return;
            }
            SourceDataLine l = (SourceDataLine) AudioSystem.getLine(info);
            l.open(pcm, 4096);
            line = l;
            applyVolume();
            l.start();

            byte[] buf = new byte[4096];
            long written = 0;
            int frameSize = Math.max(1, pcm.getFrameSize());
            float rate = Math.max(1f, pcm.getFrameRate());
            int n;
            while ((n = pcmStream.read(buf, 0, buf.length)) > 0) {
                if (stopRequested) break;
                waitWhilePaused();
                if (stopRequested) break;
                l.write(buf, 0, n);
                written += n;
                positionMs = (long) (written / (double) frameSize * 1000.0 / rate);
                if (l.available() > l.getBufferSize()) {
                    while (l.available() > l.getBufferSize() * 3 / 4 && !stopRequested) {
                        Thread.sleep(10);
                    }
                }
            }
            if (!stopRequested) {
                l.drain();
            }
            try { l.stop(); } catch (Exception ignored) {}
            try { l.close(); } catch (Exception ignored) {}
            line = null;
        } catch (Exception e) {
            // 暂停 / 主动切歌时关线、丢数据会顺带抛出各种异常，这些不是"播放失败"，别记账
            if (!paused && !stopRequested) {
                error = e.getClass().getSimpleName() + ": " + e.getMessage();
                permanent = e instanceof StreamProbe.BadStream && ((StreamProbe.BadStream) e).permanent;
                // 探测判定"这个台根本不是能播的流" → 记黑名单，下次列表里不再出现
                if (permanent && t != null && t.isStream()) {
                    RadioBlacklist.markBad(t.uri);
                }
            }
        } finally {
            try { if (ais != null) ais.close(); } catch (Exception ignored) {}
            if (paused && !stopRequested) {
                // 暂停期间线程收尾：按「已停止」处理，绝不自动下一首
                playing = false;
                paused = false;
                if (error == null) {
                    notice = "暂停时音频线程已退出，已停止播放";
                    noticeAt = System.currentTimeMillis();
                }
            } else if (!stopRequested && current == t) {
                // current != t 说明已经切到别的歌/被 stop 了，这条线程只负责收尾，不许动状态
                playing = false;
                if (error == null) {
                    // 自然播完 → 自动下一首
                    skipStreak = 0;
                    if (queue.size() > 1) {
                        playNext();
                    }
                } else if (t.isStream() && !permanent && !retried) {
                    // 第一次多半是连接慢 / 网络抖动：同一个台再试一次，别立刻判死
                    retried = true;
                    notice = "连接中断，正在重试：" + t.title;
                    noticeAt = System.currentTimeMillis();
                    play(t);
                } else if (t.isStream() && skipStreak < 3 && queue.size() > 1) {
                    // 电台 404 / 连不上：这个台已经挂了，自动换下一个，别让玩家在死台上干等
                    skipStreak++;
                    notice = "已自动跳过 " + skipStreak + " 个失效电台";
                    noticeAt = System.currentTimeMillis();
                    autoSkipNext();
                }
            }
        }
    }

    private InputStream bodyOf(String url) throws Exception {
        return bodyOf(url, 20);
    }

    private InputStream bodyOf(String url, int timeoutSec) throws Exception {
        try {
            return bodyOfOnce(url, timeoutSec);
        } catch (Exception e) {
            // 部分电台/网易 CDN 的 TLS 在客户端握不上手，退回明文再试一次
            if (url.startsWith("https://")) {
                try {
                    return bodyOfOnce("http://" + url.substring(8), timeoutSec);
                } catch (Exception ignored) {
                }
            }
            throw e;
        }
    }

    private InputStream bodyOfOnce(String url, int timeoutSec) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(timeoutSec))
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                .header("Referer", "https://music.163.com/")
                .GET().build();
        HttpResponse<InputStream> resp = http().send(req, HttpResponse.BodyHandlers.ofInputStream());
        if (resp.statusCode() / 100 != 2) {
            throw new IllegalIOException("HTTP " + resp.statusCode());
        }
        return resp.body();
    }

    private AudioInputStream openStream(MusicTrack t) throws Exception {
        String uri = t.uri;
        if (uri == null) return null;

        if (uri.startsWith(NeteaseWeb.SCHEME)) {
            long id = NeteaseWeb.idOf(uri);
            String real = NeteaseWeb.resolveStream(id);
            if (real == null) {
                error = "该歌曲无可用直链（VIP 或版权受限）";
                return null;
            }
            InputStream in = bodyOf(real);
            return AudioSystem.getAudioInputStream(new BufferedInputStream(in, 1 << 16));
        }

        if (t.isStream()) {
            // qtfm / qingting 换到 HW 加速域再播（旧缓存里还是慢域地址，这里兜一层）
            String hw = HlsAacStream.qtfmHw(uri);
            String real = hw != null ? hw : uri;
            // m3u8 走自己的 HLS 客户端（TS 解复用 + AAC 解码 → PCM），
            // 其余 MP3 走 jlayer 自解（Java Sound 的 mp3spi 在长连接流上只有 0.05~0.1 倍实时）
            if (HlsAacStream.isHls(real, 8)) {
                return HlsAacStream.open(real, 10);
            }
            return Mp3StreamPlayer.open(real, 12);
        }

        return AudioSystem.getAudioInputStream(new BufferedInputStream(new FileInputStream(uri), 1 << 16));
    }

    public static class IllegalIOException extends java.io.IOException {
        public IllegalIOException(String m) { super(m); }
    }

    /** 给 UI 用的一行状态文字 */
    public String statusLine() {
        if (current == null) return "未播放";
        return current + (paused ? " · 已暂停" : playing ? " · 播放中" : " · 已停止");
    }

    static Control.Type[] unusedControlTypes() {
        return new Control.Type[0];
    }
}
