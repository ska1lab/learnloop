package cn.learnloop.system.course.service.analytics;

import cn.learnloop.system.course.domain.analytics.AnalyticsDataset;
import cn.learnloop.system.course.domain.analytics.AnalyticsDeadlineVO;
import cn.learnloop.system.course.domain.analytics.AnalyticsPairRow;
import cn.learnloop.system.course.domain.analytics.AnalyticsRatioVO;
import cn.learnloop.system.course.domain.analytics.AnalyticsSnapshotSummary;
import cn.learnloop.system.course.domain.analytics.AnalyticsStatusDistributionVO;
import cn.learnloop.system.course.domain.analytics.AnalyticsStudentRow;
import cn.learnloop.system.course.domain.analytics.AnalyticsTaskRow;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsKnowledgeListVO;
import org.apache.commons.compress.archivers.zip.ZipFile;
import org.dhatim.fastexcel.reader.Cell;
import org.dhatim.fastexcel.reader.CellType;
import org.dhatim.fastexcel.reader.ReadableWorkbook;
import org.dhatim.fastexcel.reader.Row;
import org.dhatim.fastexcel.reader.Sheet;
import org.junit.jupiter.api.Test;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.xml.parsers.DocumentBuilderFactory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M2.4 T11（Issue #81）P1 四工作表导出工作簿测试：
 * 固定表名与顺序、当前数据集同源、文本安全与前导零保真、数值单元格、空数据不伪造比例、无公式/外链/宏。
 */
class AnalyticsExportWorkbookTest {

    private static final LocalDateTime AS_OF = LocalDateTime.of(2026, 3, 10, 2, 0);

    @Test
    void writesFourFixedSheetsFromSameDatasetWithTextSafetyAndLeadingZeroRoundTrip() throws Exception {
        AnalyticsDataset dataset = sampleDataset("LIVE");
        AnalyticsExportWorkbook.GeneratedWorkbook generated = AnalyticsExportWorkbook.generate(81L, dataset);

        assertEquals(29, generated.overviewRowCount());
        assertEquals(2, generated.studentRowCount());
        assertEquals(2, generated.taskRowCount());
        assertEquals(3, generated.knowledgeRowCount());

        List<SheetData> sheets = readSheets(generated.bytes());
        assertEquals(List.of("课程概览", "学生学习进度", "教学任务分析", "知识点分析"),
                sheets.stream().map(SheetData::name).toList());

        // 课程概览：固定键值行，来源/时点/指标与数据集一致，文本中和且带 @ 格式
        Map<String, Cell> overview = new LinkedHashMap<>();
        for (Row row : sheets.get(0).rows().subList(1, sheets.get(0).rows().size())) {
            overview.put(row.getCellText(0), row.getOptionalCell(1).orElse(null));
        }
        assertEquals("81", cellText(overview.get("课程ID")));
        assertEquals("'@课程名", cellText(overview.get("课程名称")));
        assertEquals("2026级1班", cellText(overview.get("教学班")));
        assertEquals("实时数据（LIVE）", cellText(overview.get("数据来源")));
        assertEquals("2026-03-10T02:00:00Z", cellText(overview.get("统计时点(UTC)")));
        assertNull(cellText(overview.get("快照ID")));
        assertEquals("M2.4-v1", cellText(overview.get("指标版本")));
        assertNumber("2", overview.get("有效学生数"));
        assertNumber("2", overview.get("已发布任务数"));
        assertNumber("1", overview.get("必做任务数"));
        assertNumber("1", overview.get("选做任务数"));
        assertNumber("50.0", overview.get("必做完成率(%)"));
        assertNumber("1", overview.get("必做已完成人次"));
        assertNumber("2", overview.get("必做应完成人次"));
        assertNumber("2", overview.get("到期必做人次"));
        assertNumber("50.0", overview.get("到期按时完成率(%)"));
        assertNumber("0.0", overview.get("到期逾期完成率(%)"));
        assertNumber("50.0", overview.get("到期逾期未完成率(%)"));
        assertNumber("50.0", overview.get("到期完成率(%)"));
        assertNumber("1", overview.get("逾期学生数"));
        assertNumber("0", overview.get("状态-未到期未完成人次"));
        assertNumber("1", overview.get("状态-按时完成人次"));
        assertNumber("0", overview.get("状态-逾期完成人次"));
        assertNumber("1", overview.get("状态-逾期未完成人次"));
        assertNumber("0", overview.get("状态-无截止已完成人次"));
        assertTrue(cellText(overview.get("口径说明")).contains("比率分母为 0 时留空"));
        assertEquals("@", cellFormat(generated.bytes(), 0, "B3"));

        // 学生学习进度：按学号排序，学号/姓名/班级文本格式 @，计数为数值
        List<Row> studentRows = sheets.get(1).rows();
        assertEquals(List.of("学号", "姓名", "班级", "应完成数", "已完成数", "逾期数"), header(studentRows.get(0)));
        Row first = studentRows.get(1);
        assertEquals(CellType.STRING, first.getCell(0).getType());
        assertEquals("0020231001", first.getCell(0).getText());
        assertEquals("@", cellFormat(generated.bytes(), 1, "A2"));
        assertEquals("'@张三", first.getCell(1).getText());
        assertEquals("@", cellFormat(generated.bytes(), 1, "B2"));
        assertEquals("'-二班", first.getCell(2).getText());
        assertEquals("@", cellFormat(generated.bytes(), 1, "C2"));
        assertNumber("1", first.getCell(3));
        assertNumber("1", first.getCell(4));
        assertNumber("0", first.getCell(5));

        Row second = studentRows.get(2);
        assertEquals("0020231002", second.getCell(0).getText());
        assertEquals("@", cellFormat(generated.bytes(), 1, "A3"));
        assertEquals("李四", second.getCell(1).getText());
        assertEquals("一班", second.getCell(2).getText());
        assertNumber("1", second.getCell(3));
        assertNumber("0", second.getCell(4));
        assertNumber("1", second.getCell(5));

        // 教学任务分析：必做填完成率与到期指标，选做填参与率，不适用列留空
        List<Row> taskRows = sheets.get(2).rows();
        assertEquals(List.of("任务名称", "类型", "要求", "发布时间", "截止时间", "必做完成率(%)", "到期人次",
                "按时完成率(%)", "逾期完成率(%)", "逾期未完成率(%)", "到期完成率(%)", "选做参与率(%)"),
                header(taskRows.get(0)));
        Row required = taskRows.get(1);
        assertEquals("'=SUM(A1)", required.getCell(0).getText());
        assertEquals("@", cellFormat(generated.bytes(), 2, "A2"));
        assertEquals("HOMEWORK", required.getCell(1).getText());
        assertEquals("REQUIRED", required.getCell(2).getText());
        assertEquals("2026-03-01T00:00:00Z", required.getCell(3).getText());
        assertEquals("2026-03-08T16:00:00Z", required.getCell(4).getText());
        assertNumber("50.0", required.getCell(5));
        assertNumber("2", required.getCell(6));
        assertNumber("50.0", required.getCell(7));
        assertNumber("0.0", required.getCell(8));
        assertNumber("50.0", required.getCell(9));
        assertNumber("50.0", required.getCell(10));
        assertTrue(required.getOptionalCell(11).isEmpty() || required.getCell(11).getType() == CellType.EMPTY);

        Row optional = taskRows.get(2);
        assertEquals("'+阅读", optional.getCell(0).getText());
        assertEquals("READING", optional.getCell(1).getText());
        assertEquals("OPTIONAL", optional.getCell(2).getText());
        assertEquals("2026-03-02T00:00:00Z", optional.getCell(3).getText());
        assertTrue(optional.getOptionalCell(4).isEmpty() || optional.getCell(4).getType() == CellType.EMPTY);
        assertTrue(optional.getOptionalCell(5).isEmpty() || optional.getCell(5).getType() == CellType.EMPTY);
        assertNumber("50.0", optional.getCell(11));

        // 知识点分析：完整路径文本安全、分母为 0 的完成率留空不伪造 0%
        List<Row> knowledgeRows = sheets.get(3).rows();
        assertEquals(List.of("知识点完整路径", "节点类型", "状态", "关联必做任务数", "关联选做任务数",
                "涉及学生数", "任务完成率(%)"), header(knowledgeRows.get(0)));
        Row point = knowledgeRows.get(2);
        assertEquals("'=第一章/公式", point.getCell(0).getText());
        assertEquals("@", cellFormat(generated.bytes(), 3, "A3"));
        assertEquals("POINT", point.getCell(1).getText());
        assertEquals("ACTIVE", point.getCell(2).getText());
        assertNumber("1", point.getCell(3));
        assertNumber("1", point.getCell(4));
        assertNumber("2", point.getCell(5));
        assertNumber("50.0", point.getCell(6));

        Row emptyPoint = knowledgeRows.get(3);
        assertEquals("第二章/空", emptyPoint.getCell(0).getText());
        assertTrue(emptyPoint.getOptionalCell(6).isEmpty() || emptyPoint.getCell(6).getType() == CellType.EMPTY);
    }

    @Test
    void archivedDatasetUsesFrozenSummaryAndBatchMetadata() throws Exception {
        AnalyticsDataset dataset = sampleDataset("ARCHIVE");
        dataset.setSnapshotId(501L);
        dataset.setSequenceNo(2);
        dataset.setArchivedAt(LocalDateTime.of(2026, 3, 9, 16, 0));
        dataset.setCapturedAt(LocalDateTime.of(2026, 3, 9, 16, 0));
        dataset.setAsOf(LocalDateTime.of(2026, 3, 9, 16, 0));

        AnalyticsExportWorkbook.GeneratedWorkbook generated = AnalyticsExportWorkbook.generate(81L, dataset);
        List<SheetData> sheets = readSheets(generated.bytes());
        Map<String, Cell> overview = keyValues(sheets.get(0).rows());
        assertEquals("归档快照（ARCHIVE）", cellText(overview.get("数据来源")));
        assertEquals("2026-03-09T16:00:00Z", cellText(overview.get("统计时点(UTC)")));
        assertEquals("501", cellText(overview.get("快照ID")));
        assertNumber("2", overview.get("批次序号"));
        assertEquals("2026-03-09T16:00:00Z", cellText(overview.get("归档时间(UTC)")));
        assertEquals("2026-03-09T16:00:00Z", cellText(overview.get("采集时间(UTC)")));

        // 升级补建必须显式标注基线，归档时间与采集时间分别保留
        dataset.setSource("UPGRADE_BASELINE");
        dataset.setArchivedAt(LocalDateTime.of(2026, 3, 1, 0, 0));
        dataset.setCapturedAt(LocalDateTime.of(2026, 3, 9, 17, 0));
        dataset.setAsOf(LocalDateTime.of(2026, 3, 9, 17, 0));
        Map<String, Cell> baseline = keyValues(readSheets(
                AnalyticsExportWorkbook.generate(81L, dataset).bytes()).get(0).rows());
        assertEquals("升级时补建基线（UPGRADE_BASELINE）", cellText(baseline.get("数据来源")));
        assertEquals("2026-03-01T00:00:00Z", cellText(baseline.get("归档时间(UTC)")));
        assertEquals("2026-03-09T17:00:00Z", cellText(baseline.get("采集时间(UTC)")));
        assertEquals("2026-03-09T17:00:00Z", cellText(baseline.get("统计时点(UTC)")));
    }

    @Test
    void emptyDatasetWritesZeroCountsAndBlankPercentagesWithoutFakeRatios() throws Exception {
        AnalyticsDataset dataset = new AnalyticsDataset();
        dataset.setSource("LIVE");
        dataset.setMetricVersion("M2.4-v1");
        dataset.setAsOf(AS_OF);
        AnalyticsSnapshotSummary summary = new AnalyticsSnapshotSummary();
        summary.setCourseName("空课程");
        summary.setClassName("空班");
        summary.setCourseStatus("ONGOING");
        summary.setRequiredCompletion(AnalyticsRules.ratio(0, 0));
        summary.setDeadlines(emptyDeadline());
        summary.setStatusDistribution(new AnalyticsStatusDistributionVO());
        dataset.setSummary(summary);

        AnalyticsExportWorkbook.GeneratedWorkbook generated = AnalyticsExportWorkbook.generate(9L, dataset);
        assertEquals(29, generated.overviewRowCount());
        assertEquals(0, generated.studentRowCount());
        assertEquals(0, generated.taskRowCount());
        assertEquals(0, generated.knowledgeRowCount());

        List<SheetData> sheets = readSheets(generated.bytes());
        assertEquals(4, sheets.size());
        Map<String, Cell> overview = keyValues(sheets.get(0).rows());
        assertNumber("0", overview.get("有效学生数"));
        assertNumber("0", overview.get("已发布任务数"));
        assertTrue(overview.get("必做完成率(%)") == null || overview.get("必做完成率(%)").getType() == CellType.EMPTY);
        assertTrue(overview.get("到期按时完成率(%)") == null
                || overview.get("到期按时完成率(%)").getType() == CellType.EMPTY);
        assertEquals(1, sheets.get(1).rows().size());
        assertEquals(1, sheets.get(2).rows().size());
        assertEquals(1, sheets.get(3).rows().size());
    }

    @Test
    void workbookContainsNoFormulasExternalLinksOrMacros() throws Exception {
        AnalyticsExportWorkbook.GeneratedWorkbook generated =
                AnalyticsExportWorkbook.generate(81L, sampleDataset("LIVE"));
        try (ZipFile zip = ZipFile.builder().setByteArray(generated.bytes()).get()) {
            var entries = zip.getEntries();
            while (entries.hasMoreElements()) {
                var entry = entries.nextElement();
                String name = entry.getName();
                assertFalse(name.toLowerCase().contains("vbaproject"), "不得包含宏: " + name);
                assertFalse(name.startsWith("xl/externalLinks/"), "不得包含外部链接: " + name);
                if (name.startsWith("xl/worksheets/") && name.endsWith(".xml")) {
                    String xml = new String(zip.getInputStream(entry).readAllBytes(), StandardCharsets.UTF_8);
                    assertFalse(xml.contains("<f"), "不得包含公式: " + name);
                    assertFalse(xml.contains("<hyperlinks"), "不得包含超链接: " + name);
                }
            }
        }
        try (ReadableWorkbook workbook = new ReadableWorkbook(new ByteArrayInputStream(generated.bytes()))) {
            for (Sheet sheet : workbook.getSheets().toList()) {
                for (Row row : sheet.read()) {
                    for (Cell cell : row) {
                        if (cell != null && cell.getType() != CellType.EMPTY) {
                            assertFalse(cell.getType() == CellType.FORMULA, "读取到公式单元格");
                            assertFalse(cell.getType() == CellType.ERROR, "读取到错误单元格");
                        }
                    }
                }
            }
        }
    }

    private static AnalyticsDataset sampleDataset(String source) {
        AnalyticsDataset dataset = new AnalyticsDataset();
        dataset.setSource(source);
        dataset.setMetricVersion("M2.4-v1");
        dataset.setAsOf(AS_OF);

        AnalyticsSnapshotSummary summary = new AnalyticsSnapshotSummary();
        summary.setCourseName("@课程名");
        summary.setClassName("2026级1班");
        summary.setCourseStatus("ONGOING");
        summary.setActiveStudentCount(2);
        summary.setPublishedTaskCount(2);
        summary.setRequiredTaskCount(1);
        summary.setOptionalTaskCount(1);
        summary.setRequiredCompletion(AnalyticsRules.ratio(1, 2));
        AnalyticsDeadlineVO deadlines = new AnalyticsDeadlineVO();
        deadlines.setDenominator(2);
        deadlines.setOnTime(AnalyticsRules.ratio(1, 2));
        deadlines.setOverdueCompleted(AnalyticsRules.ratio(0, 2));
        deadlines.setOverdueIncomplete(AnalyticsRules.ratio(1, 2));
        deadlines.setDueCompleted(AnalyticsRules.ratio(1, 2));
        deadlines.setOverdueStudentCount(1);
        summary.setDeadlines(deadlines);
        AnalyticsStatusDistributionVO status = new AnalyticsStatusDistributionVO();
        status.setOnTimeCompleted(1);
        status.setOverdueIncomplete(1);
        summary.setStatusDistribution(status);
        dataset.setSummary(summary);

        AnalyticsTaskRow requiredTask = new AnalyticsTaskRow();
        requiredTask.setTaskId(11L);
        requiredTask.setTitle("=SUM(A1)");
        requiredTask.setTaskType("HOMEWORK");
        requiredTask.setPriority("HIGH");
        requiredTask.setRequirement("REQUIRED");
        requiredTask.setPublishedAt(LocalDateTime.of(2026, 3, 1, 0, 0));
        requiredTask.setDueAt(LocalDateTime.of(2026, 3, 8, 16, 0));
        AnalyticsTaskRow optionalTask = new AnalyticsTaskRow();
        optionalTask.setTaskId(12L);
        optionalTask.setTitle("+阅读");
        optionalTask.setTaskType("READING");
        optionalTask.setPriority("NORMAL");
        optionalTask.setRequirement("OPTIONAL");
        optionalTask.setPublishedAt(LocalDateTime.of(2026, 3, 2, 0, 0));
        dataset.setTasks(List.of(requiredTask, optionalTask));

        // 故意逆序提供，导出按学号升序稳定输出
        AnalyticsStudentRow second = student(1002L, "0020231002", "李四", "一班");
        AnalyticsStudentRow first = student(1001L, "0020231001", "@张三", "-二班");
        dataset.setCurrentStudents(List.of(second, first));

        List<AnalyticsPairRow> pairs = new ArrayList<>();
        LocalDateTime requiredDue = LocalDateTime.of(2026, 3, 8, 16, 0);
        AnalyticsPairRow firstRequired = pair(11L, 1001L, "REQUIRED", true, true,
                LocalDateTime.of(2026, 3, 2, 0, 0));
        firstRequired.setDueAt(requiredDue);
        pairs.add(firstRequired);
        AnalyticsPairRow secondRequired = pair(11L, 1002L, "REQUIRED", true, false, null);
        secondRequired.setDueAt(requiredDue);
        pairs.add(secondRequired);
        pairs.add(pair(12L, 1001L, "OPTIONAL", false, true,
                LocalDateTime.of(2026, 3, 3, 0, 0)));
        dataset.setCurrentPairs(pairs);

        CourseAnalyticsKnowledgeListVO.Item chapter = new CourseAnalyticsKnowledgeListVO.Item();
        chapter.setPointId("1");
        chapter.setNodeType("CHAPTER");
        chapter.setName("第一章");
        chapter.setFullPath("第一章");
        chapter.setStatus("ACTIVE");
        chapter.setRequiredTaskCount(1);
        chapter.setInvolvedStudentCount(2);
        chapter.setRequiredCompletion(AnalyticsRules.ratio(1, 2));
        CourseAnalyticsKnowledgeListVO.Item point = new CourseAnalyticsKnowledgeListVO.Item();
        point.setPointId("2");
        point.setParentId("1");
        point.setNodeType("POINT");
        point.setName("公式");
        point.setFullPath("=第一章/公式");
        point.setStatus("ACTIVE");
        point.setRequiredTaskCount(1);
        point.setOptionalTaskCount(1);
        point.setInvolvedStudentCount(2);
        point.setRequiredCompletion(AnalyticsRules.ratio(1, 2));
        CourseAnalyticsKnowledgeListVO.Item emptyPoint = new CourseAnalyticsKnowledgeListVO.Item();
        emptyPoint.setPointId("3");
        emptyPoint.setNodeType("POINT");
        emptyPoint.setName("空");
        emptyPoint.setFullPath("第二章/空");
        emptyPoint.setStatus("ACTIVE");
        emptyPoint.setRequiredCompletion(AnalyticsRules.ratio(0, 0));
        dataset.setKnowledgeItems(List.of(chapter, point, emptyPoint));
        return dataset;
    }

    private static AnalyticsDeadlineVO emptyDeadline() {
        AnalyticsDeadlineVO deadlines = new AnalyticsDeadlineVO();
        deadlines.setOnTime(AnalyticsRules.ratio(0, 0));
        deadlines.setOverdueCompleted(AnalyticsRules.ratio(0, 0));
        deadlines.setOverdueIncomplete(AnalyticsRules.ratio(0, 0));
        deadlines.setDueCompleted(AnalyticsRules.ratio(0, 0));
        return deadlines;
    }

    private static AnalyticsStudentRow student(Long id, String username, String realName, String className) {
        AnalyticsStudentRow row = new AnalyticsStudentRow();
        row.setUserId(id);
        row.setUsername(username);
        row.setRealName(realName);
        row.setClassName(className);
        row.setCurrentEligible(true);
        return row;
    }

    private static AnalyticsPairRow pair(Long taskId, Long studentId, String requirement,
                                         boolean requiredForStudent, boolean completed,
                                         LocalDateTime completedAt) {
        AnalyticsPairRow row = new AnalyticsPairRow();
        row.setTaskId(taskId);
        row.setStudentId(studentId);
        row.setRequirement(requirement);
        row.setRequiredForStudent(requiredForStudent);
        row.setCompleted(completed);
        row.setCompletedAt(completedAt);
        return row;
    }

    private static Map<String, Cell> keyValues(List<Row> rows) {
        Map<String, Cell> result = new LinkedHashMap<>();
        for (int i = 1; i < rows.size(); i++) {
            Row row = rows.get(i);
            result.put(row.getCellText(0), row.getOptionalCell(1).orElse(null));
        }
        return result;
    }

    private static List<String> header(Row row) {
        List<String> result = new ArrayList<>();
        for (int i = 0; i < row.getCellCount(); i++) {
            result.add(row.getCellText(i));
        }
        return result;
    }

    private static String cellText(Cell cell) {
        if (cell == null || cell.getType() == CellType.EMPTY) {
            return null;
        }
        return cell.getText();
    }

    private static void assertNumber(String expected, Cell cell) {
        assertTrue(cell != null && cell.getType() == CellType.NUMBER,
                "应为数值单元格，实际: " + (cell == null ? "null" : cell.getType()));
        assertEquals(0, cell.asNumber().compareTo(new BigDecimal(expected)),
                "数值应为 " + expected + "，实际 " + cell.asNumber());
    }

    private static List<SheetData> readSheets(byte[] bytes) throws Exception {
        List<SheetData> result = new ArrayList<>();
        try (ReadableWorkbook workbook = new ReadableWorkbook(new ByteArrayInputStream(bytes))) {
            for (Sheet sheet : workbook.getSheets().toList()) {
                result.add(new SheetData(sheet.getName(), sheet.read()));
            }
        }
        return result;
    }

    private record SheetData(String name, List<Row> rows) {
    }
    private static String cellFormat(byte[] bytes, int sheetIndex, String cellRef) throws Exception {
        try (ZipFile zip = ZipFile.builder().setByteArray(bytes).get()) {
            Document styles = parseXml(zip.getInputStream(zip.getEntry("xl/styles.xml")).readAllBytes());
            Map<String, String> numFmts = new HashMap<>();
            NodeList numFmtNodes = styles.getElementsByTagName("numFmt");
            for (int i = 0; i < numFmtNodes.getLength(); i++) {
                Element element = (Element) numFmtNodes.item(i);
                numFmts.put(element.getAttribute("numFmtId"), element.getAttribute("formatCode"));
            }
            List<String> xfFormatIds = new ArrayList<>();
            Element cellXfs = (Element) styles.getElementsByTagName("cellXfs").item(0);
            NodeList xfs = cellXfs.getElementsByTagName("xf");
            for (int i = 0; i < xfs.getLength(); i++) {
                xfFormatIds.add(((Element) xfs.item(i)).getAttribute("numFmtId"));
            }
            String sheetName = "xl/worksheets/sheet" + (sheetIndex + 1) + ".xml";
            Document sheet = parseXml(zip.getInputStream(zip.getEntry(sheetName)).readAllBytes());
            NodeList cells = sheet.getElementsByTagName("c");
            for (int i = 0; i < cells.getLength(); i++) {
                Element cell = (Element) cells.item(i);
                if (cellRef.equals(cell.getAttribute("r"))) {
                    int styleIndex = Integer.parseInt(cell.getAttribute("s"));
                    String formatId = xfFormatIds.get(styleIndex);
                    return numFmts.getOrDefault(formatId, formatId);
                }
            }
            return null;
        }
    }

    private static Document parseXml(byte[] xml) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        return factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml));
    }
}
