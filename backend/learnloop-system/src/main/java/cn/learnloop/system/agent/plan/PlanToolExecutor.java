package cn.learnloop.system.agent.plan;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.AgentErrorCodeConstants;
import cn.learnloop.system.agent.domain.enums.AgentToolName;
import cn.learnloop.system.agent.mapper.StudyPlanItemMapper;
import cn.learnloop.system.agent.mapper.StudyPlanMapper;
import cn.learnloop.system.agent.mapper.StudyPlanSourceMapper;
import cn.learnloop.system.agent.record.AuthorizedMistakeTool;
import cn.learnloop.system.agent.service.AgentCourseSwitchService;
import cn.learnloop.system.course.domain.entity.KnowledgePoint;
import cn.learnloop.system.course.mapper.KnowledgePointMapper;
import cn.learnloop.system.system.service.UtcTimeUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.util.*;

@Component
@RequiredArgsConstructor
public class PlanToolExecutor {
    private final PlanAccess access;
    private final StudyPlanSourceMapper sources;
    private final StudyPlanMapper plans;
    private final StudyPlanItemMapper items;
    private final KnowledgePointMapper points;
    private final AgentCourseSwitchService courseSwitch;
    private final ObjectMapper json;

    public record ToolResult(String jsonBody, int resultCount, int queryLength) {
    }

    public ToolResult execute(AgentToolName tool, String query, PlanRequest r, Long planId,
                              AuthorizedMistakeTool.Selection selection) {
        String q = query == null ? "" : query.strip();
        if (q.isEmpty() || q.length() > 500) {
            throw new ServiceException(cn.learnloop.common.exception.enums.GlobalErrorCodeConstants.BAD_REQUEST);
        }
        if (tool == AgentToolName.AUTHORIZED_MISTAKE_READ) {
            if (selection == null) {
                throw access.denied(r, cn.learnloop.system.course.service.access.CourseAccessService.REASON_RESOURCE_MISMATCH);
            }
            Long id;
            try {
                id = Long.parseLong(q);
            } catch (NumberFormatException ex) {
                throw access.denied(r, cn.learnloop.system.course.service.access.CourseAccessService.REASON_RESOURCE_MISMATCH);
            }
            var mistake = selection.read(id);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", id);
            row.put("title", mistake.title());
            row.put("question", mistake.question());
            row.put("wrongAnswer", mistake.wrongAnswer());
            row.put("personalAnalysis", mistake.personalAnalysis());
            return new ToolResult(write(row), 1, q.length());
        }
        return access.inCourse(r, true, true, ctx -> {
            if (!courseSwitch.isEnabled(r.courseId())) {
                throw new ServiceException(AgentErrorCodeConstants.AGENT_DISABLED);
            }
            return switch (tool) {
                case COURSE_TASK_QUERY -> tasks(r, q);
                case KNOWLEDGE_POINT_QUERY -> knowledgePoints(r, q);
                case MY_EVALUATION_QUERY -> evaluations(r, q);
                case STUDY_PLAN_QUERY -> plan(r, q, planId);
                default -> throw new ServiceException(AgentErrorCodeConstants.AGENT_TOOL_REJECTED);
            };
        });
    }

    private ToolResult tasks(PlanRequest r, String query) {
        List<Map<String, Object>> result = new ArrayList<>();
        String lowered = query.toLowerCase(Locale.ROOT);
        for (PlanFacts.TaskFact task : sources.selectStudentTasks(r.courseId(), r.userId())) {
            if (result.size() >= 50) {
                break;
            }
            if (!"*".equals(query) && !task.title().toLowerCase(Locale.ROOT).contains(lowered)
                    && !String.valueOf(task.id()).equals(query)) {
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", task.id());
            row.put("title", task.title());
            row.put("status", task.status());
            row.put("dueAt", UtcTimeUtils.formatUtc(task.dueAt()));
            row.put("requirement", task.requirement());
            row.put("completionMode", task.completionMode());
            row.put("completed", Boolean.TRUE.equals(task.completed()));
            row.put("submitted", Boolean.TRUE.equals(task.submitted()));
            row.put("requiredForStudent", Boolean.TRUE.equals(task.requiredForStudent()));
            row.put("estimatedMinutes", task.estimatedMinutes());
            result.add(row);
        }
        return new ToolResult(write(result), result.size(), query.length());
    }

    private ToolResult knowledgePoints(PlanRequest r, String query) {
        List<KnowledgePoint> all = points.selectActiveByCourseId(r.courseId());
        Map<Long, KnowledgePoint> byId = new LinkedHashMap<>();
        for (KnowledgePoint point : all) {
            byId.put(point.getId(), point);
        }
        List<Map<String, Object>> result = new ArrayList<>();
        String lowered = query.toLowerCase(Locale.ROOT);
        for (KnowledgePoint point : all) {
            if (result.size() >= 50) {
                break;
            }
            if (!"POINT".equals(point.getNodeType()) || !"ACTIVE".equals(point.getStatus())
                    || Boolean.TRUE.equals(point.getDeleted())) {
                continue;
            }
            String path = fullPath(point, byId);
            if (!"*".equals(query) && !point.getName().toLowerCase(Locale.ROOT).contains(lowered)
                    && !path.toLowerCase(Locale.ROOT).contains(lowered)
                    && !String.valueOf(point.getId()).equals(query)) {
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", point.getId());
            row.put("name", point.getName());
            row.put("fullPath", path);
            row.put("version", point.getVersion());
            row.put("estimatedMinutes", point.getEstimatedMinutes());
            row.put("difficulty", point.getDifficulty());
            result.add(row);
        }
        return new ToolResult(write(result), result.size(), query.length());
    }

    private ToolResult evaluations(PlanRequest r, String query) {
        List<Map<String, Object>> result = new ArrayList<>();
        String lowered = query.toLowerCase(Locale.ROOT);
        for (PlanFacts.EvaluationFact evaluation : sources.selectStudentEvaluations(r.courseId(), r.userId())) {
            if (result.size() >= 50) {
                break;
            }
            String text = evaluation.taskTitle() + " " + evaluation.feedback();
            if (!"*".equals(query) && !text.toLowerCase(Locale.ROOT).contains(lowered)
                    && !String.valueOf(evaluation.id()).equals(query)) {
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", evaluation.id());
            row.put("taskId", evaluation.taskId());
            row.put("taskTitle", evaluation.taskTitle());
            row.put("score", evaluation.score());
            row.put("feedback", evaluation.feedback());
            row.put("version", evaluation.version());
            row.put("updatedAt", UtcTimeUtils.formatUtc(evaluation.updatedAt()));
            result.add(row);
        }
        return new ToolResult(write(result), result.size(), query.length());
    }

    private ToolResult plan(PlanRequest r, String query, Long planId) {
        StudyPlan plan = plans.selectActive(r.courseId(), r.userId());
        if (plan == null || (planId != null && !plan.id().equals(planId))) {
            return new ToolResult("{\"plan\":null}", 0, query.length());
        }
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("id", plan.id());
        root.put("goal", plan.goal());
        root.put("dailyBudgetMinutes", plan.dailyBudgetMinutes());
        root.put("startDate", plan.startDate().toString());
        root.put("endDate", plan.endDate().toString());
        root.put("version", plan.version());
        List<Map<String, Object>> list = new ArrayList<>();
        for (StudyPlanItem item : items.listByPlan(r.courseId(), plan.id())) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", item.id());
            row.put("date", item.itemDate().toString());
            row.put("content", item.content());
            row.put("estimatedMinutes", item.estimatedMinutes());
            row.put("type", item.itemType());
            row.put("taskId", item.taskId());
            row.put("pointId", item.pointId());
            row.put("completed", item.completed());
            row.put("version", item.version());
            list.add(row);
        }
        root.put("items", list);
        return new ToolResult(write(root), 1, query.length());
    }

    public static String fullPath(KnowledgePoint point, Map<Long, KnowledgePoint> byId) {
        LinkedList<String> names = new LinkedList<>();
        Set<Long> seen = new HashSet<>();
        KnowledgePoint current = point;
        while (current != null && seen.add(current.getId()) && names.size() < 20) {
            names.addFirst(current.getName());
            Long parentId = current.getParentId();
            current = parentId == null ? null : byId.get(parentId);
        }
        return String.join(" / ", names);
    }

    private String write(Object value) {
        return json.writeValueAsString(value);
    }
}
