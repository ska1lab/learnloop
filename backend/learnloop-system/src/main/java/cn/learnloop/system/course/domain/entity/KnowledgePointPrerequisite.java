package cn.learnloop.system.course.domain.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 同课程知识点前置关系表 {@code knowledge_point_prerequisite}。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@TableName("knowledge_point_prerequisite")
public class KnowledgePointPrerequisite {

    private Long courseId;

    private Long pointId;

    private Long prerequisiteId;
}
