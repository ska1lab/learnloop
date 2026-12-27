package cn.learnloop.system.course.domain.analytics;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 教师端可选快照批次列表；按序号倒序返回本课全部批次。
 */
@Data
public class CourseAnalyticsSnapshotListVO {

    private String courseId;

    /** ARCHIVED 且存在快照时为最新批次；ONGOING 默认 LIVE 时为空 */
    private String defaultSnapshotId;

    private List<Item> items = new ArrayList<>();

    @Data
    public static class Item {

        private String id;

        private int sequenceNo;

        /** ARCHIVE / UPGRADE_BASELINE */
        private String source;

        private String archivedAt;

        private String capturedAt;

        /** 最小操作者标识（用户 ID 字符串）；升级基线为空 */
        private String actorUserId;

        private String metricVersion;

        private boolean defaultSnapshot;
    }
}
