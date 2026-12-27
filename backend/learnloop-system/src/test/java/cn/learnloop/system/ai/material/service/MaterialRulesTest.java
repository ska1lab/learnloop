package cn.learnloop.system.ai.material.service;

import cn.learnloop.system.ai.material.domain.entity.CourseMaterialVersion;
import cn.learnloop.system.ai.material.domain.enums.MaterialHiddenContentStatus;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MaterialRulesTest {

    private static final String SHA = "a".repeat(64);

    @Test
    void uploadHashCanonicalizesIdsWhitespaceAndBlankDescription() {
        String first = MaterialRules.computeUploadRequestHash(
                SHA, " lecture.pdf ", " 第一章 ", "  ", "COURSEWARE", List.of(3L, 1L, 2L));
        String reordered = MaterialRules.computeUploadRequestHash(
                SHA, "lecture.pdf", "第一章", null, "COURSEWARE", List.of(1L, 2L, 3L, 2L));
        assertEquals(first, reordered);
        assertEquals(64, first.length());
        assertTrue(first.matches("[0-9a-f]{64}"));

        assertNotEquals(first, MaterialRules.computeUploadRequestHash(
                SHA, "lecture.pdf", "第一章", null, "HANDOUT", List.of(1L, 2L, 3L)));
        assertNotEquals(first, MaterialRules.computeUploadRequestHash(
                SHA, "lecture.pdf", "第一章", null, "COURSEWARE", List.of(1L, 2L)));
        assertNotEquals(first, MaterialRules.computeUploadRequestHash(
                "b".repeat(64), "lecture.pdf", "第一章", null, "COURSEWARE", List.of(1L, 2L, 3L)));
        assertNotEquals(first, MaterialRules.computeReplaceRequestHash(
                SHA, "lecture.pdf", 1L, 1));
    }

    @Test
    void replaceHashDependsOnMaterialIdVersionAndFileName() {
        String base = MaterialRules.computeReplaceRequestHash(SHA, "new.pdf", 10L, 2);
        assertEquals(base, MaterialRules.computeReplaceRequestHash(SHA, " new.pdf ", 10L, 2));
        assertNotEquals(base, MaterialRules.computeReplaceRequestHash(SHA, "new.pdf", 11L, 2));
        assertNotEquals(base, MaterialRules.computeReplaceRequestHash(SHA, "new.pdf", 10L, 3));
        assertNotEquals(base, MaterialRules.computeReplaceRequestHash(SHA, "other.pdf", 10L, 2));
        assertNotEquals(base, MaterialRules.computeReplaceRequestHash("c".repeat(64), "new.pdf", 10L, 2));
    }

    @Test
    void parseRangeReturnsFullWhenHeaderAbsent() {
        MaterialRules.RangeResult result = MaterialRules.parseRange(null, 100);
        assertEquals(200, result.status());
        assertEquals(0, result.start());
        assertEquals(99, result.end());
        assertTrue(result.satisfiable());
        assertFalse(result.partial());

        MaterialRules.RangeResult blank = MaterialRules.parseRange("   ", 100);
        assertEquals(200, blank.status());
        assertEquals(99, blank.end());
    }

    @Test
    void parseRangeSupportsSingleClosedOpenAndSuffixRanges() {
        MaterialRules.RangeResult closed = MaterialRules.parseRange("bytes=10-19", 100);
        assertEquals(206, closed.status());
        assertEquals(10, closed.start());
        assertEquals(19, closed.end());
        assertTrue(closed.partial());

        MaterialRules.RangeResult open = MaterialRules.parseRange("BYTES=90-", 100);
        assertEquals(206, open.status());
        assertEquals(90, open.start());
        assertEquals(99, open.end());

        MaterialRules.RangeResult suffix = MaterialRules.parseRange("bytes=-5", 100);
        assertEquals(206, suffix.status());
        assertEquals(95, suffix.start());
        assertEquals(99, suffix.end());

        MaterialRules.RangeResult suffixLargerThanFile = MaterialRules.parseRange("bytes=-500", 100);
        assertEquals(206, suffixLargerThanFile.status());
        assertEquals(0, suffixLargerThanFile.start());
        assertEquals(99, suffixLargerThanFile.end());

        MaterialRules.RangeResult clamped = MaterialRules.parseRange("bytes=95-1000", 100);
        assertEquals(206, clamped.status());
        assertEquals(95, clamped.start());
        assertEquals(99, clamped.end());

        MaterialRules.RangeResult singleByte = MaterialRules.parseRange("bytes=0-0", 100);
        assertEquals(206, singleByte.status());
        assertEquals(0, singleByte.start());
        assertEquals(0, singleByte.end());
    }

    @Test
    void parseRangeRejectsInvalidUnsatisfiableOrMultiRange() {
        for (String header : List.of(
                "bytes=",
                "bytes=-",
                "bytes=0-1,3-4",
                "bytes=100-",
                "bytes=101-200",
                "bytes=10-5",
                "bytes=-0",
                "bytes=abc-def",
                "bytes=+1-2",
                "bytes=0-1-2",
                "items=0-10",
                "bytes=" + "9".repeat(20) + "-")) {
            MaterialRules.RangeResult result = MaterialRules.parseRange(header, 100);
            assertEquals(416, result.status(), "header should be rejected: " + header);
            assertFalse(result.satisfiable());
        }
        assertEquals(416, MaterialRules.parseRange(null, 0).status());
        assertEquals(416, MaterialRules.parseRange("bytes=0-0", 0).status());
        assertEquals(416, MaterialRules.parseRange("bytes=0-0", -3).status());
    }

    @Test
    void contentDispositionProvidesSafeAsciiFallbackAndRfc5987Name() {
        String plain = MaterialRules.contentDisposition("report.pdf");
        assertEquals("attachment; filename=\"report.pdf\"; filename*=UTF-8''report.pdf", plain);

        String chinese = MaterialRules.contentDisposition("课件 第1章.pdf");
        assertTrue(chinese.startsWith("attachment; filename=\""));
        assertTrue(chinese.contains("filename*=UTF-8''"));
        assertTrue(chinese.contains("%E8%AF%BE%E4%BB%B6"));
        assertTrue(chinese.contains("%20%E7%AC%AC1%E7%AB%A0.pdf"));
        assertFalse(chinese.contains("课件"));

        String injected = MaterialRules.contentDisposition("a\"b\r\nc\\d%e.pdf");
        assertFalse(injected.contains("\r"));
        assertFalse(injected.contains("\n"));
        assertFalse(injected.contains("a\"b"));
        assertTrue(injected.contains("filename=\"a_b__c_d_e.pdf\""));
        assertTrue(injected.contains("%0D%0A"));
        assertTrue(injected.contains("%22"));
        assertTrue(injected.contains("%5C"));
        assertTrue(injected.contains("%25"));

        assertEquals("attachment; filename=\"material\"; filename*=UTF-8''", MaterialRules.contentDisposition(null));
        assertEquals("attachment; filename=\"material\"; filename*=UTF-8''", MaterialRules.contentDisposition("   "));
        assertEquals("attachment; filename=\"material\"; filename*=UTF-8''..", MaterialRules.contentDisposition(" .. "));
    }

    @Test
    void sanitizeFailureReasonTrimsControlsAndLimitsLength() {
        assertEquals("failed to parse", MaterialRules.sanitizeFailureReason("  failed\tto\nparse\r\n "));
        assertNull(MaterialRules.sanitizeFailureReason(null));
        assertNull(MaterialRules.sanitizeFailureReason(" \r\n "));
        String longReason = "x".repeat(800);
        String sanitized = MaterialRules.sanitizeFailureReason(longReason);
        assertEquals(MaterialRules.MAX_FAILURE_REASON_LENGTH, sanitized.length());
        assertEquals(500, sanitized.length());
    }

    @Test
    void onlyClearOrConfirmedHiddenVersionsAreOpenableToStudents() {
        assertFalse(MaterialVersionGuard.isOpenableForStudents(null));

        CourseMaterialVersion clear = new CourseMaterialVersion();
        clear.setHiddenContentStatus(MaterialHiddenContentStatus.CLEAR.name());
        assertTrue(MaterialVersionGuard.isOpenableForStudents(clear));

        CourseMaterialVersion hiddenUnconfirmed = new CourseMaterialVersion();
        hiddenUnconfirmed.setHiddenContentStatus(MaterialHiddenContentStatus.HIDDEN_DETECTED.name());
        assertFalse(MaterialVersionGuard.isOpenableForStudents(hiddenUnconfirmed));

        CourseMaterialVersion hiddenConfirmed = new CourseMaterialVersion();
        hiddenConfirmed.setHiddenContentStatus(MaterialHiddenContentStatus.HIDDEN_DETECTED.name());
        hiddenConfirmed.setHiddenConfirmedBy(7L);
        hiddenConfirmed.setHiddenConfirmedAt(LocalDateTime.of(2026, 12, 27, 0, 0));
        assertTrue(MaterialVersionGuard.isOpenableForStudents(hiddenConfirmed));

        CourseMaterialVersion indeterminate = new CourseMaterialVersion();
        indeterminate.setHiddenContentStatus(MaterialHiddenContentStatus.INDETERMINATE.name());
        indeterminate.setHiddenConfirmedBy(7L);
        indeterminate.setHiddenConfirmedAt(LocalDateTime.of(2026, 12, 27, 0, 0));
        assertFalse(MaterialVersionGuard.isOpenableForStudents(indeterminate));
    }

    @Test
    void trimToNullStripsAndBlankBecomesNull() {
        assertNull(MaterialRules.trimToNull(null));
        assertNull(MaterialRules.trimToNull("   "));
        assertEquals("abc", MaterialRules.trimToNull("  abc  "));
    }
}
