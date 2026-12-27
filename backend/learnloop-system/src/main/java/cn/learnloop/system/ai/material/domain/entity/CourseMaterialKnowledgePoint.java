package cn.learnloop.system.ai.material.domain.entity;

import lombok.Data;

/**
 * 资料与同课知识点关联表 {@code course_material_knowledge_point}。
 */
@Data
public class CourseMaterialKnowledgePoint {

    private Long courseId;

    private Long materialId;

    private Long knowledgePointId;
}
