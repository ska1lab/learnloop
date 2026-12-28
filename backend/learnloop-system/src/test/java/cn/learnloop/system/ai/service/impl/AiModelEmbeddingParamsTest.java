package cn.learnloop.system.ai.service.impl;

import cn.learnloop.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiModelEmbeddingParamsTest {

    @Test
    void acceptsSupportedEmbeddingBounds() {
        assertDoesNotThrow(() -> AiModelAdminServiceImpl.validateEmbeddingParameters(128, 200));
        assertDoesNotThrow(() -> AiModelAdminServiceImpl.validateEmbeddingParameters(4096, 200));
        assertDoesNotThrow(() -> AiModelAdminServiceImpl.validateEmbeddingParameters(1536, 1_000_000));
    }

    @Test
    void rejectsDimensionsOutsidePgvectorIndexRange() {
        for (Integer invalid : new Integer[]{null, 0, 127, 4097, 8192}) {
            ServiceException ex = assertThrows(ServiceException.class,
                    () -> AiModelAdminServiceImpl.validateEmbeddingParameters(invalid, 512));
            assertEquals(400, ex.getCode());
            assertTrue(ex.getMessage().contains("dimensions"), ex.getMessage());
            assertTrue(ex.getMessage().contains("128") && ex.getMessage().contains("4096"), ex.getMessage());
        }
    }

    @Test
    void rejectsMaxInputLengthBelowChunkingProfileMinimum() {
        for (Integer invalid : new Integer[]{null, 0, 1, 199}) {
            ServiceException ex = assertThrows(ServiceException.class,
                    () -> AiModelAdminServiceImpl.validateEmbeddingParameters(128, invalid));
            assertEquals(400, ex.getCode());
            assertTrue(ex.getMessage().contains("maxInputLength"), ex.getMessage());
            assertTrue(ex.getMessage().contains("200"), ex.getMessage());
        }
    }

    @Test
    void rejectsMaxInputLengthAboveUpperBound() {
        ServiceException ex = assertThrows(ServiceException.class,
                () -> AiModelAdminServiceImpl.validateEmbeddingParameters(128, 1_000_001));
        assertEquals(400, ex.getCode());
        assertTrue(ex.getMessage().contains("1000000"), ex.getMessage());
    }
}
