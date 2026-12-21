package cn.learnloop.module.ai.service.agent;

import cn.learnloop.framework.common.exception.ServiceException;
import cn.learnloop.module.ai.dal.dataobject.AiAgentDraftDO;
import cn.learnloop.module.ai.dal.dataobject.AiAgentRunLogDO;
import cn.learnloop.module.ai.dal.mapper.AiAgentDraftMapper;
import cn.learnloop.module.ai.dal.mapper.AiAgentRunLogMapper;
import cn.learnloop.module.ai.enums.AiErrorCodeConstants;
import cn.learnloop.module.ai.service.rag.RagQaService;
import cn.learnloop.module.course.service.member.CourseMembershipService;
import cn.learnloop.module.infra.service.audit.AuditLogService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/**
 * 师生 Agent 与人工确认工作流服务：
 * - TeacherAgent：仅课程教师可调用，生成 TASK_DRAFT / EVALUATION_DRAFT / LEARNING_SUMMARY 草案；
 * - StudentAgent：仅课程成员可调用，执行课程 RAG 答疑与 PLAN_ADJUSTMENT 草案生成；
 * - 所有写入型草案初始状态均为 DRAFT，须人工 CONFIRMED / MODIFIED / REJECTED 后才生效；
 * - 每次工具调用与越权拦截均写入 ai_agent_run_log。
 */
public class AgentWorkflowService {

    private static final Set<String> TEACHER_DRAFT_TYPES = Set.of("TASK_DRAFT", "EVALUATION_DRAFT", "LEARNING_SUMMARY");

    private final CourseMembershipService membershipService;
    private final RagQaService ragQaService;
    private final AiAgentDraftMapper draftMapper;
    private final AiAgentRunLogMapper runLogMapper;
    private final AuditLogService auditLogService;

    public AgentWorkflowService(CourseMembershipService membershipService,
                                RagQaService ragQaService,
                                AiAgentDraftMapper draftMapper,
                                AiAgentRunLogMapper runLogMapper,
                                AuditLogService auditLogService) {
        this.membershipService = membershipService;
        this.ragQaService = ragQaService;
        this.draftMapper = draftMapper;
        this.runLogMapper = runLogMapper;
        this.auditLogService = auditLogService;
    }

    public AiAgentDraftDO createTeacherDraft(Long courseId, Long userId, String draftType,
                                             Long targetRefId, String title, String draftPayload) {
        try {
            membershipService.requireTeacher(courseId, userId, "/api/ai/courses/" + courseId + "/agents/teacher/drafts");
        } catch (AccessDeniedException ex) {
            recordRun(courseId, userId, "TeacherAgent", "create_draft", draftType, "DENIED", "teacher role required");
            throw ex;
        }
        if (!TEACHER_DRAFT_TYPES.contains(draftType)) {
            throw new ServiceException(AiErrorCodeConstants.AGENT_DRAFT_TYPE_INVALID);
        }
        AiAgentDraftDO draft = saveDraft(courseId, "TeacherAgent", draftType, userId, targetRefId, title, draftPayload, "[]");
        recordRun(courseId, userId, "TeacherAgent", "create_draft", draftType + ":" + title, "SUCCESS", "draftId=" + draft.getId());
        return draft;
    }

    public RagQaService.RagAnswerResp studentAsk(Long courseId, Long userId, String question) {
        try {
            RagQaService.RagAnswerResp resp = ragQaService.ask(courseId, userId, question);
            recordRun(courseId, userId, "StudentAgent", "course_rag_ask",
                    truncate(question, 120), "SUCCESS", "refused=" + resp.refused() + " qaLogId=" + resp.qaLogId());
            return resp;
        } catch (AccessDeniedException ex) {
            recordRun(courseId, userId, "StudentAgent", "course_rag_ask", truncate(question, 120), "DENIED", "not course member");
            throw ex;
        }
    }

    public AiAgentDraftDO createStudentPlanAdjustmentDraft(Long courseId, Long userId,
                                                           Long planId, String title, String draftPayload) {
        try {
            membershipService.requireMember(courseId, userId, "/api/ai/courses/" + courseId + "/agents/student/plan-adjustments");
        } catch (AccessDeniedException ex) {
            recordRun(courseId, userId, "StudentAgent", "propose_plan_adjustment", title, "DENIED", "not course member");
            throw ex;
        }
        AiAgentDraftDO draft = saveDraft(courseId, "StudentAgent", "PLAN_ADJUSTMENT", userId, planId, title, draftPayload, "[]");
        recordRun(courseId, userId, "StudentAgent", "propose_plan_adjustment", title, "SUCCESS", "draftId=" + draft.getId());
        return draft;
    }

    public List<AiAgentDraftDO> listDrafts(Long courseId, Long userId) {
        membershipService.requireMember(courseId, userId, "/api/ai/courses/" + courseId + "/agents/drafts");
        if (membershipService.isTeacher(courseId, userId)) {
            return draftMapper.selectListByCourse(courseId);
        }
        return draftMapper.selectListByCourseAndOwner(courseId, userId);
    }

    @Transactional(rollbackFor = Exception.class)
    public AiAgentDraftDO confirmDraft(Long courseId, Long draftId, Long userId,
                                       String decision, String modifiedPayload) {
        AiAgentDraftDO draft = draftMapper.selectById(draftId);
        if (draft == null || !courseId.equals(draft.getCourseId())) {
            throw new ServiceException(AiErrorCodeConstants.AGENT_DRAFT_NOT_EXISTS);
        }
        if ("TeacherAgent".equals(draft.getAgentType())) {
            membershipService.requireTeacher(courseId, userId, "/api/ai/courses/" + courseId + "/agents/drafts/" + draftId + "/confirm");
        } else {
            membershipService.requireOwner(courseId, draft.getOwnerUserId(), userId,
                    "/api/ai/courses/" + courseId + "/agents/drafts/" + draftId + "/confirm");
        }
        if (!"DRAFT".equals(draft.getStatus())) {
            throw new ServiceException(AiErrorCodeConstants.AGENT_DRAFT_ALREADY_DECIDED);
        }

        String nextStatus = switch (decision == null ? "" : decision.toUpperCase()) {
            case "MODIFIED" -> "MODIFIED";
            case "REJECTED" -> "REJECTED";
            default -> "CONFIRMED";
        };
        draft.setStatus(nextStatus);
        if ("MODIFIED".equals(nextStatus) && modifiedPayload != null) {
            draft.setFinalPayload(modifiedPayload);
        } else if ("CONFIRMED".equals(nextStatus)) {
            draft.setFinalPayload(draft.getDraftPayload());
        } else {
            draft.setFinalPayload("");
        }
        draft.setConfirmedBy(userId);
        draft.setConfirmedAt(LocalDateTime.now());
        draftMapper.updateById(draft);

        recordRun(courseId, userId, draft.getAgentType(), "confirm_draft",
                "draftId=" + draftId + " decision=" + nextStatus, "SUCCESS", "");
        auditLogService.record(userId, "", "AGENT_DRAFT_" + nextStatus,
                "/api/ai/courses/" + courseId + "/agents/drafts/" + draftId + "/confirm",
                courseId, "SUCCESS", "draftType=" + draft.getDraftType(), "", "");
        return draft;
    }

    private AiAgentDraftDO saveDraft(Long courseId, String agentType, String draftType, Long ownerUserId,
                                     Long targetRefId, String title, String payload, String citationsJson) {
        AiAgentDraftDO draft = new AiAgentDraftDO();
        draft.setCourseId(courseId);
        draft.setAgentType(agentType);
        draft.setDraftType(draftType);
        draft.setOwnerUserId(ownerUserId);
        draft.setTargetRefId(targetRefId);
        draft.setTitle(title == null ? "" : title);
        draft.setDraftPayload(payload == null ? "" : payload);
        draft.setFinalPayload("");
        draft.setCitationsJson(citationsJson);
        draft.setStatus("DRAFT");
        draftMapper.insert(draft);
        return draft;
    }

    private void recordRun(Long courseId, Long userId, String agentType, String toolName,
                           String inputSummary, String resultStatus, String detail) {
        AiAgentRunLogDO run = new AiAgentRunLogDO();
        run.setCourseId(courseId);
        run.setUserId(userId);
        run.setAgentType(agentType);
        run.setToolName(toolName);
        run.setInputSummary(inputSummary == null ? "" : inputSummary);
        run.setResultStatus(resultStatus);
        run.setDetail(detail == null ? "" : detail);
        run.setOccurredAt(LocalDateTime.now());
        runLogMapper.insert(run);
    }

    private static String truncate(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() <= max ? s : s.substring(0, max);
    }
}
