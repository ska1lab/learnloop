package cn.learnloop.framework.mybatis.core.handler;

import cn.learnloop.framework.mybatis.core.dataobject.BaseDO;
import org.apache.ibatis.reflection.DefaultReflectorFactory;
import org.apache.ibatis.reflection.MetaObject;
import org.apache.ibatis.reflection.factory.DefaultObjectFactory;
import org.apache.ibatis.reflection.wrapper.DefaultObjectWrapperFactory;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class DefaultDBFieldHandlerTest {

    static class SampleDO extends BaseDO {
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
        SampleDO sample = new SampleDO();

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
        SampleDO sample = new SampleDO();

        handler.updateFill(metaObjectOf(sample));

        assertNotNull(sample.getUpdateTime());
        assertEquals("2002", sample.getUpdater());
        assertNull(sample.getCreateTime());
    }
}
