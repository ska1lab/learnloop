package cn.learnloop.system.ai.qa.support;

import cn.learnloop.system.ai.qa.domain.enums.QaBusinessResult;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 回答输出解析与引用编号校验：仅信任正文中的 [n] 编号并映射到本轮证据，忽略模型自报位置/链接。
 * 校验失败不交付正文，由调用方决定是否使用原证据修正一次。
 */
@Component
public class CitationValidator {

    public static final String INSUFFICIENT_ANSWER = "当前课程资料依据不足";
    public static final String ERROR_OUTPUT_UNPARSEABLE = "OUTPUT_UNPARSEABLE";
    public static final String ERROR_RESULT_INVALID = "RESULT_INVALID";
    public static final String ERROR_ANSWER_MISSING = "ANSWER_MISSING";
    public static final String ERROR_CITATION_MISSING = "CITATION_MISSING";
    public static final String ERROR_CITATION_OUT_OF_RANGE = "CITATION_OUT_OF_RANGE";

    private static final Pattern CITATION = Pattern.compile("\\[\\s*(-?\\d+)\\s*\\]");

    private final ObjectMapper objectMapper;

    public CitationValidator(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public record ValidationResult(boolean valid,
                                   String errorCode,
                                   QaBusinessResult result,
                                   String answerText,
                                   List<Integer> citationNumbers) {

        public static ValidationResult invalid(String errorCode) {
            return new ValidationResult(false, errorCode, null, null, List.of());
        }

        public static ValidationResult valid(QaBusinessResult result, String answerText, List<Integer> citations) {
            return new ValidationResult(true, null, result, answerText, List.copyOf(citations));
        }
    }

    public ValidationResult validate(String raw, int evidenceCount) {
        if (raw == null || raw.isBlank()) {
            return ValidationResult.invalid(ERROR_OUTPUT_UNPARSEABLE);
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(raw.strip());
        } catch (RuntimeException ex) {
            return ValidationResult.invalid(ERROR_OUTPUT_UNPARSEABLE);
        }
        if (root == null || !root.isObject()) {
            return ValidationResult.invalid(ERROR_OUTPUT_UNPARSEABLE);
        }
        JsonNode resultNode = root.path("result");
        if (!resultNode.isString()) {
            return ValidationResult.invalid(ERROR_RESULT_INVALID);
        }
        QaBusinessResult result = QaBusinessResult.fromCode(resultNode.asString());
        if (result == null || (result != QaBusinessResult.ANSWERED
                && result != QaBusinessResult.PARTIALLY_ANSWERED
                && result != QaBusinessResult.INSUFFICIENT_EVIDENCE)) {
            return ValidationResult.invalid(ERROR_RESULT_INVALID);
        }
        if (result == QaBusinessResult.INSUFFICIENT_EVIDENCE) {
            return ValidationResult.valid(result, INSUFFICIENT_ANSWER, List.of());
        }
        JsonNode answerNode = root.path("answer");
        if (!answerNode.isString()) {
            return ValidationResult.invalid(ERROR_ANSWER_MISSING);
        }
        String answer = answerNode.asString().strip();
        if (answer.isEmpty()) {
            return ValidationResult.invalid(ERROR_ANSWER_MISSING);
        }
        Set<Integer> citations = new LinkedHashSet<>();
        Matcher matcher = CITATION.matcher(answer);
        while (matcher.find()) {
            int number;
            try {
                number = Integer.parseInt(matcher.group(1));
            } catch (NumberFormatException ex) {
                return ValidationResult.invalid(ERROR_CITATION_OUT_OF_RANGE);
            }
            if (number < 1 || number > evidenceCount) {
                return ValidationResult.invalid(ERROR_CITATION_OUT_OF_RANGE);
            }
            citations.add(number);
        }
        if (citations.isEmpty()) {
            return ValidationResult.invalid(ERROR_CITATION_MISSING);
        }
        return ValidationResult.valid(result, answer, new ArrayList<>(citations));
    }
}
