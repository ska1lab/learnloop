package cn.learnloop.system.course.domain.knowledge;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Mobile H5 知识点引用摘要（仅返回同课 ACTIVE 节点必要展示字段）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class MobileKnowledgePointRefVO {

    private String id;

    private String name;

    private String fullPath;
}
