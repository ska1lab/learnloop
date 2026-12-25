package cn.learnloop.system.course.knowledge;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import cn.learnloop.system.course.domain.entity.KnowledgePoint;
import cn.learnloop.system.course.domain.entity.KnowledgePointPrerequisite;
import cn.learnloop.system.course.domain.enums.KnowledgeNodeType;
import cn.learnloop.system.course.service.knowledge.KnowledgePointTreeRules;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KnowledgePointTreeRulesTest {

    private static KnowledgePoint node(long id, Long parentId, String type, String name, int sortOrder) {
        KnowledgePoint kp = new KnowledgePoint();
        kp.setId(id);
        kp.setCourseId(100L);
        kp.setParentId(parentId);
        kp.setNodeType(type);
        kp.setName(name);
        kp.setSortOrder(sortOrder);
        kp.setStatus("ACTIVE");
        kp.setVersion(1);
        kp.setDeleted(false);
        return kp;
    }

    @Test
    void allowsRootPointAndUpToThreeLevelsWhileRejectingIllegalParentsAndLevelFour() {
        KnowledgePoint ch1 = node(1L, null, "CHAPTER", "第一章", 0);
        KnowledgePoint ch2 = node(2L, 1L, "CHAPTER", "1.1 小节", 0);
        KnowledgePoint p3 = node(3L, 2L, "POINT", "三级知识点", 0);
        KnowledgePoint rootPoint = node(4L, null, "POINT", "根层知识点", 1);
        Map<Long, KnowledgePoint> byId = Map.of(1L, ch1, 2L, ch2, 3L, p3, 4L, rootPoint);

        assertEquals(1, KnowledgePointTreeRules.computeDepth(4L, byId));
        assertEquals(1, KnowledgePointTreeRules.computeDepth(1L, byId));
        assertEquals(2, KnowledgePointTreeRules.computeDepth(2L, byId));
        assertEquals(3, KnowledgePointTreeRules.computeDepth(3L, byId));

        assertDoesNotThrow(() -> KnowledgePointTreeRules.validateCreatePlacement(KnowledgeNodeType.POINT, null, byId));
        assertDoesNotThrow(() -> KnowledgePointTreeRules.validateCreatePlacement(KnowledgeNodeType.CHAPTER, null, byId));
        assertDoesNotThrow(() -> KnowledgePointTreeRules.validateCreatePlacement(KnowledgeNodeType.CHAPTER, 1L, byId));
        assertDoesNotThrow(() -> KnowledgePointTreeRules.validateCreatePlacement(KnowledgeNodeType.POINT, 2L, byId));

        // Level-3 CHAPTER rejected
        ServiceException chAtL3 = assertThrows(ServiceException.class,
                () -> KnowledgePointTreeRules.validateCreatePlacement(KnowledgeNodeType.CHAPTER, 2L, byId));
        assertEquals(CourseErrorCodeConstants.KNOWLEDGE_POINT_STRUCTURE_CONFLICT.code(), chAtL3.getCode());

        // Child under POINT rejected
        ServiceException underPoint = assertThrows(ServiceException.class,
                () -> KnowledgePointTreeRules.validateCreatePlacement(KnowledgeNodeType.POINT, 4L, byId));
        assertEquals(CourseErrorCodeConstants.KNOWLEDGE_POINT_STRUCTURE_CONFLICT.code(), underPoint.getCode());

        // Level 4 under Level 3 rejected
        ServiceException level4 = assertThrows(ServiceException.class,
                () -> KnowledgePointTreeRules.validateCreatePlacement(KnowledgeNodeType.POINT, 3L, byId));
        assertEquals(CourseErrorCodeConstants.KNOWLEDGE_POINT_STRUCTURE_CONFLICT.code(), level4.getCode());
    }

    @Test
    void movePlacementRejectsSelfDescendantPointParentOverDepthAndEmptyChapterAtLevel3() {
        KnowledgePoint ch1 = node(1L, null, "CHAPTER", "第一章", 0);
        KnowledgePoint ch1_1 = node(2L, 1L, "CHAPTER", "1.1 子章", 0);
        KnowledgePoint p1_1_1 = node(3L, 2L, "POINT", "三级点", 0);
        KnowledgePoint ch2 = node(4L, null, "CHAPTER", "第二章", 1);
        KnowledgePoint ch2_1 = node(5L, 4L, "CHAPTER", "2.1 子章", 0);
        KnowledgePoint emptyCh = node(6L, null, "CHAPTER", "空章节", 2);
        KnowledgePoint pRoot = node(7L, null, "POINT", "根知识点", 3);
        List<KnowledgePoint> all = List.of(ch1, ch1_1, p1_1_1, ch2, ch2_1, emptyCh, pRoot);

        // Moving ch1 (depth offset 2: ch1 -> ch1_1 -> p1_1_1) under ch2 would exceed depth 3
        ServiceException overDepth = assertThrows(ServiceException.class,
                () -> KnowledgePointTreeRules.validateMovePlacement(ch1, 4L, all));
        assertEquals(CourseErrorCodeConstants.KNOWLEDGE_POINT_STRUCTURE_CONFLICT.code(), overDepth.getCode());

        // Moving emptyCh under ch2_1 (level 2) would put CHAPTER at level 3 -> rejected
        ServiceException emptyChL3 = assertThrows(ServiceException.class,
                () -> KnowledgePointTreeRules.validateMovePlacement(emptyCh, 5L, all));
        assertEquals(CourseErrorCodeConstants.KNOWLEDGE_POINT_STRUCTURE_CONFLICT.code(), emptyChL3.getCode());

        // Moving ch1 under its own descendant ch1_1 -> rejected
        ServiceException cycle = assertThrows(ServiceException.class,
                () -> KnowledgePointTreeRules.validateMovePlacement(ch1, 2L, all));
        assertEquals(CourseErrorCodeConstants.KNOWLEDGE_POINT_STRUCTURE_CONFLICT.code(), cycle.getCode());

        // Moving ch1 under itself -> rejected
        ServiceException selfParent = assertThrows(ServiceException.class,
                () -> KnowledgePointTreeRules.validateMovePlacement(ch1, 1L, all));
        assertEquals(CourseErrorCodeConstants.KNOWLEDGE_POINT_STRUCTURE_CONFLICT.code(), selfParent.getCode());

        // Moving pRoot under p1_1_1 (POINT) -> rejected
        ServiceException underPoint = assertThrows(ServiceException.class,
                () -> KnowledgePointTreeRules.validateMovePlacement(pRoot, 3L, all));
        assertEquals(CourseErrorCodeConstants.KNOWLEDGE_POINT_STRUCTURE_CONFLICT.code(), underPoint.getCode());

        // Valid moves: emptyCh under ch2 (level 2), pRoot under ch2_1 (level 3), ch1_1 (with p1_1_1) under ch2 (level 2 -> child at level 3)
        assertDoesNotThrow(() -> KnowledgePointTreeRules.validateMovePlacement(emptyCh, 4L, all));
        assertDoesNotThrow(() -> KnowledgePointTreeRules.validateMovePlacement(pRoot, 5L, all));
        assertDoesNotThrow(() -> KnowledgePointTreeRules.validateMovePlacement(ch1_1, 4L, all));
        assertDoesNotThrow(() -> KnowledgePointTreeRules.validateMovePlacement(ch1_1, null, all));
    }

    @Test
    void prerequisiteCycleDetectionCatchesSelfDirectAndIndirectCycles() {
        // Existing: B(2) requires A(1); C(3) requires B(2)
        List<KnowledgePointPrerequisite> edges = List.of(
                new KnowledgePointPrerequisite(100L, 2L, 1L),
                new KnowledgePointPrerequisite(100L, 3L, 2L)
        );

        // Self-reference A -> A
        assertTrue(KnowledgePointTreeRules.wouldCreatePrerequisiteCycle(1L, List.of(1L), edges));
        // Direct cycle A -> B (while B -> A)
        assertTrue(KnowledgePointTreeRules.wouldCreatePrerequisiteCycle(1L, List.of(2L), edges));
        // Indirect 3-hop cycle A -> C (while C -> B -> A)
        assertTrue(KnowledgePointTreeRules.wouldCreatePrerequisiteCycle(1L, List.of(3L), edges));
        // Acyclic DAG diamond: D(4) requires A(1) and C(3)
        assertFalse(KnowledgePointTreeRules.wouldCreatePrerequisiteCycle(4L, List.of(1L, 3L), edges));
        // Replacing C's prerequisites with empty breaks chain cleanly
        assertFalse(KnowledgePointTreeRules.wouldCreatePrerequisiteCycle(3L, List.of(), edges));
    }

    @Test
    void buildsFullPathReordersSiblingsAndNormalizesNames() {
        KnowledgePoint ch1 = node(1L, null, "CHAPTER", "第一章 数据库基础", 0);
        KnowledgePoint ch2 = node(2L, 1L, "CHAPTER", "SQL 入门", 0);
        KnowledgePoint p3 = node(3L, 2L, "POINT", "SELECT 查询", 0);
        Map<Long, KnowledgePoint> byId = Map.of(1L, ch1, 2L, ch2, 3L, p3);

        assertEquals("第一章 数据库基础", KnowledgePointTreeRules.buildFullPath(1L, byId));
        assertEquals("第一章 数据库基础 / SQL 入门 / SELECT 查询", KnowledgePointTreeRules.buildFullPath(3L, byId));

        assertEquals("select 查询", KnowledgePointTreeRules.normalizeNameKey("  SELECT 查询  "));

        assertEquals(List.of(20L, 10L, 30L), KnowledgePointTreeRules.reorderSiblings(List.of(10L, 20L, 30L), 20L, 0));
        assertEquals(List.of(10L, 30L, 20L), KnowledgePointTreeRules.reorderSiblings(List.of(10L, 20L, 30L), 20L, 5));
        assertEquals(List.of(10L, 99L, 20L), KnowledgePointTreeRules.reorderSiblings(List.of(10L, 20L), 99L, 1));

        String hashA = KnowledgePointTreeRules.computeCreateRequestHash("POINT", 1L, "基础查询", null, null, "BASIC", 30, true);
        String hashB = KnowledgePointTreeRules.computeCreateRequestHash("POINT", 1L, "基础查询", null, null, "BASIC", 30, true);
        String hashC = KnowledgePointTreeRules.computeCreateRequestHash("POINT", 1L, "基础查询", null, null, "CHALLENGE", 30, true);
        assertEquals(hashA, hashB);
        assertNotEquals(hashA, hashC);
    }
}
