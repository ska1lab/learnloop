package cn.learnloop.module.ai.service.rag;

import java.util.List;

/**
 * 抽取式兜底生成器：模型不可用或离线时严格基于检索切片拼接带引用编号的回答，绝不编造课程内容。
 */
public class ExtractiveFallbackLlmClient implements LlmClient {

    @Override
    public String generateGroundedAnswer(String question, List<RagQaService.RagCitation> citations) {
        StringBuilder sb = new StringBuilder("根据当前课程资料，整理如下依据：\n");
        for (int i = 0; i < citations.size(); i++) {
            RagQaService.RagCitation c = citations.get(i);
            sb.append(String.format("[%d] 《%s》（%s）：%s\n",
                    i + 1, c.materialName(), c.location(), c.snippet()));
        }
        return sb.toString().trim();
    }
}
