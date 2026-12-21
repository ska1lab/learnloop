package cn.learnloop.module.ai.service.rag;

import java.util.List;

/**
 * LLM 生成扩展点（生产环境可接入官方 org.springframework.ai ChatClient）。
 */
@FunctionalInterface
public interface LlmClient {

    String generateGroundedAnswer(String question, List<RagQaService.RagCitation> citations);
}
