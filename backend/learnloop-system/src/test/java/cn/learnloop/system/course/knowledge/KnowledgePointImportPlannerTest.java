package cn.learnloop.system.course.knowledge;

import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.entity.KnowledgePoint;
import cn.learnloop.system.course.service.knowledge.KnowledgePointImportPlanner;
import cn.learnloop.system.course.service.knowledge.KnowledgePointImportWorkbook.ParsedRow;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KnowledgePointImportPlannerTest {

    private static Course course(long id, String status) {
        Course c = new Course();
        c.setId(id);
        c.setStatus(status);
        c.setVersion(1);
        return c;
    }

    private static KnowledgePoint kp(long id, long courseId, Long parentId, String type, String name, String status, int version) {
        KnowledgePoint node = new KnowledgePoint();
        node.setId(id);
        node.setCourseId(courseId);
        node.setParentId(parentId);
        node.setNodeType(type);
        node.setName(name);
        node.setStatus(status);
        node.setSortOrder(0);
        node.setVersion(version);
        node.setDeleted(false);
        return node;
    }

    @Test
    void plansMissingChaptersAndSkipsExistingPointsIncludingArchivedWithoutOverwriting() {
        Course c = course(10L, "ONGOING");
        KnowledgePoint ch1 = kp(1L, 10L, null, "CHAPTER", "第一章", "ACTIVE", 1);
        KnowledgePoint pActive = kp(2L, 10L, 1L, "POINT", "关系模型", "ACTIVE", 1);
        KnowledgePoint pArchived = kp(3L, 10L, 1L, "POINT", "历史知识点", "ARCHIVED", 2);

        List<ParsedRow> rows = List.of(
                new ParsedRow(2, " 第一章 ", null, "关系模型", "CHALLENGE", 99, true, null, null, null),
                new ParsedRow(3, "第一章", null, "历史知识点", "BASIC", 10, false, null, null, null),
                new ParsedRow(4, "第一章", "SQL 基础", "SELECT 查询", "BASIC", 30, true, null, null, null),
                new ParsedRow(5, "第一章", "SQL 基础", "JOIN 连接", "INTERMEDIATE", 40, false, null, null, null),
                new ParsedRow(6, "第二章", null, "事务原理", "CHALLENGE", 60, true, null, null, null),
                new ParsedRow(7, null, null, "课程导论", null, null, false, null, null, null)
        );

        var plan = KnowledgePointImportPlanner.plan(c, List.of(ch1, pActive, pArchived), rows);
        assertTrue(plan.canCommit());
        assertEquals(0, plan.errorCount());
        assertEquals(2, plan.newChapterCount()); // 第二章 + 第一章 / SQL 基础
        assertEquals(4, plan.newPointCount());   // SELECT 查询, JOIN 连接, 事务原理, 课程导论
        assertEquals(2, plan.skipCount());       // 关系模型 (ACTIVE), 历史知识点 (ARCHIVED)
        assertEquals(6, plan.totalRows());
        assertEquals(2, plan.skippedRows().size());
        assertEquals("POINT_ALREADY_EXISTS", plan.skippedRows().get(0).getReasonCode());
        assertEquals("POINT_ALREADY_EXISTS_ARCHIVED", plan.skippedRows().get(1).getReasonCode());
    }

    @Test
    void flagsConflictsForChapterPointCollisionsAndDuplicatesInFile() {
        Course c = course(10L, "ONGOING");
        KnowledgePoint rootPoint = kp(1L, 10L, null, "POINT", "导论", "ACTIVE", 1);
        KnowledgePoint ch1 = kp(2L, 10L, null, "CHAPTER", "索引", "ACTIVE", 1);

        List<ParsedRow> rows = List.of(
                // Level-1 chapter collides with existing root POINT "导论"
                new ParsedRow(2, "导论", null, "子点", null, null, false, null, null, null),
                // Root point collides with existing root CHAPTER "索引"
                new ParsedRow(3, null, null, "索引", null, null, false, null, null, null),
                // Duplicate path inside the same Excel file
                new ParsedRow(4, "新章", "小节", "重复点", "BASIC", 10, false, null, null, null),
                new ParsedRow(5, "新章", "小节", "重复点", "CHALLENGE", 20, true, null, null, null),
                // Point collides with a chapter planned within the same file
                new ParsedRow(6, null, null, "新章", null, null, false, null, null, null)
        );

        var plan = KnowledgePointImportPlanner.plan(c, List.of(rootPoint, ch1), rows);
        assertFalse(plan.canCommit());
        assertTrue(plan.errorCount() >= 4);
        assertTrue(plan.errors().stream().anyMatch(e -> "CHAPTER_PATH_IS_POINT".equals(e.getReasonCode())));
        assertTrue(plan.errors().stream().anyMatch(e -> "POINT_PATH_IS_CHAPTER".equals(e.getReasonCode())));
        assertTrue(plan.errors().stream().anyMatch(e -> "DUPLICATE_PATH_IN_FILE".equals(e.getReasonCode())));

        // When level-2 chapter collides with an existing point, level-1 MUST NOT be tentatively added
        KnowledgePoint l1 = kp(20L, 10L, null, "CHAPTER", "现有章", "ACTIVE", 1);
        KnowledgePoint l2Point = kp(21L, 10L, 20L, "POINT", "已有点", "ACTIVE", 1);
        var l2Conflict = KnowledgePointImportPlanner.plan(c, List.of(l1, l2Point), List.of(
                new ParsedRow(2, "现有章", "已有点", "新子点", null, null, false, null, null, null)
        ));
        assertFalse(l2Conflict.canCommit());
        assertEquals(0, l2Conflict.newChapterCount());
        assertEquals(0, l2Conflict.newPointCount());
        assertEquals(1, l2Conflict.errorCount());

        // When a brand-new level-1 chapter's level-2 collides with a point in the same row's name check, nothing leaks
        var dupNewL1 = KnowledgePointImportPlanner.plan(c, List.of(rootPoint, ch1), List.of(
                new ParsedRow(2, "新章甲", "新小节", "点一", null, null, false, null, null, null),
                new ParsedRow(3, "新章甲", "新小节", "点一", null, null, false, null, null, null)
        ));
        assertFalse(dupNewL1.canCommit());
        assertEquals(2, dupNewL1.newChapterCount());
        assertEquals(1, dupNewL1.errorCount());
    }

    @Test
    void previewVersionChangesOnAnyCatalogFileActorOrCourseChange() {
        String secret = "test-preview-secret-at-least-32-bytes-long";
        Course c1 = course(10L, "ONGOING");
        KnowledgePoint n1 = kp(1L, 10L, null, "CHAPTER", "第一章", "ACTIVE", 1);
        KnowledgePoint n1Updated = kp(1L, 10L, null, "CHAPTER", "第一章", "ACTIVE", 2);
        KnowledgePoint n1Renamed = kp(1L, 10L, null, "CHAPTER", "绪论", "ACTIVE", 1);

        String cat1 = KnowledgePointImportPlanner.computeCatalogVersion(c1, List.of(n1));
        String catUpdated = KnowledgePointImportPlanner.computeCatalogVersion(c1, List.of(n1Updated));
        String catRenamed = KnowledgePointImportPlanner.computeCatalogVersion(c1, List.of(n1Renamed));
        String catAdded = KnowledgePointImportPlanner.computeCatalogVersion(c1,
                List.of(n1, kp(2L, 10L, 1L, "POINT", "新点", "ACTIVE", 1)));
        String catArchived = KnowledgePointImportPlanner.computeCatalogVersion(course(10L, "ARCHIVED"), List.of(n1));

        assertNotEquals(cat1, catUpdated);
        assertNotEquals(cat1, catRenamed);
        assertNotEquals(cat1, catAdded);
        assertNotEquals(cat1, catArchived);

        String fileHashA = KnowledgePointImportPlanner.computeFileHash("file-a".getBytes(StandardCharsets.UTF_8));
        String fileHashB = KnowledgePointImportPlanner.computeFileHash("file-b".getBytes(StandardCharsets.UTF_8));

        String tok = KnowledgePointImportPlanner.computePreviewVersion(secret, 100L, 10L, fileHashA, cat1);
        assertTrue(tok.startsWith("v1."));
        assertTrue(KnowledgePointImportPlanner.matchesPreviewVersion(tok, tok));
        assertFalse(KnowledgePointImportPlanner.matchesPreviewVersion(tok,
                KnowledgePointImportPlanner.computePreviewVersion(secret, 101L, 10L, fileHashA, cat1))); // other actor
        assertFalse(KnowledgePointImportPlanner.matchesPreviewVersion(tok,
                KnowledgePointImportPlanner.computePreviewVersion(secret, 100L, 11L, fileHashA, cat1))); // other course
        assertFalse(KnowledgePointImportPlanner.matchesPreviewVersion(tok,
                KnowledgePointImportPlanner.computePreviewVersion(secret, 100L, 10L, fileHashB, cat1))); // other file
        assertFalse(KnowledgePointImportPlanner.matchesPreviewVersion(tok,
                KnowledgePointImportPlanner.computePreviewVersion(secret, 100L, 10L, fileHashA, catUpdated))); // changed catalog
    }
}
