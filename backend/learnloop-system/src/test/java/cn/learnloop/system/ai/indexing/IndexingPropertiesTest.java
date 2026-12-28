package cn.learnloop.system.ai.indexing;

import cn.learnloop.system.ai.indexing.config.IndexingProperties;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IndexingPropertiesTest {

    @Test
    void defaultsHaveRenewStrictlyShorterThanLease() {
        IndexingProperties properties = new IndexingProperties();
        assertDoesNotThrow(properties::validate);
        assertTrue(properties.getRenew().compareTo(properties.getLease()) < 0);
    }

    @Test
    void rejectsRenewEqualToLease() {
        IndexingProperties properties = new IndexingProperties();
        properties.setLease(Duration.ofSeconds(30));
        properties.setRenew(Duration.ofSeconds(30));
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, properties::validate);
        assertTrue(ex.getMessage().contains("renew"), ex.getMessage());
    }

    @Test
    void rejectsRenewLongerThanLease() {
        IndexingProperties properties = new IndexingProperties();
        properties.setLease(Duration.ofSeconds(10));
        properties.setRenew(Duration.ofSeconds(30));
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, properties::validate);
        assertTrue(ex.getMessage().contains("renew"), ex.getMessage());
    }

    @Test
    void acceptsRenewShorterThanLease() {
        IndexingProperties properties = new IndexingProperties();
        properties.setLease(Duration.ofSeconds(10));
        properties.setRenew(Duration.ofSeconds(9));
        assertDoesNotThrow(properties::validate);
    }
}
