package cn.learnloop.system.ai.retrieval.domain;

public record RetrievalRequest(RetrievalPrincipal principal, RetrievalScope scope, String queryText, String turnRef) {
}
