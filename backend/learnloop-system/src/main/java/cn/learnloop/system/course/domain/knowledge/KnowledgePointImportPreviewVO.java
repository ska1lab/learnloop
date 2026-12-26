package cn.learnloop.system.course.domain.knowledge;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * 知识点 Excel 导入预览响应视图（不写库）。
 */
@Data
public class KnowledgePointImportPreviewVO {

    private String courseId;

    private int totalRows;

    private int newChapterCount;

    private int newPointCount;

    private int skipCount;

    private int errorCount;

    private boolean canCommit;

    private String previewVersion;

    private String catalogVersion;

    private List<RowIssue> errors = new ArrayList<>();

    private List<SkippedRow> skippedRows = new ArrayList<>();

    private List<PreviewNode> previewTree = new ArrayList<>();

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RowIssue {
        private int rowNumber;
        private String field;
        private String reasonCode;
        private String message;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SkippedRow {
        private int rowNumber;
        private String fullPath;
        private String reasonCode;
        private String message;
    }

    @Data
    public static class PreviewNode {
        private String nodeType;
        private String name;
        private String fullPath;
        private int depth;
        /** EXISTING / CREATE / SKIP */
        private String action;
        private String existingId;
        private String existingStatus;
        private String difficulty;
        private Integer estimatedMinutes;
        @JsonProperty("isKeyPoint")
        private boolean isKeyPoint;
        private List<PreviewNode> children = new ArrayList<>();
    }
}
