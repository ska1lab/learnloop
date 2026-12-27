package cn.learnloop.system.ai.material.domain.vo;

import lombok.Data;

/**
 * 资料关联知识点联表查询行。
 */
@Data
public class MaterialKnowledgePointRow {

    private Long id;
    private String name;
    private String nodeType;
    private String status;
}
