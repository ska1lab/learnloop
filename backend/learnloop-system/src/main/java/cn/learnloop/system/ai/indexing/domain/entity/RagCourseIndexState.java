package cn.learnloop.system.ai.indexing.domain.entity;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 课程问答索引状态 {@code rag_course_index_state}。
 */
@Data
public class RagCourseIndexState {

    private Long courseId;
    private String state;
    private Long requiredSpaceId;
    private LocalDateTime requiredAt;
    private Long requiredBy;
    private LocalDateTime resumedAt;
    private Integer version;
    private String creator;
    private LocalDateTime createTime;
    private String updater;
    private LocalDateTime updateTime;
}
