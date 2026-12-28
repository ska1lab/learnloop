package cn.learnloop.system.ai.retrieval.domain;

/**
 * 检索主体：用户、课程与当前有效课程成员角色（TEACHER / STUDENT）。
 */
public record RetrievalPrincipal(Long courseId, Long userId, String memberRole) {
}
