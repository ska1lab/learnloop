package cn.learnloop.module.infra.service.audit;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuditSensitiveDataMaskerTest {

    @Test
    void masksJsonAndKeyValueSecrets() {
        String rawJson = "{\"username\":\"alice\",\"password\":\"s3cr3t\",\"apiKey\":\"sk-1234567890\"}";
        String maskedJson = AuditSensitiveDataMasker.mask(rawJson);
        assertFalse(maskedJson.contains("s3cr3t"));
        assertFalse(maskedJson.contains("sk-1234567890"));
        assertTrue(maskedJson.contains("alice"));

        String rawKv = "user=alice password=myPass accessToken=tok123 action=login";
        String maskedKv = AuditSensitiveDataMasker.mask(rawKv);
        assertFalse(maskedKv.contains("myPass"));
        assertFalse(maskedKv.contains("tok123"));
        assertTrue(maskedKv.contains("user=alice"));
    }
}
