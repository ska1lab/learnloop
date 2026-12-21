package cn.learnloop.module.ai.service.rag;

import cn.learnloop.module.ai.dal.dataobject.AiRagQaLogDO;
import cn.learnloop.module.ai.dal.mapper.AiMaterialChunkMapper;
import cn.learnloop.module.ai.dal.mapper.AiRagQaLogMapper;
import cn.learnloop.module.course.service.member.CourseMembershipService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 课程级在线 RAG 问答服务：
 * 1. 检索前校验课程成员关系与可见范围；
 * 2. SQL 层强制按 course_id + visibility 过滤；
 * 3. 检索后再次复核切片权限；
 * 4. 低于相似度阈值或无命中时拒答（不调用 LLM）；
 * 5. 生成回答附结构化引用并留痕。
 */
public class RagQaService {

    public static final String REFUSAL_MESSAGE = "当前课程资料依据不足，无法作答。";

    private final CourseMembershipService membershipService;
    private final AiMaterialChunkMapper chunkMapper;
    private final AiRagQaLogMapper qaLogMapper;
    private final EmbeddingProvider embeddingProvider;
    private final LlmClient llmClient;
    private final RagProperties properties;

    public RagQaService(CourseMembershipService membershipService,
                        AiMaterialChunkMapper chunkMapper,
                        AiRagQaLogMapper qaLogMapper,
                        EmbeddingProvider embeddingProvider,
                        LlmClient llmClient,
                        RagProperties properties) {
        this.membershipService = membershipService;
        this.chunkMapper = chunkMapper;
        this.qaLogMapper = qaLogMapper;
        this.embeddingProvider = embeddingProvider;
        this.llmClient = llmClient;
        this.properties = properties;
    }

    public RagAnswerResp ask(Long courseId, Long userId, String question) {
        long start = System.currentTimeMillis();
        // 1. 检索前权限校验（非课程成员直接抛 403 并记审计日志）
        membershipService.requireMember(courseId, userId, "/api/ai/courses/" + courseId + "/rag/ask");
        boolean isTeacher = membershipService.isTeacher(courseId, userId);

        // 2. 受控检索（SQL 强制携带 course_id + visibility）
        float[] queryVec = embeddingProvider.embed(question);
        List<AiMaterialChunkMapper.ScoredChunkRow> rows = chunkMapper.searchByCourseVector(
                courseId, isTeacher, EmbeddingProvider.toPgVectorLiteral(queryVec), properties.getTopK());

        // 3. 检索后权限复核（防御缓存/脏数据/跨课程泄露）
        List<RagCitation> citations = rows.stream()
                .filter(r -> courseId.equals(r.courseId()))
                .filter(r -> membershipService.canAccessVisibility(courseId, userId, r.visibility()))
                .filter(r -> r.similarityScore() != null && r.similarityScore() >= properties.getSimilarityThreshold())
                .map(r -> new RagCitation(
                        r.id(),
                        r.materialId(),
                        r.materialName(),
                        r.pageOrSection(),
                        snippetOf(r.content()),
                        r.similarityScore()
                ))
                .toList();

        double topScore = rows.stream()
                .map(AiMaterialChunkMapper.ScoredChunkRow::similarityScore)
                .filter(s -> s != null)
                .mapToDouble(Double::doubleValue)
                .max()
                .orElse(0.0);

        boolean refused = citations.isEmpty();
        // 4. 拒答判定：依据不足时不调用 LLM
        String answer = refused ? REFUSAL_MESSAGE : llmClient.generateGroundedAnswer(question, citations);

        // 5. 问答留痕
        long latencyMs = System.currentTimeMillis() - start;
        String citedIds = citations.stream().map(c -> String.valueOf(c.chunkId())).collect(Collectors.joining(","));
        String citationsJson = toCitationsJson(citations);

        AiRagQaLogDO logDO = new AiRagQaLogDO();
        logDO.setCourseId(courseId);
        logDO.setUserId(userId);
        logDO.setQuestion(question);
        logDO.setAnswer(answer);
        logDO.setRefused(refused);
        logDO.setTopScore(BigDecimal.valueOf(topScore).setScale(4, RoundingMode.HALF_UP));
        logDO.setCitedChunkIds(citedIds);
        logDO.setCitationsJson(citationsJson);
        logDO.setLatencyMs(latencyMs);
        qaLogMapper.insert(logDO);

        return new RagAnswerResp(answer, refused, topScore, citations, logDO.getId());
    }

    private static String snippetOf(String content) {
        if (content == null) {
            return "";
        }
        return content.length() <= 160 ? content : content.substring(0, 160) + "...";
    }

    static String toCitationsJson(List<RagCitation> citations) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < citations.size(); i++) {
            RagCitation c = citations.get(i);
            if (i > 0) {
                sb.append(',');
            }
            sb.append(String.format(
                    "{\"chunkId\":%d,\"materialId\":%d,\"materialName\":\"%s\",\"location\":\"%s\",\"score\":%.4f}",
                    c.chunkId(), c.materialId(), escapeJson(c.materialName()), escapeJson(c.location()), c.score()
            ));
        }
        sb.append(']');
        return sb.toString();
    }

    private static String escapeJson(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    public record RagCitation(Long chunkId, Long materialId, String materialName,
                              String location, String snippet, double score) {
    }

    public record RagAnswerResp(String answer, boolean refused, double topScore,
                                List<RagCitation> citations, Long qaLogId) {
    }
}
