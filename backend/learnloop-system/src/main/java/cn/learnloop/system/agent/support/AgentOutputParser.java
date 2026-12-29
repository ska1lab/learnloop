package cn.learnloop.system.agent.support;

import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 助手 JSON 动作协议解析与严格字段/引用校验。不信任模型输出的任何额外字段或自报来源。
 */
@Component
public class AgentOutputParser {

    public static final String ERROR_UNPARSEABLE = "OUTPUT_UNPARSEABLE";
    public static final String ERROR_ACTION_INVALID = "ACTION_INVALID";
    public static final String ERROR_FIELD_INVALID = "FIELD_INVALID";
    public static final String ERROR_TITLE_INVALID = "TITLE_INVALID";
    public static final String ERROR_INSTRUCTIONS_INVALID = "INSTRUCTIONS_INVALID";
    public static final String ERROR_CITATIONS_INVALID = "CITATIONS_INVALID";
    public static final String ERROR_TOOL_INVALID = "TOOL_ARGUMENTS_INVALID";
    public static final String ERROR_FEEDBACK_INVALID = "FEEDBACK_INVALID";

    private static final Pattern SCORE_SUGGESTION_PATTERN = Pattern.compile(
            "(?i)("
                    + "\\d+(?:\\.\\d+)?\\s*分(?!钟)"
                    + "|\\d+(?:\\.\\d+)?\\s*/\\s*100"
                    + "|(?:满分|总分|得分|分数|评分|打分|给分|考分|成绩|分值)\\s*(?:为|是|[:：=])?\\s*\\d+"
                    + "|(?:建议|可以|应|应该|值得|可得|给|得|评|打)\\s*(?:给|为|是|评|打)?\\s*"
                    + "\\d+(?:\\.\\d+)?\\s*(?:分(?!钟)|/\\s*100)"
                    + "|\\bscore\\b\\s*(?:is|of|[:：=]|would\\s+be)?\\s*\\d+"
                    + "|\\b(?:grade|rating|mark)\\b\\s*(?:is|of|[:：=])?\\s*(?:\\d+|[A-F][+-]?)\\b"
                    + "|\\b[A-F][+-]?\\s*(?:等级|级)"
                    + "|(?:等级|评级)\\s*(?:为|是|[:：=])?\\s*[A-F][+-]?"
                    + ")");

    public enum ActionType {
        TOOL,
        FINAL,
        INSUFFICIENT_EVIDENCE,
        INVALID
    }

    public record ToolAction(String toolName, String query, Boolean validArguments, String errorCode) {
    }

    public record FinalAction(String title, String instructions, List<Integer> citations) {
    }

    public record FeedbackFinalAction(String feedback, List<Integer> citations) {
    }

    public record ParsedAction(ActionType type,
                               ToolAction tool,
                               FinalAction finalAction,
                               FeedbackFinalAction feedbackAction,
                               String errorCode) {
        public boolean valid() {
            return type != ActionType.INVALID;
        }
    }

    private final ObjectMapper objectMapper;

    public AgentOutputParser(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public ParsedAction parse(String raw, int evidenceCount) {
        if (raw == null || raw.isBlank()) {
            return invalid(ERROR_UNPARSEABLE);
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(raw.strip());
        } catch (RuntimeException ex) {
            return invalid(ERROR_UNPARSEABLE);
        }
        if (root == null || !root.isObject()) {
            return invalid(ERROR_UNPARSEABLE);
        }
        JsonNode actionNode = root.get("action");
        if (actionNode == null || !actionNode.isString()) {
            return invalid(ERROR_ACTION_INVALID);
        }
        String action = actionNode.asString().strip().toLowerCase(Locale.ROOT);
        return switch (action) {
            case "tool" -> parseTool(root);
            case "final" -> parseFinal(root, evidenceCount);
            case "insufficient_evidence" -> parseInsufficient(root);
            default -> invalid(ERROR_ACTION_INVALID);
        };
    }

    public ParsedAction parseFeedback(String raw, int evidenceCount) {
        if (raw == null || raw.isBlank()) {
            return invalid(ERROR_UNPARSEABLE);
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(raw.strip());
        } catch (RuntimeException ex) {
            return invalid(ERROR_UNPARSEABLE);
        }
        if (root == null || !root.isObject()) {
            return invalid(ERROR_UNPARSEABLE);
        }
        JsonNode actionNode = root.get("action");
        if (actionNode == null || !actionNode.isString()) {
            return invalid(ERROR_ACTION_INVALID);
        }
        String action = actionNode.asString().strip().toLowerCase(Locale.ROOT);
        return switch (action) {
            case "tool" -> parseTool(root);
            case "final" -> parseFeedbackFinal(root, evidenceCount);
            case "insufficient_evidence" -> parseInsufficient(root);
            default -> invalid(ERROR_ACTION_INVALID);
        };
    }

    private ParsedAction parseTool(JsonNode root) {
        if (!onlyKeys(root, Set.of("action", "tool", "arguments"))) {
            return invalidTool(null, null);
        }
        JsonNode toolNode = root.get("tool");
        String toolName = toolNode != null && toolNode.isString() ? toolNode.asString().strip() : null;
        JsonNode args = root.get("arguments");
        if (args == null || !args.isObject() || !onlyKeys(args, Set.of("query"))) {
            return invalidTool(toolName, null);
        }
        JsonNode queryNode = args.get("query");
        if (queryNode == null || !queryNode.isString()) {
            return invalidTool(toolName, null);
        }
        String query = queryNode.asString().strip();
        if (query.isEmpty() || query.length() > 500) {
            return invalidTool(toolName, query);
        }
        return new ParsedAction(ActionType.TOOL, new ToolAction(toolName, query, true, null), null, null, null);
    }

    private static ParsedAction invalidTool(String toolName, String query) {
        return new ParsedAction(ActionType.TOOL,
                new ToolAction(toolName, query, false, ERROR_TOOL_INVALID), null, null, ERROR_TOOL_INVALID);
    }

    private ParsedAction parseFinal(JsonNode root, int evidenceCount) {
        if (!onlyKeys(root, Set.of("action", "title", "instructions", "citations"))) {
            return invalid(ERROR_FIELD_INVALID);
        }
        JsonNode titleNode = root.get("title");
        JsonNode instructionsNode = root.get("instructions");
        if (titleNode == null || !titleNode.isString()) {
            return invalid(ERROR_TITLE_INVALID);
        }
        String title = titleNode.asString().strip();
        if (title.isEmpty() || title.length() > AgentDraftPolicy.MAX_TITLE_LENGTH) {
            return invalid(ERROR_TITLE_INVALID);
        }
        if (instructionsNode == null || !instructionsNode.isString()) {
            return invalid(ERROR_INSTRUCTIONS_INVALID);
        }
        String instructions = instructionsNode.asString().strip();
        if (instructions.isEmpty() || instructions.length() > AgentDraftPolicy.MAX_INSTRUCTIONS_LENGTH) {
            return invalid(ERROR_INSTRUCTIONS_INVALID);
        }
        List<Integer> citations = parseCitationNumbers(root.get("citations"), evidenceCount);
        if (citations == null) {
            return invalid(ERROR_CITATIONS_INVALID);
        }
        return new ParsedAction(ActionType.FINAL, null,
                new FinalAction(title, instructions, citations), null, null);
    }

    private ParsedAction parseFeedbackFinal(JsonNode root, int evidenceCount) {
        if (!onlyKeys(root, Set.of("action", "feedback", "citations"))) {
            return invalid(ERROR_FIELD_INVALID);
        }
        JsonNode feedbackNode = root.get("feedback");
        if (feedbackNode == null || !feedbackNode.isString()) {
            return invalid(ERROR_FEEDBACK_INVALID);
        }
        String feedback = feedbackNode.asString().strip();
        if (feedback.isEmpty() || feedback.length() > AgentDraftPolicy.MAX_INSTRUCTIONS_LENGTH) {
            return invalid(ERROR_FEEDBACK_INVALID);
        }
        if (SCORE_SUGGESTION_PATTERN.matcher(feedback).find()) {
            return invalid(ERROR_FEEDBACK_INVALID);
        }
        List<Integer> citations = parseCitationNumbers(root.get("citations"), evidenceCount);
        if (citations == null) {
            return invalid(ERROR_CITATIONS_INVALID);
        }
        return new ParsedAction(ActionType.FINAL, null, null,
                new FeedbackFinalAction(feedback, citations), null);
    }

    private static List<Integer> parseCitationNumbers(JsonNode citationsNode, int evidenceCount) {
        if (citationsNode == null || !citationsNode.isArray() || citationsNode.isEmpty()) {
            return null;
        }
        Set<Integer> citations = new LinkedHashSet<>();
        for (JsonNode item : citationsNode) {
            if (item == null || !item.isIntegralNumber() || !item.canConvertToInt()) {
                return null;
            }
            int number = item.asInt();
            if (number < 1 || number > evidenceCount) {
                return null;
            }
            citations.add(number);
        }
        if (citations.isEmpty()) {
            return null;
        }
        return new ArrayList<>(citations);
    }

    private ParsedAction parseInsufficient(JsonNode root) {
        if (!onlyKeys(root, Set.of("action"))) {
            return invalid(ERROR_FIELD_INVALID);
        }
        return new ParsedAction(ActionType.INSUFFICIENT_EVIDENCE, null, null, null, null);
    }

    private static boolean onlyKeys(JsonNode node, Set<String> allowed) {
        Iterator<String> names = node.propertyNames().iterator();
        while (names.hasNext()) {
            if (!allowed.contains(names.next())) {
                return false;
            }
        }
        return true;
    }

    private static ParsedAction invalid(String errorCode) {
        return new ParsedAction(ActionType.INVALID, null, null, null, errorCode);
    }
}
