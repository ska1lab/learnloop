package cn.learnloop.system.ai.material.domain.bo;

import cn.learnloop.common.pojo.PageParam;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * Mobile H5 学生资料列表/搜索查询参数（GET /api/mobile/courses/{courseId}/materials）。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class MobileMaterialPageQueryBO extends PageParam {

    @Size(max = 100, message = "搜索关键词不能超过 100 个字符")
    private String keyword;

    private String category;

    private Long knowledgePointId;
}
