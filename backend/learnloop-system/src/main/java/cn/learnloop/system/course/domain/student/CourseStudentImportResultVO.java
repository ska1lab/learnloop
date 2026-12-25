package cn.learnloop.system.course.domain.student;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 学生批量导入结果（total == successCount + skippedCount + failedCount；rows 仅含非成功行）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CourseStudentImportResultVO {

    private int total;

    private int successCount;

    private int skippedCount;

    private int failedCount;

    private List<RowResult> rows;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RowResult {
        private int rowNumber;
        private String username;
        /** SKIPPED / FAILED */
        private String status;
        private String reasonCode;
        private String message;
    }
}
