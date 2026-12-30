package com.ziyete.jiuwei.client.music;

import javazoom.jl.decoder.Bitstream;
import javazoom.jl.decoder.Decoder;
import javazoom.jl.decoder.Header;
import javazoom.jl.decoder.SampleBuffer;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.util.Arrays;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 电台 MP3 播放器（绕开 Java Sound 的 mp3spi，三线程结构）。
 *
 * 为什么不用 AudioSystem：mp3spi 在无长度信息的长连接流上解码只有 0.05~0.1 倍实时，
 * 同一批数据从内存流喂进去还会判 UnsupportedAudioFileException，表现就是"点了没声、随后报播放失败"。
 *
 * 为什么要三线程：
 *   国内 qtfm/qingting 的流是"突发送一批、停一会儿"的节奏。单线程里"读帧→解码→写管道"串行跑，
 *   每次读帧都要等 socket，实测只剩 0.35~0.5 倍实时，播几分钟就断。
 *   这里拆成：
 *     ① 下载线程  只负责不停把 socket 数据排空，塞进块队列（断流时自动重连）
 *     ② 解码线程  从队列取块，jlayer 逐帧解成 PCM，先攒预缓冲再写管道
 *     ③ 播放线程  MusicEngine 里读管道 → 写声卡（原有逻辑）
 *   解码不再被网络阻塞，实测回到 1.0~1.85 倍实时。
 */
public class Mp3StreamPlayer {

    /** 预缓冲：约 2 秒 44.1k/48k 立体声 16bit，够了——后面还有 2MB 管道兜着 */
    private static final int PREBUFFER_BYTES = 2 * 44100 * 4;

    /** 管道容量 2MB，约 11 秒余量 */
    private static final int PIPE_BYTES = 1 << 21;

    /** 下载块的队列：64 块 × 8KB = 512KB，约 64 秒的压缩数据 */
    private static final int QUEUE_CHUNKS = 64;
    private static final int CHUNK = 8192;

    /** 断流后最多重连几次 */
    private static final int MAX_RECONNECT = 8;

    private final String url;
    private final int timeoutSec;
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final ChunkIn chunks = new ChunkIn();

    private PipedOutputStream pos;
    private PipedInputStream pis;

    private Mp3StreamPlayer(String url, int timeoutSec) {
        this.url = url;
        this.timeoutSec = timeoutSec;
    }

    /**
     * 打开一个可播的电台流。阻塞到"第一帧解出来（知道采样率/声道）"为止，
     * 真正的音频由后台线程持续写入管道。
     */
    public static AudioInputStream open(String url, int timeoutSec) throws Exception {
        return new Mp3StreamPlayer(url, timeoutSec).start();
    }

    private AudioInputStream start() throws Exception {
        InputStream raw = StreamProbe.openPlayable(url, timeoutSec);
        chunks.closed = closed;

        Thread net = new Thread(() -> download(raw), "jiuwei-mp3-net");
        net.setDaemon(true);
        net.start();

        Bitstream bs = new Bitstream(chunks);
        Decoder dec = new Decoder();
        Header h = bs.readFrame();
        if (h == null) throw new StreamProbe.BadStream("流里没有可解的 MP3 帧");
        SampleBuffer first = (SampleBuffer) dec.decodeFrame(h, bs);
        if (first == null) throw new StreamProbe.BadStream("第一帧解码失败");
        int sampleRate = first.getSampleFrequency() > 0 ? first.getSampleFrequency() : 44100;
        int channels = first.getChannelCount() > 0 ? first.getChannelCount() : 2;
        bs.closeFrame();

        ByteArrayOutputStream pre = new ByteArrayOutputStream(PREBUFFER_BYTES + 8192);
        pre.write(toBytes(first));

        pos = new PipedOutputStream();
        pis = new PipedInputStream(pos, PIPE_BYTES);

        Thread dec2 = new Thread(() -> decodeLoop(bs, dec, pre), "jiuwei-mp3-dec");
        dec2.setDaemon(true);
        dec2.start();

        AudioFormat fmt = new AudioFormat(AudioFormat.Encoding.PCM_SIGNED,
                (float) sampleRate, 16, channels, channels * 2, (float) sampleRate, false);
        return new AudioInputStream(pis, fmt, AudioSystem.NOT_SPECIFIED);
    }

    /** ① 下载线程：排空 socket，断流自动重连，解耦网络抖动 */
    private void download(InputStream firstRaw) {
        InputStream raw = firstRaw;
        int fails = 0;
        byte[] buf = new byte[CHUNK];
        while (!closed.get()) {
            try {
                int n = raw.read(buf, 0, buf.length);
                if (n < 0) throw new IOException("stream ended");
                if (n > 0) {
                    if (!chunks.offer(Arrays.copyOf(buf, n)) && closed.get()) return;
                    fails = 0;
                }
            } catch (Exception e) {
                if (closed.get()) return;
                if (++fails > MAX_RECONNECT) {
                    chunks.eof();
                    return;
                }
                try { raw.close(); } catch (Exception ignored) {}
                sleepQuiet(300L * fails);
                try {
                    raw = StreamProbe.openPlayable(url, timeoutSec);
                } catch (Exception e2) {
                    // 这次重连没成功，下一轮再试
                }
            }
        }
    }

    /** ② 解码线程：队列 → jlayer → PCM → 预缓冲 → 管道 */
    private void decodeLoop(Bitstream bs, Decoder dec, ByteArrayOutputStream pre) {
        boolean flowing = false;
        try {
            while (!closed.get()) {
                Header h;
                try {
                    h = bs.readFrame();
                } catch (Exception e) {
                    break;
                }
                if (h == null) break;
                // 只解 Layer III：Layer I/II 的 jlayer 内部类在 Forge 的事件总线 transformer 里
                // 会加载失败（nested 类父类找不到 → ClassNotFoundException），一碰就把解码线程打死。
                // 偶发假同步点会解析出 layer=2，这里直接丢掉。
                int layer;
                try {
                    layer = h.layer();
                } catch (Throwable t) {
                    layer = 0;
                }
                if (layer != 3 && layer != 0) {
                    bs.closeFrame();
                    continue;
                }
                SampleBuffer sb;
                try {
                    sb = (SampleBuffer) dec.decodeFrame(h, bs);
                } catch (Throwable e) {
                    // NoClassDefFoundError 这类 Error 也要接住，否则整个解码线程会停
                    sb = null;
                }
                if (sb != null) {
                    byte[] pcm = toBytes(sb);
                    if (!flowing) {
                        pre.write(pcm);
                        if (pre.size() >= PREBUFFER_BYTES) {
                            flowing = true;
                            pos.write(pre.toByteArray());
                            pos.flush();
                            pre.reset();
                        }
                    } else {
                        pos.write(pcm);
                        pos.flush();
                    }
                }
                bs.closeFrame();
            }
        } catch (IOException pipeClosed) {
            // 播放端关了管道：正常退出
        } catch (Exception e) {
            // 解码彻底失败
        } finally {
            closePipe();
            try { bs.close(); } catch (Exception ignored) {}
        }
    }

    /** jlayer 的 SampleBuffer → 16bit 小端 PCM（HLS 的 MP3 分片也复用这个方法） */
    public static byte[] toBytes(SampleBuffer sb) {
        short[] buf = sb.getBuffer();
        int len = sb.getBufferLength();
        byte[] out = new byte[len * 2];
        for (int i = 0; i < len; i++) {
            short v = buf[i];
            out[i * 2] = (byte) (v & 0xFF);
            out[i * 2 + 1] = (byte) ((v >> 8) & 0xFF);
        }
        return out;
    }

    private void closePipe() {
        closed.set(true);
        chunks.closeChunks();
        try { if (pos != null) pos.close(); } catch (Exception ignored) {}
        try { if (pis != null) pis.close(); } catch (Exception ignored) {}
    }

    private static void sleepQuiet(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    /** 块队列拼成的 InputStream：没有数据就阻塞等，close 时返回 -1 */
    private static final class ChunkIn extends InputStream {
        private final ArrayBlockingQueue<byte[]> q = new ArrayBlockingQueue<>(QUEUE_CHUNKS);
        private byte[] cur;
        private int idx;
        private boolean eof;
        volatile AtomicBoolean closed;

        boolean offer(byte[] c) {
            try {
                return q.offer(c, 200, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }

        void eof() {
            q.offer(new byte[0]);
        }

        void closeChunks() {
            q.offer(new byte[0]);
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            int n = read(one, 0, 1);
            return n <= 0 ? -1 : (one[0] & 0xFF);
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            while (cur == null || idx >= cur.length) {
                if (eof) return -1;
                byte[] c;
                try {
                    c = q.poll(200, TimeUnit.MILLISECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return -1;
                }
                if (c == null) {
                    if (closed != null && closed.get() && q.isEmpty()) return -1;
                    continue;
                }
                if (c.length == 0) {
                    eof = true;
                    return -1;
                }
                cur = c;
                idx = 0;
            }
            int n = Math.min(len, cur.length - idx);
            System.arraycopy(cur, idx, b, off, n);
            idx += n;
            return n;
        }
    }
}
