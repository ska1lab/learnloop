package cn.learnloop.system.course.domain.knowledge;

import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 查询课程知识点目录树参数（GET /api/web/courses/{courseId}/knowledge-points）。
 */
@Data
public class KnowledgeTreeQueryBO {

    @Size(max = 100, message = "搜索关键词不能超过 100 个字符")
    private String keyword;

    /** 是否包含已停用知识点，默认 false */
    private Boolean includeArchived = Boolean.FALSE;
}
