package cn.learnloop.system.course.domain.knowledge;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 课程知识点目录树响应视图（GET /api/web/courses/{courseId}/knowledge-points）。
 */
@Data
public class KnowledgeTreeVO {

    private String courseId;

    private String courseStatus;

    private boolean writable;

    private int totalCount;

    private int chapterCount;

    private int pointCount;

    private int archivedCount;

    private int matchedCount;

    private List<KnowledgeTreeNodeVO> nodes = new ArrayList<>();
}
