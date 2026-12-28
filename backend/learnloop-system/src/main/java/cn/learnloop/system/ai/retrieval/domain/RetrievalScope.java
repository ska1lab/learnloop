package cn.learnloop.system.ai.retrieval.domain;

import cn.learnloop.system.ai.retrieval.domain.enums.RetrievalScopeType;

import java.util.List;

/**
 * 受控检索范围：全课、指定同课资料集合或同课单个知识点。
 */
public record RetrievalScope(RetrievalScopeType type, List<Long> materialIds, Long knowledgePointId) {

    public RetrievalScope {
        materialIds = materialIds == null ? List.of() : List.copyOf(materialIds);
    }

    public static RetrievalScope allCourse() {
        return new RetrievalScope(RetrievalScopeType.ALL_COURSE, List.of(), null);
    }
}
