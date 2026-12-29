package cn.learnloop.system.agent.support;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.system.agent.domain.enums.AgentScene;
import cn.learnloop.system.agent.domain.enums.AgentToolName;
import cn.learnloop.system.agent.support.AgentProfileRegistry.AgentProfile;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentDraftPolicyTest {

    private final AgentDraftPolicy policy = new AgentDraftPolicy();
    private final AgentProfileRegistry profiles = new AgentProfileRegistry();

    @Test
    void validatesContentAndDetectsModifiedDraft() {
        AgentDraftPolicy.FinalContent same = policy.validateFinal(
                " 标题 ", " 说明 ", "标题", "说明");
        assertFalse(same.modified());
        assertEquals("标题", same.title());
        assertEquals("说明", same.instructions());

        AgentDraftPolicy.FinalContent changed = policy.validateFinal("新标题", "说明", "标题", "说明");
        assertTrue(changed.modified());

        assertThrows(ServiceException.class, () -> policy.validateFinal(" ", "说明", "标题", "说明"));
        assertThrows(ServiceException.class, () -> policy.validateFinal("标题", "", "标题", "说明"));
        assertThrows(ServiceException.class, () -> policy.validateFinal("x".repeat(201), "说明", "标题", "说明"));
        assertThrows(ServiceException.class, () -> policy.validateFinal("标题", "x".repeat(5001), "标题", "说明"));
    }

    @Test
    void validatesRequirement() {
        assertEquals("要求", policy.validateRequirement("  要求  ", 10));
        assertThrows(ServiceException.class, () -> policy.validateRequirement("   ", 10));
        assertThrows(ServiceException.class, () -> policy.validateRequirement("12345678901", 10));
    }

    @Test
    void separatesTeacherAndStudentAgentProfiles() {
        AgentProfile teacher = profiles.resolve("TEACHER", AgentScene.TASK_GENERATION);
        assertNotNull(teacher);
        assertEquals("TeacherAgent", teacher.agentName());
        assertTrue(profiles.isToolAllowed(teacher, AgentToolName.COURSE_EVIDENCE_SEARCH));

        assertNull(profiles.resolve("STUDENT", AgentScene.TASK_GENERATION));
        assertFalse(profiles.isToolAllowed(null, AgentToolName.COURSE_EVIDENCE_SEARCH));
    }
}
