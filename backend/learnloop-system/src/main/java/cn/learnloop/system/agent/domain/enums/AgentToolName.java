package cn.learnloop.system.agent.domain.enums;

import java.util.Locale;

/**
 * MVP-01 已接入的只读助手工具。
 */
public enum AgentToolName {
    COURSE_EVIDENCE_SEARCH,
    COURSE_TASK_QUERY,
    KNOWLEDGE_POINT_QUERY,
    MY_EVALUATION_QUERY,
    AUTHORIZED_MISTAKE_READ,
    STUDY_PLAN_QUERY;

    public static AgentToolName fromModelName(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String normalized = raw.strip().toLowerCase(Locale.ROOT);
        for (AgentToolName value : values()) {
            if (value.name().toLowerCase(Locale.ROOT).equals(normalized)) {
                return value;
            }
        }
        return null;
    }
}
