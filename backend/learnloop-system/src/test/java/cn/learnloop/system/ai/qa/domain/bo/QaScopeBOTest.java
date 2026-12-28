package cn.learnloop.system.ai.qa.domain.bo;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class QaScopeBOTest {

    @Test
    void parsesOnlyIntegralIdentifiersAndRejectsFractionalOrMalformedValues() {
        QaScopeBO bo = new QaScopeBO();
        bo.setMaterialIds(List.of(1, "2", 3L, BigInteger.valueOf(4), new BigDecimal("5")));
        assertEquals(List.of(1L, 2L, 3L, 4L, 5L), bo.getMaterialIds());
        bo.setKnowledgePointId(" 6 ");
        assertEquals(6L, bo.getKnowledgePointId());
        bo.setKnowledgePointId(null);
        assertNull(bo.getKnowledgePointId());

        assertThrows(IllegalArgumentException.class, () -> bo.setKnowledgePointId(1.9));
        assertThrows(IllegalArgumentException.class, () -> bo.setKnowledgePointId("1.5"));
        assertThrows(IllegalArgumentException.class, () -> bo.setKnowledgePointId("abc"));
        assertThrows(IllegalArgumentException.class, () -> bo.setMaterialIds(List.of(1.5)));
        assertThrows(IllegalArgumentException.class, () -> bo.setMaterialIds(List.of(" ")));
    }
}
