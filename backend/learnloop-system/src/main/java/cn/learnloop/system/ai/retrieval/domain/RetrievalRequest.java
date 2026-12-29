package cn.learnloop.system.ai.retrieval.domain;

/**
 * 受控检索请求。{@code audienceRole} 控制资料可见性受众，默认等于提问者真实成员角色；
 * 教师生成学生可见内容时可显式传入 {@code STUDENT}（成员校验仍使用真实教师身份）。
 */
public record RetrievalRequest(RetrievalPrincipal principal,
                               RetrievalScope scope,
                               String queryText,
                               String turnRef,
                               String audienceRole) {

    public RetrievalRequest(RetrievalPrincipal principal,
                            RetrievalScope scope,
                            String queryText,
                            String turnRef) {
        this(principal, scope, queryText, turnRef, principal == null ? null : principal.memberRole());
    }

    public RetrievalRequest {
        if (audienceRole == null || audienceRole.isBlank()) {
            audienceRole = principal == null ? null : principal.memberRole();
        }
    }
}
