package com.ziyete.jiuwei.client.compat;

/**
 * 兼容模组补齐界面里的一行数据。
 * <p>
 * 字段全部来自 {@code assets/jiuwei/compat/catalog.json}（内置在 jar 里，不联网取清单），
 * 只有 {@code installedVersion} / {@code status} 是运行时算出来的。
 */
public class CompatEntry {

    /** 分区：必要模组 / 主要玩法模组 / 推荐玩法 */
    public enum Section {
        REQUIRED("必要模组", "必需依赖，已随本模组一起打包"),
        MAIN("主要玩法模组", "不装只少功能，不影响能不能进游戏"),
        RECOMMEND("推荐玩法", "纯加内容，随便选");

        public final String label;
        public final String note;

        Section(String label, String note) {
            this.label = label;
            this.note = note;
        }

        public static Section of(String raw) {
            if (raw == null) {
                return RECOMMEND;
            }
            switch (raw.toLowerCase()) {
                case "required":
                    return REQUIRED;
                case "main":
                    return MAIN;
                default:
                    return RECOMMEND;
            }
        }
    }

    /** 一行相对于"最新版"处在什么状态 */
    public enum Status {
        /** 没装 */
        NOT_INSTALLED,
        /** 装了，但比清单里的最新版旧 */
        OUTDATED,
        /** 装的已经是最新 */
        UP_TO_DATE,
        /** 清单里没有可比的最新版本（官网取不到 / 冇版本号） */
        LATEST_UNKNOWN
    }

    // ---- JSON 字段（Gson 直接映射，不要改成 private）----
    public String id;
    public String section;
    public String cn;
    public String en;
    public String desc;
    public String modId;
    public String icon;
    /** 随本模组 jar 内嵌的版本（只有 geckolib 有）；有值就表示"不勾也能跑" */
    public String bundled;
    public String latestVersion;
    public String fileName;
    public String url;
    /**
     * 备用下载地址（同一个官方文件的另一条路径），分号分隔。
     * <p>主地址失败时自动换下一个，这是"换源重试"，比同地址死磕有效。
     * <p>例如 Modrinth 的 {@code https://modrinth.com/mod/<slug>/version/<id>/download}
     * 会 302 到 CDN；CurseForge 的 {@code edge.forgecdn.net} 可换 {@code media.forgecdn.net}。
     */
    public String alt;
    /** 空串 = 官方源没给校验值，下载时退化为"核对文件大小" */
    public String sha1;
    /** 官方文件字节数；0 = 未知 */
    public long size;
    /** 官方项目页（取不到直链时点这个跳浏览器） */
    public String page;
    /** 勾选时要不要弹风险提示（会改到已装的模组才需要） */
    public boolean risk;
    public String note;
    /**
     * true = 这一项的版本号跟上一代项目<b>不是同一套</b>（作者重写换项目了）。
     * <p>这时不能按数字比大小：装着的旧版 1.1.1 会显得比新版 1.0.2 还新，
     * 玩家就永远看不到"可以换成新版"。所以这类项只要版本号不同就判"可更换"。
     * 例：不是我的狗（1.1.1 因版权下架 → 重写版 1.0.2）。
     */
    public boolean replaced;

    // ---- 运行时状态（transient，Gson 不碰）----
    /** 已装版本；null = 没装 */
    public transient String installedVersion;
    /** 状态 */
    public transient Status status = Status.LATEST_UNKNOWN;
    /** 已勾选 */
    public transient boolean checked;
    /** 下载进度：0~1，<0 表示还没开始 */
    public transient float progress = -1f;
    /** 单行错误信息（下载失败时填） */
    public transient String error;

    public Section section() {
        return Section.of(section);
    }

    /** 能不能下载（有直链且有文件名） */
    public boolean downloadable() {
        return url != null && !url.isBlank() && fileName != null && !fileName.isBlank();
    }

    /** 有没有官网页（取不到直链时点这个跳浏览器） */
    public boolean hasPage() {
        return page != null && !page.isBlank();
    }

    /** 下载时依次尝试的地址：主地址在前，备用地址在后 */
    public java.util.List<String> urls() {
        java.util.List<String> list = new java.util.ArrayList<>(3);
        if (url != null && !url.isBlank()) {
            list.add(url.trim());
        }
        if (alt != null && !alt.isBlank()) {
            for (String s : alt.split(";")) {
                String t = s.trim();
                if (!t.isEmpty() && !list.contains(t)) {
                    list.add(t);
                }
            }
        }
        return list;
    }

    /** 能不能勾：要有得下、且不是"已是最新" */
    public boolean selectable() {
        return downloadable() && status != Status.UP_TO_DATE;
    }

    /** 中文名兜底 */
    public String displayName() {
        return cn == null ? (id == null ? "?" : id) : cn;
    }
}
