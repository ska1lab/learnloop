package cn.learnloop.system.course;

import cn.learnloop.system.course.domain.bo.CourseVersionBO;
import cn.learnloop.system.course.domain.bo.CreateCourseBO;
import cn.learnloop.system.course.domain.bo.UpdateCourseBO;
import cn.learnloop.system.course.domain.enums.CourseCoverKey;
import cn.learnloop.system.course.domain.vo.CourseAllowedActionsVO;
import cn.learnloop.system.course.service.lifecycle.CourseRules;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 课程领域纯规则与 Jackson 3 反序列化契约单元测试。
 */
class CourseRulesTest {

    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    @Test
    void generateCourseNoUsesPrefixYearAndUnambiguousAlphabet() {
        Set<Character> forbidden = Set.of('0', 'O', '1', 'I', 'L');
        for (int i = 0; i < 100; i++) {
            String no = CourseRules.generateCourseNo(2026);
            assertTrue(no.matches("^LL-2026[2-9A-HJ-KM-NP-Z]{6}$"), "unexpected courseNo: " + no);
            for (int j = 7; j < no.length(); j++) {
                assertFalse(forbidden.contains(no.charAt(j)), "forbidden char in " + no);
            }
        }
    }

    @Test
    void dateReminderUsesBeijingMidnightBoundary() {
        // 2026-08-31T15:59:59Z == 2026-08-31 23:59:59 Asia/Shanghai
        Clock beforeBeijingMidnight = Clock.fixed(Instant.parse("2026-08-31T15:59:59Z"), ZoneOffset.UTC);
        // 2026-08-31T16:00:00Z == 2026-09-01 00:00:00 Asia/Shanghai
        Clock atBeijingMidnight = Clock.fixed(Instant.parse("2026-08-31T16:00:00Z"), ZoneOffset.UTC);
        // 2026-09-01T16:00:00Z == 2026-09-02 00:00:00 Asia/Shanghai
        Clock nextDayBeijing = Clock.fixed(Instant.parse("2026-09-01T16:00:00Z"), ZoneOffset.UTC);

        LocalDate sep1 = LocalDate.of(2026, 9, 1);

        assertNull(CourseRules.computeDateReminder("PREPARING", sep1, null, beforeBeijingMidnight));
        assertEquals("READY_TO_OPEN", CourseRules.computeDateReminder("PREPARING", sep1, null, atBeijingMidnight));
        assertNull(CourseRules.computeDateReminder("PREPARING", null, null, atBeijingMidnight));

        assertNull(CourseRules.computeDateReminder("ONGOING", null, sep1, atBeijingMidnight));
        assertEquals("PAST_END_DATE", CourseRules.computeDateReminder("ONGOING", null, sep1, nextDayBeijing));
        assertNull(CourseRules.computeDateReminder("ARCHIVED", sep1, sep1, nextDayBeijing));
    }

    @Test
    void allowedActionsMatchOwnerRoleAndStatusMatrix() {
        assertEquals(new CourseAllowedActionsVO(true, true, false, false, true),
                CourseRules.computeAllowedActions("PREPARING", true));
        assertEquals(new CourseAllowedActionsVO(true, false, true, false, false),
                CourseRules.computeAllowedActions("ONGOING", true));
        assertEquals(new CourseAllowedActionsVO(false, false, false, true, false),
                CourseRules.computeAllowedActions("ARCHIVED", true));
        assertEquals(new CourseAllowedActionsVO(false, false, false, false, false),
                CourseRules.computeAllowedActions("PREPARING", false));
        assertEquals(new CourseAllowedActionsVO(false, false, false, false, false),
                CourseRules.computeAllowedActions("ONGOING", false));
        assertEquals(new CourseAllowedActionsVO(false, false, false, false, false),
                CourseRules.computeAllowedActions("ARCHIVED", false));
    }

    @Test
    void idempotencyKeyValidationEnforcesVisibleAsciiAndLength() {
        assertTrue(CourseRules.isValidIdempotencyKey("req-2026_abc!~"));
        assertTrue(CourseRules.isValidIdempotencyKey("a".repeat(128)));
        assertFalse(CourseRules.isValidIdempotencyKey(""));
        assertFalse(CourseRules.isValidIdempotencyKey(null));
        assertFalse(CourseRules.isValidIdempotencyKey("has space"));
        assertFalse(CourseRules.isValidIdempotencyKey("中文键"));
        assertFalse(CourseRules.isValidIdempotencyKey("a".repeat(129)));
    }

    @Test
    void createRequestHashNormalizesWhitespaceAndDefaultCover() {
        String h1 = CourseRules.computeCreateRequestHash(
                " 数据结构 ", " 计科2301 ", 2026, "FIRST", "  ", null, null,
                LocalDate.of(2026, 9, 1), LocalDate.of(2027, 1, 10));
        String h2 = CourseRules.computeCreateRequestHash(
                "数据结构", "计科2301", 2026, "FIRST", null, "", CourseCoverKey.DEFAULT,
                LocalDate.of(2026, 9, 1), LocalDate.of(2027, 1, 10));
        String h3 = CourseRules.computeCreateRequestHash(
                "数据结构", "计科2302", 2026, "FIRST", null, null, CourseCoverKey.DEFAULT,
                LocalDate.of(2026, 9, 1), LocalDate.of(2027, 1, 10));
        assertEquals(h1, h2);
        assertEquals(64, h1.length());
        assertNotEquals(h1, h3);
    }

    @Test
    void escapeLikePatternEscapesWildcardsAndBackslash() {
        assertNull(CourseRules.escapeLikePattern("   "));
        assertEquals("%100\\%\\_a\\\\b%", CourseRules.escapeLikePattern(" 100%_A\\b "));
    }

    @Test
    void jackson3RejectsUnknownFieldsOnCreateAndVersionBO() {
        CreateCourseBO create = objectMapper.readValue(
                "{\"name\":\"A\",\"className\":\"B\",\"academicYear\":2026,\"term\":\"FIRST\",\"courseNo\":\"LL-FAKE\"}",
                CreateCourseBO.class);
        assertTrue(create.hasUnknownFields());

        CreateCourseBO createUnknownProp = objectMapper.readValue(
                "{\"name\":\"A\",\"className\":\"B\",\"academicYear\":2026,\"term\":\"FIRST\",\"unknownFields\":[\"x\"]}",
                CreateCourseBO.class);
        assertTrue(createUnknownProp.hasUnknownFields());

        CourseVersionBO version = objectMapper.readValue(
                "{\"version\":1,\"status\":\"ONGOING\"}",
                CourseVersionBO.class);
        assertTrue(version.hasUnknownFields());
    }

    @Test
    void jackson3PreservesPatchThreeStateSemanticsAndRejectsForbiddenFields() {
        UpdateCourseBO bo = objectMapper.readValue(
                "{\"version\":2,\"description\":null,\"objective\":\"掌握图论\",\"startDate\":null}",
                UpdateCourseBO.class);
        assertFalse(bo.hasUnknownFields());
        assertEquals(2, bo.getVersion());
        assertFalse(bo.isNamePresent());
        assertFalse(bo.isClassNamePresent());
        assertFalse(bo.isAcademicYearPresent());
        assertFalse(bo.isTermPresent());
        assertFalse(bo.isCoverKeyPresent());
        assertFalse(bo.isEndDatePresent());
        assertTrue(bo.isDescriptionPresent());
        assertNull(bo.getDescription());
        assertTrue(bo.isObjectivePresent());
        assertEquals("掌握图论", bo.getObjective());
        assertTrue(bo.isStartDatePresent());
        assertNull(bo.getStartDate());

        for (String forbidden : Set.of("ownerUserId", "status", "courseNo", "id", "deleted", "unknownFields", "namePresent")) {
            UpdateCourseBO bad = objectMapper.readValue(
                    "{\"version\":1,\"" + forbidden + "\":\"x\"}",
                    UpdateCourseBO.class);
            assertTrue(bad.hasUnknownFields(), "expected unknown field captured for: " + forbidden);
        }
    }
}
