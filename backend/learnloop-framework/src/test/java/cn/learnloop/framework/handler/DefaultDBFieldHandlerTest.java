package cn.learnloop.framework.handler;

import cn.learnloop.common.domain.BaseEntity;
import org.apache.ibatis.reflection.DefaultReflectorFactory;
import org.apache.ibatis.reflection.MetaObject;
import org.apache.ibatis.reflection.factory.DefaultObjectFactory;
import org.apache.ibatis.reflection.wrapper.DefaultObjectWrapperFactory;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.TimeZone;

import static org.junit.jupiter.api.Assertions.*;

class DefaultDBFieldHandlerTest {

    static class SampleEntity extends BaseEntity {
    }

    private MetaObject metaObjectOf(Object target) {
        return MetaObject.forObject(
                target,
                new DefaultObjectFactory(),
                new DefaultObjectWrapperFactory(),
                new DefaultReflectorFactory()
        );
    }

    @Test
    void insertFillPopulatesAuditFieldsAndDeletedFalse() {
        DefaultDBFieldHandler handler = new DefaultDBFieldHandler(() -> Optional.of("1001"));
        SampleEntity sample = new SampleEntity();

        handler.insertFill(metaObjectOf(sample));

        assertNotNull(sample.getCreateTime());
        assertNotNull(sample.getUpdateTime());
        assertEquals("1001", sample.getCreator());
        assertEquals("1001", sample.getUpdater());
        assertEquals(Boolean.FALSE, sample.getDeleted());
    }

    @Test
    void updateFillPopulatesUpdateTimeAndUpdater() {
        DefaultDBFieldHandler handler = new DefaultDBFieldHandler(() -> Optional.of("2002"));
        SampleEntity sample = new SampleEntity();

        handler.updateFill(metaObjectOf(sample));

        assertNotNull(sample.getUpdateTime());
        assertEquals("2002", sample.getUpdater());
        assertNull(sample.getCreateTime());
    }

    @Test
    void insertAndUpdateFillAlwaysUseUtcTruncatedToMicrosAcrossJvmTimeZones() {
        TimeZone original = TimeZone.getDefault();
        try {
            DefaultDBFieldHandler handler = new DefaultDBFieldHandler(() -> Optional.of("3003"));

            TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
            Instant nyBefore = Instant.now().truncatedTo(ChronoUnit.MICROS);
            SampleEntity nySample = new SampleEntity();
            handler.insertFill(metaObjectOf(nySample));
            Instant nyAfter = Instant.now().truncatedTo(ChronoUnit.MICROS);

            assertWithinUtcRange(nySample.getCreateTime(), nyBefore, nyAfter, "America/New_York insert createTime");
            assertWithinUtcRange(nySample.getUpdateTime(), nyBefore, nyAfter, "America/New_York insert updateTime");
            assertEquals(nySample.getCreateTime(), nySample.getUpdateTime());
            assertEquals(0, nySample.getCreateTime().getNano() % 1000, "must be truncated to microsecond precision");

            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"));
            Instant shBefore = Instant.now().truncatedTo(ChronoUnit.MICROS);
            SampleEntity shSample = new SampleEntity();
            handler.updateFill(metaObjectOf(shSample));
            Instant shAfter = Instant.now().truncatedTo(ChronoUnit.MICROS);

            assertWithinUtcRange(shSample.getUpdateTime(), shBefore, shAfter, "Asia/Shanghai update updateTime");
            assertEquals(0, shSample.getUpdateTime().getNano() % 1000, "must be truncated to microsecond precision");
        } finally {
            TimeZone.setDefault(original);
        }
    }

    private static void assertWithinUtcRange(LocalDateTime actual, Instant before, Instant after, String label) {
        assertNotNull(actual, label + " must not be null");
        Instant actualUtc = actual.toInstant(ZoneOffset.UTC);
        assertFalse(actualUtc.isBefore(before), label + " expected >= " + before + " but was " + actualUtc);
        assertFalse(actualUtc.isAfter(after), label + " expected <= " + after + " but was " + actualUtc);
    }
}
