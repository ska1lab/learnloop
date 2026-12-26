package cn.learnloop.system.course.domain.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 任务与知识点关联表 {@code course_task_knowledge_point}。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@TableName("course_task_knowledge_point")
public class CourseTaskKnowledgePoint {

    private Long courseId;

    private Long taskId;

    private Long pointId;
}
