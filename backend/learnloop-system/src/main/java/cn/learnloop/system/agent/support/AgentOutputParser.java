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
    public static final String ERROR_CITATIONS_MISSING = "CITATIONS_MISSING";
    public static final String ERROR_CITATIONS_INVALID = "CITATIONS_INVALID";
    public static final String ERROR_TOOL_INVALID = "TOOL_ARGUMENTS_INVALID";
    public static final String ERROR_FEEDBACK_INVALID = "FEEDBACK_INVALID";
    public static final String ERROR_PLAN_INVALID = "PLAN_INVALID";
    public static final String ERROR_SUMMARY_INVALID = "SUMMARY_INVALID";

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

    public record PlanItemAction(Long id, java.time.LocalDate date, String content, int estimatedMinutes,
                                 String type, Long taskId, Long pointId) {
    }

    public record PlanResult(String action, ToolAction tool, String reason, boolean noAdjustment,
                             List<PlanItemAction> items, String errorCode) {
        public boolean valid() {
            return !"invalid".equals(action);
        }
    }

    public record SummaryResult(String action, String summary, String errorCode) {
        public boolean valid() {
            return !"invalid".equals(action);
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

    public PlanResult parsePlan(String raw) {
        if (raw == null || raw.isBlank()) {
            return invalidPlan(ERROR_UNPARSEABLE);
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(raw.strip());
        } catch (RuntimeException ex) {
            return invalidPlan(ERROR_UNPARSEABLE);
        }
        if (root == null || !root.isObject()) {
            return invalidPlan(ERROR_UNPARSEABLE);
        }
        JsonNode actionNode = root.get("action");
        if (actionNode == null || !actionNode.isString()) {
            return invalidPlan(ERROR_ACTION_INVALID);
        }
        String action = actionNode.asString().strip().toLowerCase(Locale.ROOT);
        return switch (action) {
            case "tool" -> {
                ParsedAction parsed = parseTool(root);
                yield new PlanResult("tool", parsed.tool(), null, false, List.of(), parsed.errorCode());
            }
            case "plan" -> parsePlanFinal(root);
            case "insufficient_evidence" -> onlyKeys(root, Set.of("action"))
                    ? new PlanResult("insufficient", null, null, false, List.of(), null)
                    : invalidPlan(ERROR_FIELD_INVALID);
            default -> invalidPlan(ERROR_ACTION_INVALID);
        };
    }

    private PlanResult parsePlanFinal(JsonNode root) {
        if (!onlyKeys(root, Set.of("action", "reason", "noAdjustment", "items"))) {
            return invalidPlan(ERROR_FIELD_INVALID);
        }
        JsonNode reasonNode = root.get("reason");
        if (reasonNode == null || !reasonNode.isString()) {
            return invalidPlan(ERROR_PLAN_INVALID);
        }
        String reason = reasonNode.asString().strip();
        if (reason.isEmpty() || reason.length() > 1000) {
            return invalidPlan(ERROR_PLAN_INVALID);
        }
        boolean noAdjustment = false;
        JsonNode noAdjustmentNode = root.get("noAdjustment");
        if (noAdjustmentNode != null) {
            if (!noAdjustmentNode.isBoolean()) {
                return invalidPlan(ERROR_PLAN_INVALID);
            }
            noAdjustment = noAdjustmentNode.asBoolean();
        }
        JsonNode itemsNode = root.get("items");
        if (noAdjustment) {
            if (itemsNode != null && (!itemsNode.isArray() || !itemsNode.isEmpty())) {
                return invalidPlan(ERROR_PLAN_INVALID);
            }
            return new PlanResult("plan", null, reason, true, List.of(), null);
        }
        if (itemsNode == null || !itemsNode.isArray() || itemsNode.isEmpty() || itemsNode.size() > 50) {
            return invalidPlan(ERROR_PLAN_INVALID);
        }
        List<PlanItemAction> items = new ArrayList<>();
        for (JsonNode node : itemsNode) {
            PlanItemAction item = parsePlanItem(node);
            if (item == null) {
                return invalidPlan(ERROR_PLAN_INVALID);
            }
            items.add(item);
        }
        return new PlanResult("plan", null, reason, false, items, null);
    }

    private PlanItemAction parsePlanItem(JsonNode node) {
        if (node == null || !node.isObject()
                || !onlyKeys(node, Set.of("id", "date", "content", "estimatedMinutes", "type", "taskId", "pointId"))) {
            return null;
        }
        Long id = optionalPositiveLong(node.get("id"));
        if (node.has("id") && id == null) {
            return null;
        }
        JsonNode dateNode = node.get("date");
        JsonNode contentNode = node.get("content");
        JsonNode minutesNode = node.get("estimatedMinutes");
        JsonNode typeNode = node.get("type");
        if (dateNode == null || !dateNode.isString()
                || contentNode == null || !contentNode.isString()
                || minutesNode == null || !minutesNode.isIntegralNumber() || !minutesNode.canConvertToInt()
                || typeNode == null || !typeNode.isString()) {
            return null;
        }
        String content = contentNode.asString().strip();
        if (content.isEmpty() || content.length() > 500) {
            return null;
        }
        int minutes = minutesNode.asInt();
        if (minutes < 1 || minutes > 1440) {
            return null;
        }
        java.time.LocalDate date;
        try {
            date = java.time.LocalDate.parse(dateNode.asString().strip());
        } catch (RuntimeException ex) {
            return null;
        }
        String type = typeNode.asString().strip();
        Long taskId = optionalPositiveLong(node.get("taskId"));
        Long pointId = optionalPositiveLong(node.get("pointId"));
        if (node.has("taskId") && taskId == null) {
            return null;
        }
        if (node.has("pointId") && pointId == null) {
            return null;
        }
        if ("TASK".equals(type)) {
            if (taskId == null || pointId != null) {
                return null;
            }
        } else if ("POINT".equals(type)) {
            if (pointId == null || taskId != null) {
                return null;
            }
        } else {
            return null;
        }
        return new PlanItemAction(id, date, content, minutes, type, taskId, pointId);
    }

    private static Long optionalPositiveLong(JsonNode node) {
        if (node == null) {
            return null;
        }
        if (!node.isIntegralNumber() || !node.canConvertToLong()) {
            return null;
        }
        long value = node.asLong();
        return value > 0 ? value : null;
    }

    private static PlanResult invalidPlan(String errorCode) {
        return new PlanResult("invalid", null, null, false, List.of(), errorCode);
    }

    public SummaryResult parseSummary(String raw) {
        if (raw == null || raw.isBlank()) {
            return invalidSummary(ERROR_UNPARSEABLE);
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(raw.strip());
        } catch (RuntimeException ex) {
            return invalidSummary(ERROR_UNPARSEABLE);
        }
        if (root == null || !root.isObject()) {
            return invalidSummary(ERROR_UNPARSEABLE);
        }
        JsonNode actionNode = root.get("action");
        if (actionNode == null || !actionNode.isString()) {
            return invalidSummary(ERROR_ACTION_INVALID);
        }
        String action = actionNode.asString().strip().toLowerCase(Locale.ROOT);
        if (!"final".equals(action)) {
            return invalidSummary(ERROR_ACTION_INVALID);
        }
        if (!onlyKeys(root, Set.of("action", "summary"))) {
            return invalidSummary(ERROR_FIELD_INVALID);
        }
        JsonNode summaryNode = root.get("summary");
        if (summaryNode == null || !summaryNode.isString()) {
            return invalidSummary(ERROR_SUMMARY_INVALID);
        }
        String summary = summaryNode.asString().strip();
        if (summary.isEmpty() || summary.length() > AgentDraftPolicy.MAX_INSTRUCTIONS_LENGTH) {
            return invalidSummary(ERROR_SUMMARY_INVALID);
        }
        return new SummaryResult("final", summary, null);
    }

    private static SummaryResult invalidSummary(String errorCode) {
        return new SummaryResult("invalid", null, errorCode);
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
        if (!root.has("citations")) {
            return invalid(ERROR_CITATIONS_MISSING);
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
