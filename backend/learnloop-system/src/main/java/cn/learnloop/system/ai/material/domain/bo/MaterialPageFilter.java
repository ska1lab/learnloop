package cn.learnloop.system.ai.material.domain.bo;

import lombok.Data;

/**
 * 资料列表 SQL 过滤条件（服务层构造，非请求体）。
 */
@Data
public class MaterialPageFilter {

    /** ALL / PROCESSING / FAILED / TRASH / STUDENT */
    private String scope;

    private Long courseId;

    /** 已转义、小写的 ILIKE 模式；null 表示不过滤。 */
    private String keywordPattern;

    private String category;

    private Long knowledgePointId;

    private String visibility;

    private String indexStatus;
}
