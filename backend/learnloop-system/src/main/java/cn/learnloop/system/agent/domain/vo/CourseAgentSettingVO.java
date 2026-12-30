package cn.learnloop.system.agent.domain.vo;

public record CourseAgentSettingVO(boolean enabled,
                                   boolean platformAllowed,
                                   boolean canManage,
                                   int version,
                                   String updatedAt) {
}
