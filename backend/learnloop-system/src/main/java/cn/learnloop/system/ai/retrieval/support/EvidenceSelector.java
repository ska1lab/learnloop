package cn.learnloop.system.ai.retrieval.support;

import cn.learnloop.system.ai.qa.support.QaTokenEstimator;
import cn.learnloop.system.ai.retrieval.domain.vo.RetrievedChunk;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashMap;

/**
 * 证据选择：阈值过滤、相同内容/高重叠去重、单资料与全局条数上限、token 预算，
 * 保持按相关性降序并记录每个候选的入选结论。
 */
@Component
public class EvidenceSelector {

    public static final String REASON_SELECTED = "SELECTED";
    public static final String REASON_BELOW_THRESHOLD = "BELOW_THRESHOLD";
    public static final String REASON_DUPLICATE = "DUPLICATE_CONTENT";
    public static final String REASON_MATERIAL_LIMIT = "MATERIAL_LIMIT";
    public static final String REASON_GLOBAL_LIMIT = "GLOBAL_LIMIT";
    public static final String REASON_TOKEN_BUDGET = "TOKEN_BUDGET";

    public record Decision(RetrievedChunk chunk, boolean selected, String reason) {

        public long chunkId() {
            return chunk.getChunkId() == null ? -1L : chunk.getChunkId();
        }
    }

    public record SelectionResult(List<RetrievedChunk> selected, List<Decision> decisions) {
    }

    public SelectionResult select(List<RetrievedChunk> candidates,
                                  double threshold,
                                  int maxSelected,
                                  int maxPerMaterial,
                                  int tokenBudget) {
        List<RetrievedChunk> ordered = new ArrayList<>();
        if (candidates != null) {
            for (RetrievedChunk candidate : candidates) {
                if (candidate != null) {
                    ordered.add(candidate);
                }
            }
        }
        ordered.sort(Comparator.comparing(
                (RetrievedChunk c) -> c.getSimilarity() == null ? Double.NEGATIVE_INFINITY : c.getSimilarity())
                .reversed());
        List<RetrievedChunk> selected = new ArrayList<>();
        List<Decision> decisions = new ArrayList<>();
        Map<Long, Integer> perMaterial = new HashMap<>();
        List<String> selectedNormalized = new ArrayList<>();
        Set<Long> seenChunkIds = new HashSet<>();
        int usedTokens = 0;
        for (RetrievedChunk candidate : ordered) {
            double similarity = candidate.getSimilarity() == null ? Double.NEGATIVE_INFINITY : candidate.getSimilarity();
            if (similarity < threshold) {
                decisions.add(new Decision(candidate, false, REASON_BELOW_THRESHOLD));
                continue;
            }
            if (candidate.getChunkId() != null && !seenChunkIds.add(candidate.getChunkId())) {
                decisions.add(new Decision(candidate, false, REASON_DUPLICATE));
                continue;
            }
            String normalized = normalize(candidate.getContent());
            if (isDuplicate(normalized, selectedNormalized)) {
                decisions.add(new Decision(candidate, false, REASON_DUPLICATE));
                continue;
            }
            long materialId = candidate.getMaterialId() == null ? -1L : candidate.getMaterialId();
            if (perMaterial.getOrDefault(materialId, 0) >= maxPerMaterial) {
                decisions.add(new Decision(candidate, false, REASON_MATERIAL_LIMIT));
                continue;
            }
            if (selected.size() >= maxSelected) {
                decisions.add(new Decision(candidate, false, REASON_GLOBAL_LIMIT));
                continue;
            }
            int tokens = QaTokenEstimator.estimate(candidate.getContent());
            if (usedTokens + tokens > tokenBudget) {
                decisions.add(new Decision(candidate, false, REASON_TOKEN_BUDGET));
                continue;
            }
            selected.add(candidate);
            selectedNormalized.add(normalized);
            usedTokens += tokens;
            perMaterial.merge(materialId, 1, Integer::sum);
            decisions.add(new Decision(candidate, true, REASON_SELECTED));
        }
        return new SelectionResult(List.copyOf(selected), List.copyOf(decisions));
    }

    private static String normalize(String content) {
        if (content == null) {
            return "";
        }
        return content.replaceAll("\\s+", "").toLowerCase();
    }

    private static boolean isDuplicate(String normalized, List<String> selected) {
        if (normalized.isEmpty()) {
            return false;
        }
        for (String prior : selected) {
            if (prior.equals(normalized)) {
                return true;
            }
            String shorter = normalized.length() <= prior.length() ? normalized : prior;
            String longer = normalized.length() <= prior.length() ? prior : normalized;
            if (!shorter.isEmpty()
                    && (double) shorter.length() / (double) longer.length() >= 0.8
                    && longer.contains(shorter)) {
                return true;
            }
        }
        return false;
    }
}
