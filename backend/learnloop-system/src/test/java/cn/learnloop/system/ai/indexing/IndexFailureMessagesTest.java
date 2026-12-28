package cn.learnloop.system.ai.indexing;

import cn.learnloop.system.ai.indexing.support.IndexFailureMessages;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IndexFailureMessagesTest {

    @Test
    void reasonNeverEchoesRawSupplierText() {
        String raw = "provider said: invalid api key sk-live-secret /tmp/internal/path";
        String reason = IndexFailureMessages.sanitizeReason("AUTHENTICATION", raw);
        assertEquals("向量模型鉴权失败，请检查模型凭据配置", reason);
        assertFalse(reason.contains("sk-live-secret"));
        assertFalse(reason.contains("provider"));
    }

    @Test
    void unknownCodeUsesGenericFallbackAndBlankHandled() {
        assertTrue(IndexFailureMessages.sanitizeReason("SOME_PROVIDER_CODE", "raw").contains("索引任务失败"));
        assertNull(IndexFailureMessages.sanitizeReason(null, "raw"));
        assertNull(IndexFailureMessages.sanitizeReason("  ", "raw"));
    }

    @Test
    void codeIsTrimmedAndTruncated() {
        assertEquals("UNKNOWN", IndexFailureMessages.normalizeCode(null));
        assertEquals("UNKNOWN", IndexFailureMessages.normalizeCode("   "));
        assertEquals("TIMEOUT", IndexFailureMessages.normalizeCode("  TIMEOUT "));
        String longCode = "A".repeat(100);
        assertEquals(64, IndexFailureMessages.normalizeCode(longCode).length());
        assertEquals("当前向量模型配置不支持索引", IndexFailureMessages.reasonFor("CONFIG_UNSUPPORTED"));
    }
}
