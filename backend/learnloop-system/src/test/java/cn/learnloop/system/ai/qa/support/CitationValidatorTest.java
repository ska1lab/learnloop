package cn.learnloop.system.ai.qa.support;

import cn.learnloop.system.ai.qa.domain.enums.QaBusinessResult;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CitationValidatorTest {

    private final CitationValidator validator = new CitationValidator(JsonMapper.builder().build());

    @Test
    void acceptsAnsweredWithUniqueDeduplicatedInRangeCitations() {
        CitationValidator.ValidationResult result = validator.validate(
                "{\"result\":\"ANSWERED\",\"answer\":\"TCP 提供可靠传输[1]，拥塞控制见 [2]，再次引用[1]。\"}", 3);

        assertTrue(result.valid());
        assertEquals(QaBusinessResult.ANSWERED, result.result());
        assertEquals(List.of(1, 2), result.citationNumbers());
        assertTrue(result.answerText().contains("[1]"));
    }

    @Test
    void acceptsPartiallyAnsweredAndInsufficientEvidenceEvenWithoutCitations() {
        CitationValidator.ValidationResult partial = validator.validate(
                "{\"result\":\"PARTIALLY_ANSWERED\",\"answer\":\"仅覆盖部分问题[2]。\"}", 2);
        assertTrue(partial.valid());
        assertEquals(QaBusinessResult.PARTIALLY_ANSWERED, partial.result());
        assertEquals(List.of(2), partial.citationNumbers());

        CitationValidator.ValidationResult insufficient = validator.validate(
                "{\"result\":\"INSUFFICIENT_EVIDENCE\",\"answer\":\"模型或资料不足\"}", 2);
        assertTrue(insufficient.valid());
        assertEquals(QaBusinessResult.INSUFFICIENT_EVIDENCE, insufficient.result());
        assertEquals(List.of(), insufficient.citationNumbers());
        assertEquals("当前课程资料依据不足", insufficient.answerText());
    }

    @Test
    void rejectsMissingOutOfRangeZeroNegativeAndGarbageCitations() {
        for (String answer : List.of(
                "没有引用的实质性回答",
                "未知编号[4]",
                "零编号[0]",
                "负编号[-1]",
                "越界[999]")) {
            CitationValidator.ValidationResult result = validator.validate(
                    "{\"result\":\"ANSWERED\",\"answer\":\"" + answer + "\"}", 3);
            assertFalse(result.valid(), answer);
        }
    }

    @Test
    void rejectsMalformedJsonUnknownResultBlankAnswerAndNonObject() {
        assertFalse(validator.validate("not json", 3).valid());
        assertFalse(validator.validate("[]", 3).valid());
        assertFalse(validator.validate("{\"result\":\"MAYBE\",\"answer\":\"x[1]\"}", 3).valid());
        assertFalse(validator.validate("{\"result\":\"ANSWERED\",\"answer\":\"   \"}", 3).valid());
        assertFalse(validator.validate("{\"result\":\"ANSWERED\"}", 3).valid());
    }

    @Test
    void ignoresSelfReportedPositionsAndLinksAndOnlyKeepsCitationNumbers() {
        CitationValidator.ValidationResult result = validator.validate(
                "{\"result\":\"ANSWERED\",\"answer\":\"回答[1] 见 http://evil.example\","
                        + "\"locations\":[{\"page\":99}],\"links\":[\"http://evil.example\"]}", 2);
        assertTrue(result.valid());
        assertEquals(List.of(1), result.citationNumbers());
        assertFalse(result.answerText().contains("locations"));
    }
}
