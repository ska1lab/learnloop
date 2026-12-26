package cn.learnloop.system.course.domain.knowledge;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 知识点 Excel 确认导入结果视图。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class KnowledgePointImportResultVO {

    private String operationId;

    private int totalRows;

    private int createdChapterCount;

    private int createdPointCount;

    private int skippedCount;

    private int failedCount;
}
