package cn.learnloop.system.ai.service.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiSpaceKeyTest {

    @Test
    void sameDimensionDifferentModelsProduceDifferentSpaceKeys() {
        String keyA = AiSpaceKey.compute("OPENAI_COMPATIBLE", "text-embedding-3-small", "text-embedding-3-small", 1536, "v1");
        String keyB = AiSpaceKey.compute("OPENAI_COMPATIBLE", "bge-m3", "bge-m3", 1536, "v1");
        assertEquals(64, keyA.length());
        assertTrue(keyA.matches("[0-9a-f]{64}"));
        assertNotEquals(keyA, keyB);
    }

    @Test
    void keyIsDeterministicAndSensitiveToEveryDimension() {
        String base = AiSpaceKey.compute("OPENAI_COMPATIBLE", "m1", "rev1", 768, "v1");
        assertEquals(base, AiSpaceKey.compute("OPENAI_COMPATIBLE", "m1", "rev1", 768, "v1"));
        assertNotEquals(base, AiSpaceKey.compute("OTHER", "m1", "rev1", 768, "v1"));
        assertNotEquals(base, AiSpaceKey.compute("OPENAI_COMPATIBLE", "m2", "rev1", 768, "v1"));
        assertNotEquals(base, AiSpaceKey.compute("OPENAI_COMPATIBLE", "m1", "rev2", 768, "v1"));
        assertNotEquals(base, AiSpaceKey.compute("OPENAI_COMPATIBLE", "m1", "rev1", 1024, "v1"));
        assertNotEquals(base, AiSpaceKey.compute("OPENAI_COMPATIBLE", "m1", "rev1", 768, "v2"));
    }

    @Test
    void rejectsIncompleteIdentity() {
        assertThrows(IllegalArgumentException.class, () -> AiSpaceKey.compute("", "m", "r", 8, "v1"));
        assertThrows(IllegalArgumentException.class, () -> AiSpaceKey.compute("p", " ", "r", 8, "v1"));
        assertThrows(IllegalArgumentException.class, () -> AiSpaceKey.compute("p", "m", null, 8, "v1"));
        assertThrows(IllegalArgumentException.class, () -> AiSpaceKey.compute("p", "m", "r", 0, "v1"));
        assertThrows(IllegalArgumentException.class, () -> AiSpaceKey.compute("p", "m", "r", 8, " "));
    }
}
