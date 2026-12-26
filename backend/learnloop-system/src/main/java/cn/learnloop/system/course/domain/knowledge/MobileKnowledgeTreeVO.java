package cn.learnloop.system.course.domain.knowledge;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * Mobile H5 学生端知识点目录树响应视图。
 */
@Data
public class MobileKnowledgeTreeVO {

    private String courseId;

    private String courseStatus;

    private boolean readOnly;

    private int chapterCount;

    private int pointCount;

    private int matchedCount;

    private List<MobileKnowledgeTreeNodeVO> nodes = new ArrayList<>();
}
