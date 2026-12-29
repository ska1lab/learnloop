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

    public record ParsedAction(ActionType type,
                               ToolAction tool,
                               FinalAction finalAction,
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

    private ParsedAction parseTool(JsonNode root) {
        if (!onlyKeys(root, Set.of("action", "tool", "arguments"))) {
            return new ParsedAction(ActionType.TOOL,
                    new ToolAction(null, null, false, ERROR_TOOL_INVALID), null, ERROR_TOOL_INVALID);
        }
        JsonNode toolNode = root.get("tool");
        String toolName = toolNode != null && toolNode.isString() ? toolNode.asString().strip() : null;
        JsonNode args = root.get("arguments");
        if (args == null || !args.isObject() || !onlyKeys(args, Set.of("query"))) {
            return new ParsedAction(ActionType.TOOL,
                    new ToolAction(toolName, null, false, ERROR_TOOL_INVALID), null, ERROR_TOOL_INVALID);
        }
        JsonNode queryNode = args.get("query");
        if (queryNode == null || !queryNode.isString()) {
            return new ParsedAction(ActionType.TOOL,
                    new ToolAction(toolName, null, false, ERROR_TOOL_INVALID), null, ERROR_TOOL_INVALID);
        }
        String query = queryNode.asString().strip();
        if (query.isEmpty() || query.length() > 500) {
            return new ParsedAction(ActionType.TOOL,
                    new ToolAction(toolName, query, false, ERROR_TOOL_INVALID), null, ERROR_TOOL_INVALID);
        }
        return new ParsedAction(ActionType.TOOL, new ToolAction(toolName, query, true, null), null, null);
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
        if (title.isEmpty() || title.length() > 200) {
            return invalid(ERROR_TITLE_INVALID);
        }
        if (instructionsNode == null || !instructionsNode.isString()) {
            return invalid(ERROR_INSTRUCTIONS_INVALID);
        }
        String instructions = instructionsNode.asString().strip();
        if (instructions.isEmpty() || instructions.length() > 5000) {
            return invalid(ERROR_INSTRUCTIONS_INVALID);
        }
        JsonNode citationsNode = root.get("citations");
        if (citationsNode == null || !citationsNode.isArray() || citationsNode.isEmpty()) {
            return invalid(ERROR_CITATIONS_INVALID);
        }
        Set<Integer> citations = new LinkedHashSet<>();
        for (JsonNode item : citationsNode) {
            if (item == null || !item.isIntegralNumber() || !item.canConvertToInt()) {
                return invalid(ERROR_CITATIONS_INVALID);
            }
            int number = item.asInt();
            if (number < 1 || number > evidenceCount) {
                return invalid(ERROR_CITATIONS_INVALID);
            }
            citations.add(number);
        }
        if (citations.isEmpty()) {
            return invalid(ERROR_CITATIONS_INVALID);
        }
        return new ParsedAction(ActionType.FINAL, null,
                new FinalAction(title, instructions, new ArrayList<>(citations)), null);
    }

    private ParsedAction parseInsufficient(JsonNode root) {
        if (!onlyKeys(root, Set.of("action"))) {
            return invalid(ERROR_FIELD_INVALID);
        }
        return new ParsedAction(ActionType.INSUFFICIENT_EVIDENCE, null, null, null);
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
        return new ParsedAction(ActionType.INVALID, null, null, errorCode);
    }
}
