package cn.learnloop.system.ai.retrieval.support;

import cn.learnloop.system.ai.retrieval.domain.vo.RetrievedChunk;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EvidenceSelectorTest {

    private final EvidenceSelector selector = new EvidenceSelector();

    private static RetrievedChunk chunk(long chunkId, long materialId, double similarity, String content) {
        RetrievedChunk c = new RetrievedChunk();
        c.setChunkId(chunkId);
        c.setMaterialId(materialId);
        c.setVersionId(materialId * 10);
        c.setChunkSetId(materialId * 100);
        c.setChunkIndex((int) chunkId);
        c.setUnitIndex((int) chunkId);
        c.setSpaceId(1L);
        c.setCourseId(1L);
        c.setMaterialName("资料" + materialId);
        c.setVersionNo(1);
        c.setDisplayLocation("第" + chunkId + "页");
        c.setLocation("{}");
        c.setContent(content);
        c.setSimilarity(similarity);
        return c;
    }

    @Test
    void filtersBelowThresholdDeduplicatesOverlappingContentAndRespectsPerMaterialAndGlobalCaps() {
        List<RetrievedChunk> candidates = List.of(
                chunk(1, 1, 0.95, "TCP 是可靠的传输协议"),
                chunk(2, 1, 0.94, " TCP 是可靠的传输协议 "),
                chunk(3, 1, 0.93, "拥塞控制包含慢启动与拥塞避免"),
                chunk(4, 1, 0.92, "滑动窗口实现流量控制"),
                chunk(5, 1, 0.91, "第四条来自同一份资料"),
                chunk(6, 2, 0.90, "UDP 是无连接协议"),
                chunk(7, 3, 0.89, "IP 负责寻址和转发"),
                chunk(8, 4, 0.88, "DNS 负责域名解析"),
                chunk(9, 5, 0.6, "低于阈值的内容"));

        EvidenceSelector.SelectionResult result = selector.select(candidates, 0.65, 5, 3, 1000);

        assertEquals(5, result.selected().size());
        assertTrue(result.selected().stream().noneMatch(c -> c.getChunkId() == 2L));
        assertTrue(result.selected().stream().noneMatch(c -> c.getChunkId() == 9L));
        long material1Count = result.selected().stream().filter(c -> c.getMaterialId() == 1L).count();
        assertEquals(3, material1Count);
        assertTrue(result.decisions().stream().anyMatch(d -> d.chunkId() == 2L && !d.selected()));
    }

    @Test
    void singleMaterialAllowsFiveAndTokenBudgetStopsFurtherSelection() {
        List<RetrievedChunk> candidates = List.of(
                chunk(1, 1, 0.9, "一二三四五六七八九十"),
                chunk(2, 1, 0.89, "甲乙丙丁戊己庚辛壬癸"),
                chunk(3, 1, 0.88, "子丑寅卯辰巳午未申酉"),
                chunk(4, 1, 0.87, "东西南北中发白春夏秋"),
                chunk(5, 1, 0.86, "金木水火土日月星辰云"));
        EvidenceSelector.SelectionResult result = selector.select(candidates, 0.5, 5, 5, 15);
        assertTrue(result.selected().size() >= 1);
        assertTrue(result.selected().size() < 5);
        assertFalse(result.decisions().isEmpty());
    }
}
