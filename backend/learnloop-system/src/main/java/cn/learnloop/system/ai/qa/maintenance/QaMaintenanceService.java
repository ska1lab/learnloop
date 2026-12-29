package cn.learnloop.system.ai.qa.maintenance;

import cn.learnloop.system.ai.qa.config.QaProperties;
import cn.learnloop.system.ai.qa.domain.entity.RagConversation;
import cn.learnloop.system.ai.qa.mapper.QaConversationMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * 已删除会话 30 天后的永久清理：分批可重入清除问题、回答、证据、引用与历史依赖，仅保留最小会话标识。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class QaMaintenanceService {

    private final QaConversationMapper conversationMapper;
    private final QaProperties properties;
    private final PlatformTransactionManager transactionManager;
    private final Clock clock;

    public int runOnce() {
        LocalDateTime now = nowUtc();
        LocalDateTime cutoff = now.minus(properties.getDeletedConversationRetention());
        int batchSize = Math.max(1, properties.getMaintenance().getBatchSize());
        int maxBatches = Math.max(1, properties.getMaintenance().getMaxBatchesPerRun());
        int purged = 0;
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        for (int batch = 0; batch < maxBatches; batch++) {
            List<Long> ids = conversationMapper.selectDeletedDueForPurge(cutoff, batchSize);
            if (ids == null || ids.isEmpty()) {
                break;
            }
            int batchPurged = 0;
            for (Long id : ids) {
                try {
                    Integer result = tx.execute(status -> purgeOne(id, cutoff, now));
                    if (result != null && result == 1) {
                        purged++;
                        batchPurged++;
                    }
                } catch (RuntimeException ex) {
                    log.warn("[qa][conversation purge failed id={} err={}]", id, ex.getClass().getSimpleName());
                }
            }
            if (batchPurged == 0 || ids.size() < batchSize) {
                break;
            }
        }
        return purged;
    }

    private int purgeOne(Long id, LocalDateTime cutoff, LocalDateTime now) {
        RagConversation conversation = conversationMapper.selectByIdForUpdate(id);
        if (conversation == null
                || !Boolean.TRUE.equals(conversation.getDeleted())
                || conversation.getPurgedAt() != null
                || conversation.getDeletedAt() == null
                || conversation.getDeletedAt().isAfter(cutoff)) {
            return 0;
        }
        List<Long> activeTurns = conversationMapper.selectActiveTurnIdsByConversation(id);
        if (activeTurns != null && !activeTurns.isEmpty()) {
            return 0;
        }
        conversationMapper.deleteConversationMaterialsByConversation(id);
        conversationMapper.deleteTurnsByConversation(id);
        return conversationMapper.markPurged(id, "qa-maintenance", now);
    }

    public LocalDateTime nowUtc() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
    }
}
