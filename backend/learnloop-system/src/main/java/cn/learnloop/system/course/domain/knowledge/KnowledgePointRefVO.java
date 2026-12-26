package cn.learnloop.system.course.domain.knowledge;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 知识点精简引用视图（用于前置知识点、后继依赖及完整路径展示）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class KnowledgePointRefVO {

    private String id;

    private String name;

    private String fullPath;

    /** ACTIVE / ARCHIVED */
    private String status;
}
