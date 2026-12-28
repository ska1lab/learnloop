package cn.learnloop.system.ai.indexing.domain.entity;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 向量空间切换后的单资料版本重建目标 {@code rag_course_rebuild_target}。
 */
@Data
public class RagCourseRebuildTarget {

    private Long id;
    private Long courseId;
    private Long spaceId;
    private Long materialId;
    private Long versionId;
    private String state;
    private String failureCode;
    private String failureReason;
    private LocalDateTime excludedAt;
    private Long excludedBy;
    private String creator;
    private LocalDateTime createTime;
    private String updater;
    private LocalDateTime updateTime;
}
