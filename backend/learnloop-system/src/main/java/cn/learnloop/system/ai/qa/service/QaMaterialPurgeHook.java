package cn.learnloop.system.ai.qa.service;

import cn.learnloop.system.ai.material.service.MaterialPurgeEvent;
import cn.learnloop.system.ai.material.service.MaterialPurgeHook;
import cn.learnloop.system.ai.qa.mapper.QaEvidenceMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * 资料永久清理同事务钩子：清洗该资料在问答证据中的原文/位置/名称副本，
 * 对直接及间接依赖该资料的轮次清除回答正文并保持永久保护，重传同文件也不解锁。
 */
@Component
@Order(60)
@RequiredArgsConstructor
public class QaMaterialPurgeHook implements MaterialPurgeHook {

    private final QaEvidenceMapper evidenceMapper;
    private final Clock clock;

    @Override
    public void onMaterialPurgedInTx(MaterialPurgeEvent event) {
        if (event == null || event.courseId() == null || event.materialId() == null) {
            return;
        }
        LocalDateTime now = LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
        evidenceMapper.markEvidencePurgedByMaterial(event.courseId(), event.materialId(), now);
        List<Long> turnIds = evidenceMapper.selectTurnIdsProtectedByMaterial(event.courseId(), event.materialId());
        if (turnIds != null && !turnIds.isEmpty()) {
            evidenceMapper.clearAnswerTextForTurns(turnIds, now);
        }
    }
}
