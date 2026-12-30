package cn.learnloop.system.agent.support;

import cn.learnloop.system.agent.domain.enums.AgentScene;
import cn.learnloop.system.agent.domain.enums.AgentToolName;
import org.springframework.stereotype.Component;

import java.util.EnumSet;
import java.util.Set;

/**
 * 师生助手角色隔离：分别维护 TeacherAgent / StudentAgent 的场景与只读工具白名单。
 */
@Component
public class AgentProfileRegistry {

    public enum AgentRole {
        TEACHER,
        STUDENT
    }

    public record AgentProfile(String agentName,
                               AgentRole role,
                               AgentScene scene,
                               Set<AgentToolName> allowedTools) {
    }

    public AgentProfile resolve(String memberRole, AgentScene scene) {
        if ("TEACHER".equals(memberRole)
                && (scene == AgentScene.TASK_GENERATION || scene == AgentScene.SUBMISSION_FEEDBACK)) {
            return new AgentProfile("TeacherAgent", AgentRole.TEACHER, scene,
                    EnumSet.of(AgentToolName.COURSE_EVIDENCE_SEARCH));
        }
        if ("TEACHER".equals(memberRole) && scene == AgentScene.CLASS_SUMMARY) {
            return new AgentProfile("TeacherAgent", AgentRole.TEACHER, scene, Set.of());
        }
        if ("STUDENT".equals(memberRole) && (scene == AgentScene.NOTE_ORGANIZE || scene == AgentScene.MISTAKE_ANALYZE)) {
            return new AgentProfile("StudentAgent", AgentRole.STUDENT, scene, Set.of());
        }
        if ("STUDENT".equals(memberRole) && scene == AgentScene.PLAN_GENERATION) {
            return new AgentProfile("StudentAgent", AgentRole.STUDENT, scene,
                    EnumSet.of(AgentToolName.COURSE_TASK_QUERY, AgentToolName.KNOWLEDGE_POINT_QUERY));
        }
        if ("STUDENT".equals(memberRole) && scene == AgentScene.PLAN_ADJUSTMENT) {
            return new AgentProfile("StudentAgent", AgentRole.STUDENT, scene,
                    EnumSet.of(AgentToolName.COURSE_TASK_QUERY, AgentToolName.KNOWLEDGE_POINT_QUERY,
                            AgentToolName.MY_EVALUATION_QUERY, AgentToolName.AUTHORIZED_MISTAKE_READ,
                            AgentToolName.STUDY_PLAN_QUERY));
        }
        return null;
    }

    public boolean isToolAllowed(AgentProfile profile, AgentToolName tool) {
        return profile != null && tool != null && profile.allowedTools().contains(tool);
    }
}
