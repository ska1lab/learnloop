package cn.learnloop.system.course.domain.task;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Mobile 学生端任务详情中的关联知识点引用（仅同课 ACTIVE 未删除知识点）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class MobileTaskKnowledgeRefVO {

    private String id;

    private String name;

    private String fullPath;
}
