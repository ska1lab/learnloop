package cn.learnloop.system.course.domain.analytics;

import lombok.Data;

/**
 * 学情响应的数据来源与统计口径元数据。
 * <p>M2.4 T10 仅产生 LIVE；ARCHIVE/UPGRADE_BASELINE 与 snapshotId 由 T11 接入快照后填充。</p>
 */
@Data
public class AnalyticsMetaVO {

    public static final String SOURCE_LIVE = "LIVE";

    private String source;

    private String asOf;

    private String metricVersion;

    private String snapshotId;

    public static AnalyticsMetaVO live(String asOf, String metricVersion) {
        AnalyticsMetaVO meta = new AnalyticsMetaVO();
        meta.setSource(SOURCE_LIVE);
        meta.setAsOf(asOf);
        meta.setMetricVersion(metricVersion);
        meta.setSnapshotId(null);
        return meta;
    }
}
