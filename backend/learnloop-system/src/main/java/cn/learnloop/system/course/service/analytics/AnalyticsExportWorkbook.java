package cn.learnloop.system.course.service.analytics;

import cn.learnloop.system.course.domain.analytics.AnalyticsDataset;
import cn.learnloop.system.course.domain.analytics.AnalyticsDeadlineVO;
import cn.learnloop.system.course.domain.analytics.AnalyticsMetaVO;
import cn.learnloop.system.course.domain.analytics.AnalyticsPairRow;
import cn.learnloop.system.course.domain.analytics.AnalyticsRatioVO;
import cn.learnloop.system.course.domain.analytics.AnalyticsSnapshotSummary;
import cn.learnloop.system.course.domain.analytics.AnalyticsStatusDistributionVO;
import cn.learnloop.system.course.domain.analytics.AnalyticsStudentRow;
import cn.learnloop.system.course.domain.analytics.AnalyticsTaskRow;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsKnowledgeListVO;
import cn.learnloop.system.course.domain.enums.CourseTaskRequirement;
import org.dhatim.fastexcel.Workbook;
import org.dhatim.fastexcel.Worksheet;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * M2.4 T11（Issue #81）P1 受控导出工作簿生成器（纯类，仅消费同一 {@link AnalyticsDataset}）。
 * <p>固定四张工作表与顺序；所有输入文本中和后按字符串单元格写入并设 {@code @} 格式，
 * 计数/百分比按数值写入（分母为 0 的百分比留空）；不生成公式、超链接、外部链接或宏。</p>
 */
public final class AnalyticsExportWorkbook {

    public static final String SHEET_OVERVIEW = "课程概览";
    public static final String SHEET_STUDENTS = "学生学习进度";
    public static final String SHEET_TASKS = "教学任务分析";
    public static final String SHEET_KNOWLEDGE = "知识点分析";

    private static final List<String> OVERVIEW_HEADERS = List.of("项目", "内容");
    private static final List<String> STUDENT_HEADERS = List.of("学号", "姓名", "班级", "应完成数", "已完成数", "逾期数");
    private static final List<String> TASK_HEADERS = List.of(
            "任务名称", "类型", "要求", "发布时间", "截止时间", "必做完成率(%)", "到期人次",
            "按时完成率(%)", "逾期完成率(%)", "逾期未完成率(%)", "到期完成率(%)", "选做参与率(%)");
    private static final List<String> KNOWLEDGE_HEADERS = List.of(
            "知识点完整路径", "节点类型", "状态", "关联必做任务数", "关联选做任务数", "涉及学生数", "任务完成率(%)");

    private static final String SCOPE_NOTE =
            "仅统计统计时点下当前有效学生与已发布未撤回任务；比率分母为 0 时留空，不伪造比例。";

    private AnalyticsExportWorkbook() {
    }

    public record GeneratedWorkbook(byte[] bytes,
                                    int overviewRowCount,
                                    int studentRowCount,
                                    int taskRowCount,
                                    int knowledgeRowCount) {
    }

    public static GeneratedWorkbook generate(Long courseId, AnalyticsDataset dataset) throws IOException {
        if (dataset == null) {
            throw new IllegalArgumentException("导出数据集不能为空");
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int[] counts = new int[4];
        try (Workbook book = new Workbook(out, "LearnLoop", "1.0")) {
            counts[0] = writeOverview(book.newWorksheet(SHEET_OVERVIEW), courseId, dataset);
            counts[1] = writeStudents(book.newWorksheet(SHEET_STUDENTS), dataset);
            counts[2] = writeTasks(book.newWorksheet(SHEET_TASKS), dataset);
            counts[3] = writeKnowledge(book.newWorksheet(SHEET_KNOWLEDGE), dataset);
        }
        return new GeneratedWorkbook(out.toByteArray(), counts[0], counts[1], counts[2], counts[3]);
    }

    public static String sourceLabel(String source) {
        if (AnalyticsMetaVO.SOURCE_LIVE.equals(source)) {
            return "实时数据（LIVE）";
        }
        if (AnalyticsMetaVO.SOURCE_ARCHIVE.equals(source)) {
            return "归档快照（ARCHIVE）";
        }
        if (AnalyticsMetaVO.SOURCE_UPGRADE_BASELINE.equals(source)) {
            return "升级时补建基线（UPGRADE_BASELINE）";
        }
        return source == null ? "" : source;
    }

    private static int writeOverview(Worksheet sheet, Long courseId, AnalyticsDataset dataset) {
        header(sheet, OVERVIEW_HEADERS);
        AnalyticsMetaVO meta = dataset.meta();
        AnalyticsSnapshotSummary summary = dataset.getSummary() == null
                ? new AnalyticsSnapshotSummary() : dataset.getSummary();
        AnalyticsDeadlineVO deadlines = summary.getDeadlines();
        AnalyticsStatusDistributionVO status = summary.getStatusDistribution() == null
                ? new AnalyticsStatusDistributionVO() : summary.getStatusDistribution();
        AnalyticsRatioVO required = summary.getRequiredCompletion();

        int row = 1;
        row = overviewText(sheet, row, "课程ID", courseId == null ? null : String.valueOf(courseId));
        row = overviewText(sheet, row, "课程名称", summary.getCourseName());
        row = overviewText(sheet, row, "教学班", summary.getClassName());
        row = overviewText(sheet, row, "数据来源", sourceLabel(meta.getSource()));
        row = overviewText(sheet, row, "统计时点(UTC)", meta.getAsOf());
        row = overviewText(sheet, row, "快照ID", meta.getSnapshotId());
        row = overviewNumber(sheet, row, "批次序号", meta.getSequenceNo());
        row = overviewText(sheet, row, "归档时间(UTC)", meta.getArchivedAt());
        row = overviewText(sheet, row, "采集时间(UTC)", meta.getCapturedAt());
        row = overviewText(sheet, row, "指标版本", meta.getMetricVersion());
        row = overviewNumber(sheet, row, "有效学生数", summary.getActiveStudentCount());
        row = overviewNumber(sheet, row, "已发布任务数", summary.getPublishedTaskCount());
        row = overviewNumber(sheet, row, "必做任务数", summary.getRequiredTaskCount());
        row = overviewNumber(sheet, row, "选做任务数", summary.getOptionalTaskCount());
        row = overviewPercent(sheet, row, "必做完成率(%)", required);
        row = overviewNumber(sheet, row, "必做已完成人次", required == null ? 0L : required.getNumerator());
        row = overviewNumber(sheet, row, "必做应完成人次", required == null ? 0L : required.getDenominator());
        row = overviewNumber(sheet, row, "到期必做人次", deadlines == null ? 0L : deadlines.getDenominator());
        row = overviewPercent(sheet, row, "到期按时完成率(%)", deadlines == null ? null : deadlines.getOnTime());
        row = overviewPercent(sheet, row, "到期逾期完成率(%)", deadlines == null ? null : deadlines.getOverdueCompleted());
        row = overviewPercent(sheet, row, "到期逾期未完成率(%)",
                deadlines == null ? null : deadlines.getOverdueIncomplete());
        row = overviewPercent(sheet, row, "到期完成率(%)", deadlines == null ? null : deadlines.getDueCompleted());
        row = overviewNumber(sheet, row, "逾期学生数", deadlines == null ? 0L : deadlines.getOverdueStudentCount());
        row = overviewNumber(sheet, row, "状态-未到期未完成人次", status.getPendingIncomplete());
        row = overviewNumber(sheet, row, "状态-按时完成人次", status.getOnTimeCompleted());
        row = overviewNumber(sheet, row, "状态-逾期完成人次", status.getOverdueCompleted());
        row = overviewNumber(sheet, row, "状态-逾期未完成人次", status.getOverdueIncomplete());
        row = overviewNumber(sheet, row, "状态-无截止已完成人次", status.getNoDueCompleted());
        row = overviewText(sheet, row, "口径说明", SCOPE_NOTE);
        return row - 1;
    }

    private static int writeStudents(Worksheet sheet, AnalyticsDataset dataset) {
        header(sheet, STUDENT_HEADERS);
        List<AnalyticsStudentRow> students = new ArrayList<>(
                dataset.getCurrentStudents() == null ? List.of() : dataset.getCurrentStudents());
        students.sort(Comparator
                .comparing(AnalyticsStudentRow::getUsername, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(AnalyticsStudentRow::getUserId, Comparator.nullsLast(Comparator.naturalOrder())));
        Map<Long, List<AnalyticsPairRow>> pairsByStudent = new HashMap<>();
        if (dataset.getCurrentPairs() != null) {
            for (AnalyticsPairRow pair : dataset.getCurrentPairs()) {
                if (pair != null && pair.getStudentId() != null) {
                    pairsByStudent.computeIfAbsent(pair.getStudentId(), k -> new ArrayList<>()).add(pair);
                }
            }
        }
        int row = 1;
        for (AnalyticsStudentRow student : students) {
            List<AnalyticsPairRow> pairs = pairsByStudent.getOrDefault(student.getUserId(), List.of());
            AnalyticsCalculator.RequiredSummary required =
                    AnalyticsCalculator.summarizeRequired(pairs, dataset.getAsOf());
            text(sheet, row, 0, student.getUsername());
            text(sheet, row, 1, student.getRealName());
            text(sheet, row, 2, student.getClassName());
            number(sheet, row, 3, required.total());
            number(sheet, row, 4, required.completed());
            number(sheet, row, 5, required.overdueIncompleteCount());
            row++;
        }
        return row - 1;
    }

    private static int writeTasks(Worksheet sheet, AnalyticsDataset dataset) {
        header(sheet, TASK_HEADERS);
        List<AnalyticsTaskRow> tasks = dataset.getTasks() == null ? List.of() : dataset.getTasks();
        Map<Long, List<AnalyticsPairRow>> pairsByTask = new HashMap<>();
        if (dataset.getCurrentPairs() != null) {
            for (AnalyticsPairRow pair : dataset.getCurrentPairs()) {
                if (pair != null && pair.getTaskId() != null) {
                    pairsByTask.computeIfAbsent(pair.getTaskId(), k -> new ArrayList<>()).add(pair);
                }
            }
        }
        long activeStudentCount = dataset.getSummary() == null
                ? 0L : dataset.getSummary().getActiveStudentCount();
        int row = 1;
        for (AnalyticsTaskRow task : tasks) {
            List<AnalyticsPairRow> pairs = pairsByTask.getOrDefault(task.getTaskId(), List.of());
            text(sheet, row, 0, task.getTitle());
            text(sheet, row, 1, task.getTaskType());
            text(sheet, row, 2, task.getRequirement());
            text(sheet, row, 3, AnalyticsCalculator.formatUtc(task.getPublishedAt()));
            text(sheet, row, 4, AnalyticsCalculator.formatUtc(task.getDueAt()));
            if (CourseTaskRequirement.REQUIRED.name().equals(task.getRequirement())) {
                AnalyticsCalculator.RequiredSummary required =
                        AnalyticsCalculator.summarizeRequired(pairs, dataset.getAsOf());
                AnalyticsDeadlineVO deadlines = required.deadlines();
                percent(sheet, row, 5, required.completionRatio());
                number(sheet, row, 6, deadlines.getDenominator());
                percent(sheet, row, 7, deadlines.getOnTime());
                percent(sheet, row, 8, deadlines.getOverdueCompleted());
                percent(sheet, row, 9, deadlines.getOverdueIncomplete());
                percent(sheet, row, 10, deadlines.getDueCompleted());
            } else {
                AnalyticsCalculator.OptionalSummary optional =
                        AnalyticsCalculator.summarizeOptional(pairs, activeStudentCount);
                percent(sheet, row, 11, optional.participation());
            }
            row++;
        }
        return row - 1;
    }

    private static int writeKnowledge(Worksheet sheet, AnalyticsDataset dataset) {
        header(sheet, KNOWLEDGE_HEADERS);
        List<CourseAnalyticsKnowledgeListVO.Item> items =
                dataset.getKnowledgeItems() == null ? List.of() : dataset.getKnowledgeItems();
        int row = 1;
        for (CourseAnalyticsKnowledgeListVO.Item item : items) {
            if (item == null) {
                continue;
            }
            text(sheet, row, 0, item.getFullPath() != null ? item.getFullPath() : item.getName());
            text(sheet, row, 1, item.getNodeType());
            text(sheet, row, 2, item.getStatus());
            number(sheet, row, 3, item.getRequiredTaskCount());
            number(sheet, row, 4, item.getOptionalTaskCount());
            number(sheet, row, 5, item.getInvolvedStudentCount());
            percent(sheet, row, 6, item.getRequiredCompletion());
            row++;
        }
        return row - 1;
    }

    private static void header(Worksheet sheet, List<String> headers) {
        for (int col = 0; col < headers.size(); col++) {
            sheet.value(0, col, headers.get(col));
            sheet.style(0, col).bold().format("@").set();
        }
    }

    private static int overviewText(Worksheet sheet, int row, String label, String value) {
        text(sheet, row, 0, label);
        text(sheet, row, 1, value);
        return row + 1;
    }

    private static int overviewNumber(Worksheet sheet, int row, String label, Number value) {
        text(sheet, row, 0, label);
        if (value != null) {
            sheet.value(row, 1, value);
        }
        return row + 1;
    }

    private static int overviewPercent(Worksheet sheet, int row, String label, AnalyticsRatioVO ratio) {
        text(sheet, row, 0, label);
        if (ratio != null && ratio.getPercent() != null) {
            sheet.value(row, 1, ratio.getPercent());
            sheet.style(row, 1).format("0.0").set();
        }
        return row + 1;
    }

    private static void text(Worksheet sheet, int row, int col, String value) {
        if (value == null) {
            return;
        }
        sheet.value(row, col, SpreadsheetTextSafety.neutralize(value));
        sheet.style(row, col).format("@").set();
    }

    private static void number(Worksheet sheet, int row, int col, long value) {
        sheet.value(row, col, value);
    }

    private static void percent(Worksheet sheet, int row, int col, AnalyticsRatioVO ratio) {
        if (ratio == null || ratio.getPercent() == null) {
            return;
        }
        sheet.value(row, col, ratio.getPercent());
        sheet.style(row, col).format("0.0").set();
    }
}
