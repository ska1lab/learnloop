package cn.learnloop.system.course.domain.analytics;

import lombok.Data;

/**
 * 学情响应的数据来源与统计口径元数据。
 * <p>{@code source} 取 {@code LIVE}、{@code ARCHIVE} 或 {@code UPGRADE_BASELINE}；
 * 快照读取时 {@code asOf} 为快照采集时点（归档批次与归档时点相同，升级补建取实际采集时点），
 * {@code archivedAt/capturedAt/sequenceNo} 用于界面如实标注来源。</p>
 */
@Data
public class AnalyticsMetaVO {

    public static final String SOURCE_LIVE = "LIVE";
    public static final String SOURCE_ARCHIVE = "ARCHIVE";
    public static final String SOURCE_UPGRADE_BASELINE = "UPGRADE_BASELINE";

    private String source;

    private String asOf;

    private String metricVersion;

    private String snapshotId;

    /** 归档时点（UTC ISO-8601）；升级基线可为空或来自课程已有归档时间 */
    private String archivedAt;

    /** 快照实际采集时点（UTC ISO-8601）；LIVE 为空 */
    private String capturedAt;

    /** 同课程内快照批次序号；LIVE 为空 */
    private Integer sequenceNo;

    public static AnalyticsMetaVO live(String asOf, String metricVersion) {
        AnalyticsMetaVO meta = new AnalyticsMetaVO();
        meta.setSource(SOURCE_LIVE);
        meta.setAsOf(asOf);
        meta.setMetricVersion(metricVersion);
        return meta;
    }

    public static AnalyticsMetaVO snapshot(String source,
                                           String asOf,
                                           String metricVersion,
                                           String snapshotId,
                                           String archivedAt,
                                           String capturedAt,
                                           Integer sequenceNo) {
        AnalyticsMetaVO meta = new AnalyticsMetaVO();
        meta.setSource(source);
        meta.setAsOf(asOf);
        meta.setMetricVersion(metricVersion);
        meta.setSnapshotId(snapshotId);
        meta.setArchivedAt(archivedAt);
        meta.setCapturedAt(capturedAt);
        meta.setSequenceNo(sequenceNo);
        return meta;
    }
}
