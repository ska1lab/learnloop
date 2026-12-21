package cn.learnloop.framework.mybatis.core.handler;

import cn.learnloop.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.core.handlers.MetaObjectHandler;
import org.apache.ibatis.reflection.MetaObject;

import java.time.LocalDateTime;
import java.util.Objects;

/**
 * MyBatis-Plus 审计字段自动填充处理器。
 */
public class DefaultDBFieldHandler implements MetaObjectHandler {

    private final CurrentUserIdSupplier userIdSupplier;

    public DefaultDBFieldHandler(CurrentUserIdSupplier userIdSupplier) {
        this.userIdSupplier = userIdSupplier;
    }

    @Override
    public void insertFill(MetaObject metaObject) {
        if (Objects.isNull(metaObject) || !(metaObject.getOriginalObject() instanceof BaseDO baseDO)) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        if (Objects.isNull(baseDO.getCreateTime())) {
            baseDO.setCreateTime(now);
        }
        if (Objects.isNull(baseDO.getUpdateTime())) {
            baseDO.setUpdateTime(now);
        }
        String userId = currentUserId();
        if (Objects.isNull(baseDO.getCreator())) {
            baseDO.setCreator(userId);
        }
        if (Objects.isNull(baseDO.getUpdater())) {
            baseDO.setUpdater(userId);
        }
        if (Objects.isNull(baseDO.getDeleted())) {
            baseDO.setDeleted(Boolean.FALSE);
        }
    }

    @Override
    public void updateFill(MetaObject metaObject) {
        if (Objects.isNull(metaObject)) {
            return;
        }
        Object currentUpdateTime = getFieldValByName("updateTime", metaObject);
        if (Objects.isNull(currentUpdateTime)) {
            setFieldValByName("updateTime", LocalDateTime.now(), metaObject);
        }
        Object currentUpdater = getFieldValByName("updater", metaObject);
        String userId = currentUserId();
        if (Objects.nonNull(userId) && Objects.isNull(currentUpdater)) {
            setFieldValByName("updater", userId, metaObject);
        }
    }

    private String currentUserId() {
        if (userIdSupplier == null) {
            return "";
        }
        return userIdSupplier.getCurrentUserId().orElse("");
    }
}
