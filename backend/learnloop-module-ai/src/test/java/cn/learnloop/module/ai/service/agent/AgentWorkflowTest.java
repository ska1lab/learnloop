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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AgentWorkflowTest {

    @Mock
    private CourseMembershipService membershipService;
    @Mock
    private RagQaService ragQaService;
    @Mock
    private AiAgentDraftMapper draftMapper;
    @Mock
    private AiAgentRunLogMapper runLogMapper;
    @Mock
    private AuditLogService auditLogService;

    private AgentWorkflowService service;

    @BeforeEach
    void setUp() {
        service = new AgentWorkflowService(membershipService, ragQaService, draftMapper, runLogMapper, auditLogService);
    }

    @Test
    void studentCannotInvokeTeacherAgentAndRunLogRecordsDenied() {
        doThrow(new AccessDeniedException("denied"))
                .when(membershipService).requireTeacher(eq(1L), eq(20L), anyString());

        assertThrows(AccessDeniedException.class,
                () -> service.createTeacherDraft(1L, 20L, "TASK_DRAFT", null, "越权任务", "payload"));
        verifyNoInteractions(draftMapper);
        verify(runLogMapper).insert(any(AiAgentRunLogDO.class));
    }

    @Test
    void confirmModifiedAndRejectedTransitionsWorkAndAudit() {
        AiAgentDraftDO draft = new AiAgentDraftDO();
        draft.setId(10L);
        draft.setCourseId(1L);
        draft.setAgentType("TeacherAgent");
        draft.setDraftType("TASK_DRAFT");
        draft.setOwnerUserId(10L);
        draft.setDraftPayload("original-draft");
        draft.setStatus("DRAFT");
        when(draftMapper.selectById(10L)).thenReturn(draft);

        AiAgentDraftDO modified = service.confirmDraft(1L, 10L, 10L, "MODIFIED", "teacher-edited");
        assertEquals("MODIFIED", modified.getStatus());
        assertEquals("original-draft", modified.getDraftPayload());
        assertEquals("teacher-edited", modified.getFinalPayload());
        verify(auditLogService).record(eq(10L), anyString(), eq("AGENT_DRAFT_MODIFIED"),
                anyString(), eq(1L), eq("SUCCESS"), anyString(), anyString(), anyString());

        // Cannot confirm twice
        ServiceException ex = assertThrows(ServiceException.class,
                () -> service.confirmDraft(1L, 10L, 10L, "CONFIRMED", null));
        assertEquals(AiErrorCodeConstants.AGENT_DRAFT_ALREADY_DECIDED.code(), ex.getCode());

        // Rejected keeps finalPayload empty
        AiAgentDraftDO planDraft = new AiAgentDraftDO();
        planDraft.setId(11L);
        planDraft.setCourseId(1L);
        planDraft.setAgentType("StudentAgent");
        planDraft.setDraftType("PLAN_ADJUSTMENT");
        planDraft.setOwnerUserId(20L);
        planDraft.setDraftPayload("suggested-plan");
        planDraft.setStatus("DRAFT");
        when(draftMapper.selectById(11L)).thenReturn(planDraft);

        AiAgentDraftDO rejected = service.confirmDraft(1L, 11L, 20L, "REJECTED", null);
        assertEquals("REJECTED", rejected.getStatus());
        assertEquals("", rejected.getFinalPayload());
    }
}
