package cn.learnloop.system.agent.plan;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

@Component
@RequiredArgsConstructor
public class PlanPayloadCodec {
    public record PayloadItem(Long id, LocalDate date, String content, int estimatedMinutes, String type,
                              Long taskId, Long pointId, boolean completed, LocalDateTime completedAt, Integer version) {
    }

    public record Payload(String goal, int dailyBudgetMinutes, LocalDate startDate, LocalDate endDate,
                          List<PayloadItem> items, boolean noAdjustment) {
    }

    public record Diff(List<Map<String, Object>> added, List<Map<String, Object>> removed,
                       List<Map<String, Object>> changed, int completedPreserved) {
    }

    private final ObjectMapper json;

    public String encode(Payload payload) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("goal", payload.goal());
        root.put("dailyBudgetMinutes", payload.dailyBudgetMinutes());
        root.put("startDate", payload.startDate() == null ? null : payload.startDate().toString());
        root.put("endDate", payload.endDate() == null ? null : payload.endDate().toString());
        List<Map<String, Object>> items = new ArrayList<>();
        if (payload.items() != null) {
            for (PayloadItem item : payload.items()) {
                items.add(itemMap(item));
            }
        }
        root.put("items", items);
        root.put("noAdjustment", payload.noAdjustment());
        return json.writeValueAsString(root);
    }

    public Map<String, Object> itemMap(PayloadItem item) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", idText(item.id()));
        row.put("date", item.date() == null ? null : item.date().toString());
        row.put("content", item.content());
        row.put("estimatedMinutes", item.estimatedMinutes());
        row.put("type", item.type());
        row.put("taskId", idText(item.taskId()));
        row.put("pointId", idText(item.pointId()));
        row.put("completed", item.completed());
        row.put("completedAt", item.completedAt() == null ? null : item.completedAt().toString());
        row.put("version", item.version());
        return row;
    }

    public Payload decode(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            JsonNode node = json.readTree(raw);
            if (node == null || !node.isObject()) {
                return null;
            }
            List<PayloadItem> items = new ArrayList<>();
            JsonNode itemsNode = node.get("items");
            if (itemsNode != null && itemsNode.isArray()) {
                for (JsonNode item : itemsNode) {
                    items.add(new PayloadItem(
                            nullableLong(item.get("id")),
                            parseDate(item.get("date")),
                            text(item.get("content")),
                            item.path("estimatedMinutes").asInt(0),
                            text(item.get("type")),
                            nullableLong(item.get("taskId")),
                            nullableLong(item.get("pointId")),
                            item.path("completed").asBoolean(false),
                            parseDateTime(item.get("completedAt")),
                            item.hasNonNull("version") ? item.get("version").asInt() : null));
                }
            }
            return new Payload(text(node.get("goal")), node.path("dailyBudgetMinutes").asInt(0),
                    parseDate(node.get("startDate")), parseDate(node.get("endDate")),
                    items, node.path("noAdjustment").asBoolean(false));
        } catch (RuntimeException ex) {
            return null;
        }
    }

    public Diff diff(List<StudyPlanItem> baseline, List<PayloadItem> proposed) {
        Map<Long, StudyPlanItem> before = new LinkedHashMap<>();
        if (baseline != null) {
            for (StudyPlanItem item : baseline) {
                before.put(item.id(), item);
            }
        }
        Set<Long> seen = new HashSet<>();
        List<Map<String, Object>> added = new ArrayList<>();
        List<Map<String, Object>> changed = new ArrayList<>();
        int preserved = 0;
        if (proposed != null) {
            for (PayloadItem item : proposed) {
                if (item.id() != null && before.containsKey(item.id())) {
                    seen.add(item.id());
                    StudyPlanItem old = before.get(item.id());
                    if (old.completed()) {
                        preserved++;
                    }
                    Map<String, Object> beforeMap = baselineMap(old);
                    Map<String, Object> afterMap = payloadMap(item);
                    if (!beforeMap.equals(afterMap)) {
                        Map<String, Object> change = new LinkedHashMap<>();
                        change.put("id", item.id().toString());
                        change.put("before", beforeMap);
                        change.put("after", afterMap);
                        changed.add(change);
                    }
                } else {
                    added.add(payloadMap(item));
                }
            }
        }
        List<Map<String, Object>> removed = new ArrayList<>();
        for (StudyPlanItem old : before.values()) {
            if (!seen.contains(old.id())) {
                removed.add(baselineMap(old));
            }
        }
        return new Diff(added, removed, changed, preserved);
    }

    public String encodeDiff(Diff diff) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("added", diff.added());
        root.put("removed", diff.removed());
        root.put("changed", diff.changed());
        root.put("completedPreserved", diff.completedPreserved());
        return json.writeValueAsString(root);
    }

    public Object parseJson(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return json.readValue(raw, Object.class);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    public String writeJson(Object value) {
        return json.writeValueAsString(value);
    }

    private static Map<String, Object> baselineMap(StudyPlanItem item) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", idText(item.id()));
        row.put("date", item.itemDate().toString());
        row.put("content", item.content());
        row.put("estimatedMinutes", item.estimatedMinutes());
        row.put("type", item.itemType());
        row.put("taskId", idText(item.taskId()));
        row.put("pointId", idText(item.pointId()));
        row.put("completed", item.completed());
        return row;
    }

    private static Map<String, Object> payloadMap(PayloadItem item) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", idText(item.id()));
        row.put("date", item.date() == null ? null : item.date().toString());
        row.put("content", item.content());
        row.put("estimatedMinutes", item.estimatedMinutes());
        row.put("type", item.type());
        row.put("taskId", idText(item.taskId()));
        row.put("pointId", idText(item.pointId()));
        row.put("completed", item.completed());
        return row;
    }

    private static String idText(Long id) {
        return id == null ? null : String.valueOf(id);
    }

    private static String text(JsonNode node) {
        return node == null || node.isNull() ? null : node.asString();
    }

    private static Long nullableLong(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isIntegralNumber()) {
            return node.asLong();
        }
        if (node.isString()) {
            try {
                String text = node.asString();
                return text.isBlank() ? null : Long.parseLong(text);
            } catch (NumberFormatException ex) {
                return null;
            }
        }
        return null;
    }

    private static LocalDate parseDate(JsonNode node) {
        String text = text(node);
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(text);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static LocalDateTime parseDateTime(JsonNode node) {
        String text = text(node);
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return LocalDateTime.parse(text);
        } catch (RuntimeException ex) {
            return null;
        }
    }
}
