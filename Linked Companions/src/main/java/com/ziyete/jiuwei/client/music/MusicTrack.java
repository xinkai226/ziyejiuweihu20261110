package com.ziyete.jiuwei.client.music;

/**
 * 一条可播放的音轨。uri 既可以是 http(s) 地址，也可以是本地文件绝对路径。
 */
public class MusicTrack {

    public enum Kind { LOCAL, RADIO, NETEASE }

    public final String title;
    public final String artist;
    public final String uri;
    public final Kind kind;
    /** 已知时长（毫秒）；直播流或未知时为 -1 */
    public final long durationMs;
    /** 直播流：不显示进度条 */
    public final boolean live;
    /** 电台码率，仅展示用 */
    public final String quality;

    public MusicTrack(String title, String artist, String uri, Kind kind, long durationMs, boolean live, String quality) {
        this.title = title == null ? "未知曲目" : title;
        this.artist = artist == null ? "" : artist;
        this.uri = uri;
        this.kind = kind;
        this.durationMs = durationMs;
        this.live = live;
        this.quality = quality == null ? "" : quality;
    }

    public static MusicTrack local(String title, String path, long durationMs) {
        return new MusicTrack(title, "本地", path, Kind.LOCAL, durationMs, false, "");
    }

    public static MusicTrack radio(String name, String url, String bitrate, String codec) {
        String q = (bitrate == null ? "" : bitrate) + (codec == null ? "" : " " + codec);
        return new MusicTrack(name, "电台", url, Kind.RADIO, -1, true, q.trim());
    }

    public static MusicTrack netease(String title, String artist, String url, long durationMs) {
        return new MusicTrack(title, artist, url, Kind.NETEASE, durationMs, false, "");
    }

    public boolean isStream() {
        return uri != null && (uri.startsWith("http://") || uri.startsWith("https://"));
    }

    @Override
    public String toString() {
        return title + (artist.isEmpty() ? "" : " - " + artist);
    }
}
