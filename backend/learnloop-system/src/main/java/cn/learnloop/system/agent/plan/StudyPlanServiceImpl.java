package cn.learnloop.system.agent.plan;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.system.agent.domain.entity.StudyPlanShare;
import cn.learnloop.system.agent.mapper.PlanDraftMapper;
import cn.learnloop.system.agent.mapper.StudyPlanItemMapper;
import cn.learnloop.system.agent.mapper.StudyPlanMapper;
import cn.learnloop.system.agent.mapper.StudyPlanShareMapper;
import cn.learnloop.system.agent.mapper.StudyPlanSourceMapper;
import cn.learnloop.system.course.domain.entity.KnowledgePoint;
import cn.learnloop.system.course.mapper.KnowledgePointMapper;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.service.auth.AuditLogService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;

@Service
@RequiredArgsConstructor
public class StudyPlanServiceImpl implements IStudyPlanService {
    private final PlanAccess access;
    private final StudyPlanMapper plans;
    private final StudyPlanItemMapper items;
    private final StudyPlanSourceMapper sources;
    private final KnowledgePointMapper points;
    private final StudyPlanRules rules;
    private final PlanDraftMapper drafts;
    private final PlanDraftDecisions decisions;
    private final PlanViewAssembler views;
    private final StudyPlanShareMapper shares;
    private final AuditLogService auditLogService;
    private final Clock clock;

    @Override
    public ListVO get(PlanRequest r) {
        return access.inCourse(r, false, false, ctx -> {
            boolean readOnly = !"ONGOING".equals(ctx.course().getStatus());
            Map<Long, PlanFacts.TaskFact> taskMap = taskMap(r);
            Map<Long, KnowledgePoint> pointMap = pointMap(r);
            StudyPlan plan = plans.selectActive(r.courseId(), r.userId());
            PlanVO planVO = null;
            ShareVO shareVO = null;
            if (plan != null) {
                List<StudyPlanItem> rows = items.listByPlan(r.courseId(), plan.id());
                var gap = rules.summarize(plan.startDate(), plan.endDate(), plan.dailyBudgetMinutes(),
                        toDrafts(rows), taskMap);
                planVO = views.planVO(plan, rows, gap, taskMap, pointMap);
                StudyPlanShare share = shares.selectByPlan(r.courseId(), plan.id());
                boolean shared = share != null && share.shared()
                        && Objects.equals(share.memberJoinedAt(), ctx.member().getJoinedAt())
                        && "ONGOING".equals(ctx.course().getStatus())
                        && !rules.today(clock).isAfter(plan.endDate());
                shareVO = new ShareVO(String.valueOf(plan.id()), shared);
            }
            PlanDraft pending = drafts.selectPending(r);
            return new ListVO(readOnly, planVO,
                    pending == null ? null : views.draftVO(pending, taskMap, pointMap), shareVO);
        });
    }

    @Override
    public PlanVO create(PlanRequest r, PlanInput body) {
        if (body == null) {
            throw bad("请求体不能为空");
        }
        return access.inCourse(r, true, false, ctx -> {
            LocalDate start = rules.today(clock);
            LocalDate end = start.plusDays(6);
            Map<Long, PlanFacts.TaskFact> taskMap = taskMap(r);
            Map<Long, KnowledgePoint> pointMap = pointMap(r);
            var validated = rules.validate(body.goal(), body.dailyBudgetMinutes(), start, end,
                    toInputDrafts(body.items()), null, Map.of(), taskMap, pointMap, true);
            LocalDateTime now = now();
            decisions.invalidatePending(r, "PLAN_CHANGED");
            shares.revokeAllForStudent(r.courseId(), r.userId(), now);
            plans.replaceActive(r.courseId(), r.userId(), r.userId().toString(), now);
            Long planId = plans.insert(r.courseId(), r.userId(), validated.goal(), validated.dailyBudgetMinutes(),
                    validated.startDate(), validated.endDate(), "MANUAL", r.userId().toString(), now);
            for (var item : validated.items()) {
                insertItem(r.courseId(), planId, item, now);
            }
            return loadPlanVO(r, planId, taskMap, pointMap);
        });
    }

    @Override
    public PlanVO update(PlanRequest r, PlanPatchBO body) {
        if (body == null || body.version() == null || body.version() < 1
                || (body.goal() == null && body.dailyBudgetMinutes() == null)) {
            throw bad("请提供计划版本及需要修改的目标或每日时长");
        }
        return access.inCourse(r, true, false, ctx -> {
            StudyPlan plan = requireActiveForUpdate(r);
            if (plan.version() != body.version()) {
                throw versionConflict();
            }
            List<StudyPlanItem> rows = items.listByPlan(r.courseId(), plan.id());
            Map<Long, StudyPlanItem> baseline = baselineMap(rows);
            Map<Long, PlanFacts.TaskFact> taskMap = taskMap(r);
            Map<Long, KnowledgePoint> pointMap = pointMap(r);
            String goal = body.goal() == null ? plan.goal() : rules.normalizeGoal(body.goal());
            int budget = body.dailyBudgetMinutes() == null
                    ? plan.dailyBudgetMinutes() : rules.normalizeBudget(body.dailyBudgetMinutes());
            var validated = rules.validate(goal, budget, plan.startDate(), plan.endDate(), toDrafts(rows),
                    plan.id(), baseline, taskMap, pointMap, true);
            LocalDateTime now = now();
            if (plans.updatePlan(r.courseId(), r.userId(), plan.id(), body.version(), validated.goal(),
                    validated.dailyBudgetMinutes(), r.userId().toString(), now) != 1) {
                throw versionConflict();
            }
            decisions.invalidatePending(r, "PLAN_CHANGED");
            StudyPlan updated = plans.findOwned(r.courseId(), r.userId(), plan.id());
            return views.planVO(updated, rows, validated.gaps(), taskMap, pointMap);
        });
    }

    @Override
    public PlanItemVO addItem(PlanRequest r, ItemBO body) {
        if (body == null) {
            throw bad("请求体不能为空");
        }
        return access.inCourse(r, true, false, ctx -> {
            StudyPlan plan = requireActiveForUpdate(r);
            List<StudyPlanItem> rows = items.listByPlan(r.courseId(), plan.id());
            var drafts = new ArrayList<>(toDrafts(rows));
            drafts.add(toDraft(body));
            Map<Long, PlanFacts.TaskFact> taskMap = taskMap(r);
            Map<Long, KnowledgePoint> pointMap = pointMap(r);
            var validated = rules.validate(plan.goal(), plan.dailyBudgetMinutes(), plan.startDate(), plan.endDate(),
                    drafts, plan.id(), baselineMap(rows), taskMap, pointMap, false);
            StudyPlanRules.DraftItem added = validated.items().getLast();
            LocalDateTime now = now();
            Long itemId = insertItem(r.courseId(), plan.id(), added, now);
            plans.bumpVersion(r.courseId(), r.userId(), plan.id(), r.userId().toString(), now);
            decisions.invalidatePending(r, "PLAN_CHANGED");
            StudyPlanItem saved = items.find(r.courseId(), plan.id(), itemId);
            return views.itemVO(saved, sourceAvailable(saved, taskMap, pointMap));
        });
    }

    @Override
    public PlanItemVO updateItem(PlanRequest r, Long itemId, int version, ItemBO body) {
        if (body == null || version < 1) {
            throw bad("请求体或版本无效");
        }
        return access.inCourse(r, true, false, ctx -> {
            StudyPlan plan = requireActiveForUpdate(r);
            StudyPlanItem target = requireItem(r, plan, itemId);
            if (target.completed()) {
                throw new ServiceException(CourseErrorCodeConstants.STUDY_PLAN_ITEM_COMPLETED);
            }
            if (target.version() != version) {
                throw versionConflict();
            }
            List<StudyPlanItem> rows = items.listByPlan(r.courseId(), plan.id());
            var drafts = new ArrayList<>(toDrafts(rows));
            StudyPlanRules.DraftItem replacement = toDraft(body, target.id());
            drafts.replaceAll(d -> Objects.equals(d.id(), target.id()) ? replacement : d);
            Map<Long, PlanFacts.TaskFact> taskMap = taskMap(r);
            Map<Long, KnowledgePoint> pointMap = pointMap(r);
            var validated = rules.validate(plan.goal(), plan.dailyBudgetMinutes(), plan.startDate(), plan.endDate(),
                    drafts, plan.id(), baselineMap(rows), taskMap, pointMap, true);
            StudyPlanRules.DraftItem next = validated.items().stream()
                    .filter(i -> Objects.equals(i.id(), target.id())).findFirst().orElseThrow();
            LocalDateTime now = now();
            int changed = items.updateItem(r.courseId(), plan.id(), target.id(), version, next.date(),
                    next.content(), next.estimatedMinutes(), next.type(), next.taskId(), next.pointId(), now);
            if (changed != 1) {
                throw versionConflict();
            }
            plans.bumpVersion(r.courseId(), r.userId(), plan.id(), r.userId().toString(), now);
            decisions.invalidatePending(r, "PLAN_CHANGED");
            StudyPlanItem saved = items.find(r.courseId(), plan.id(), target.id());
            return views.itemVO(saved, sourceAvailable(saved, taskMap, pointMap));
        });
    }

    @Override
    public PlanItemVO completeItem(PlanRequest r, Long itemId, CompleteBO body) {
        if (body == null || !Boolean.TRUE.equals(body.completed()) || body.version() == null
                || body.version() < 1) {
            throw bad("仅支持提供正确版本并标记完成为完成");
        }
        return access.inCourse(r, true, false, ctx -> {
            StudyPlan plan = requireActiveForUpdate(r);
            StudyPlanItem target = requireItem(r, plan, itemId);
            Map<Long, PlanFacts.TaskFact> taskMap = taskMap(r);
            Map<Long, KnowledgePoint> pointMap = pointMap(r);
            if (target.completed()) {
                if (target.version() != body.version()) {
                    throw versionConflict();
                }
                return views.itemVO(target, sourceAvailable(target, taskMap, pointMap));
            }
            if (target.version() != body.version()) {
                throw versionConflict();
            }
            LocalDateTime now = now();
            if (items.completeItem(r.courseId(), plan.id(), target.id(), body.version(), now) != 1) {
                throw versionConflict();
            }
            plans.bumpVersion(r.courseId(), r.userId(), plan.id(), r.userId().toString(), now);
            decisions.invalidatePending(r, "PLAN_CHANGED");
            StudyPlanItem saved = items.find(r.courseId(), plan.id(), target.id());
            return views.itemVO(saved, sourceAvailable(saved, taskMap, pointMap));
        });
    }

    @Override
    public boolean deleteItem(PlanRequest r, Long itemId, int version) {
        if (version < 1) {
            throw bad("版本无效");
        }
        return access.inCourse(r, true, false, ctx -> {
            StudyPlan plan = requireActiveForUpdate(r);
            StudyPlanItem target = requireItem(r, plan, itemId);
            if (target.completed()) {
                throw new ServiceException(CourseErrorCodeConstants.STUDY_PLAN_ITEM_COMPLETED);
            }
            if (target.version() != version) {
                throw versionConflict();
            }
            List<StudyPlanItem> rows = items.listByPlan(r.courseId(), plan.id());
            var remaining = new ArrayList<>(toDrafts(rows));
            remaining.removeIf(d -> Objects.equals(d.id(), target.id()));
            Map<Long, PlanFacts.TaskFact> taskMap = taskMap(r);
            Map<Long, KnowledgePoint> pointMap = pointMap(r);
            rules.validate(plan.goal(), plan.dailyBudgetMinutes(), plan.startDate(), plan.endDate(),
                    remaining, plan.id(), baselineMap(rows), taskMap, pointMap, true);
            if (items.deleteItem(r.courseId(), plan.id(), target.id(), version) != 1) {
                throw versionConflict();
            }
            plans.bumpVersion(r.courseId(), r.userId(), plan.id(), r.userId().toString(), now());
            decisions.invalidatePending(r, "PLAN_CHANGED");
            return true;
        });
    }

    @Override
    public ShareVO updateShare(PlanRequest r, ShareBO body) {
        if (body == null || body.planId() == null || body.planId() <= 0 || body.enabled() == null) {
            throw bad("请提供当前计划编号与共享选择");
        }
        return access.inCourse(r, true, false, ctx -> {
            StudyPlan plan = requireActiveForUpdate(r);
            if (!plan.id().equals(body.planId())) {
                throw versionConflict();
            }
            if (body.enabled() && rules.today(clock).isAfter(plan.endDate())) {
                throw bad("当前学习计划已结束，请开始新的七天周期后再共享");
            }
            LocalDateTime now = now();
            shares.upsert(r.courseId(), plan.id(), r.userId(), ctx.member().getJoinedAt(),
                    body.enabled(), now);
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("courseId", String.valueOf(r.courseId()));
            detail.put("planId", String.valueOf(plan.id()));
            detail.put("decision", body.enabled() ? "SHARED" : "UNSHARED");
            auditLogService.recordInCurrentTx(
                    AuditEventType.STUDY_PLAN_SHARE_CHANGED,
                    r.userId(),
                    null,
                    r.actor().getSessionId(),
                    r.actor().getClientType(),
                    r.meta() == null ? null : r.meta().clientIp(),
                    true,
                    "SUCCESS",
                    detail);
            return new ShareVO(String.valueOf(plan.id()), body.enabled());
        });
    }

    private StudyPlan requireActiveForUpdate(PlanRequest r) {
        StudyPlan plan = plans.selectActiveForUpdate(r.courseId(), r.userId());
        if (plan == null) {
            throw new ServiceException(CourseErrorCodeConstants.STUDY_PLAN_NOT_FOUND);
        }
        return plan;
    }

    private StudyPlanItem requireItem(PlanRequest r, StudyPlan plan, Long itemId) {
        StudyPlanItem item = itemId == null ? null : items.find(r.courseId(), plan.id(), itemId);
        if (item == null) {
            throw new ServiceException(CourseErrorCodeConstants.STUDY_PLAN_ITEM_NOT_FOUND);
        }
        return item;
    }

    private PlanVO loadPlanVO(PlanRequest r, Long planId, Map<Long, PlanFacts.TaskFact> taskMap,
                              Map<Long, KnowledgePoint> pointMap) {
        StudyPlan plan = plans.findOwned(r.courseId(), r.userId(), planId);
        List<StudyPlanItem> rows = items.listByPlan(r.courseId(), planId);
        var gap = rules.summarize(plan.startDate(), plan.endDate(), plan.dailyBudgetMinutes(),
                toDrafts(rows), taskMap);
        return views.planVO(plan, rows, gap, taskMap, pointMap);
    }

    private Long insertItem(Long courseId, Long planId, StudyPlanRules.DraftItem item, LocalDateTime now) {
        return items.insert(courseId, planId, item.date(), item.content(), item.estimatedMinutes(),
                item.type(), item.taskId(), item.pointId(), false, null, now);
    }

    private Map<Long, PlanFacts.TaskFact> taskMap(PlanRequest r) {
        Map<Long, PlanFacts.TaskFact> map = new LinkedHashMap<>();
        for (PlanFacts.TaskFact task : sources.selectStudentTasks(r.courseId(), r.userId())) {
            map.put(task.id(), task);
        }
        return map;
    }

    private Map<Long, KnowledgePoint> pointMap(PlanRequest r) {
        Map<Long, KnowledgePoint> map = new LinkedHashMap<>();
        for (KnowledgePoint point : points.selectActiveByCourseId(r.courseId())) {
            if ("POINT".equals(point.getNodeType()) && "ACTIVE".equals(point.getStatus())
                    && !Boolean.TRUE.equals(point.getDeleted())) {
                map.put(point.getId(), point);
            }
        }
        return map;
    }

    private static Map<Long, StudyPlanItem> baselineMap(List<StudyPlanItem> rows) {
        Map<Long, StudyPlanItem> map = new LinkedHashMap<>();
        for (StudyPlanItem row : rows) {
            map.put(row.id(), row);
        }
        return map;
    }

    private static List<StudyPlanRules.DraftItem> toDrafts(List<StudyPlanItem> rows) {
        return rows.stream().map(StudyPlanServiceImpl::toDraft).toList();
    }

    private static StudyPlanRules.DraftItem toDraft(StudyPlanItem row) {
        return new StudyPlanRules.DraftItem(row.id(), row.itemDate(), row.content(), row.estimatedMinutes(),
                row.itemType(), row.taskId(), row.pointId());
    }

    private static StudyPlanRules.DraftItem toDraft(ItemBO body) {
        return toDraft(body, null);
    }

    private static StudyPlanRules.DraftItem toDraft(ItemBO body, Long id) {
        return new StudyPlanRules.DraftItem(id, parseDate(body.date()), body.content(),
                body.estimatedMinutes(), body.type(), body.taskId(), body.pointId());
    }

    private static List<StudyPlanRules.DraftItem> toInputDrafts(List<ItemInput> raw) {
        if (raw == null) {
            return List.of();
        }
        List<StudyPlanRules.DraftItem> result = new ArrayList<>();
        for (ItemInput item : raw) {
            result.add(item == null ? null : new StudyPlanRules.DraftItem(item.id(), parseDate(item.date()),
                    item.content(), item.estimatedMinutes(), item.type(), item.taskId(), item.pointId()));
        }
        return result;
    }

    private static LocalDate parseDate(String raw) {
        if (raw == null || raw.isBlank()) {
            throw bad("计划项日期格式无效");
        }
        try {
            return LocalDate.parse(raw.strip());
        } catch (RuntimeException ex) {
            throw bad("计划项日期格式无效");
        }
    }

    private static boolean sourceAvailable(StudyPlanItem item, Map<Long, PlanFacts.TaskFact> taskMap,
                                           Map<Long, KnowledgePoint> pointMap) {
        return "TASK".equals(item.itemType()) ? taskMap.containsKey(item.taskId())
                : "POINT".equals(item.itemType()) && pointMap.containsKey(item.pointId());
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC));
    }

    private static ServiceException versionConflict() {
        return new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
    }

    private static ServiceException bad(String message) {
        return new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, message);
    }
}
