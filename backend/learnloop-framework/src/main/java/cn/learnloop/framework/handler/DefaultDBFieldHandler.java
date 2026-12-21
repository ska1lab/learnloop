package cn.learnloop.framework.handler;

import cn.learnloop.common.domain.BaseEntity;
import com.baomidou.mybatisplus.core.handlers.MetaObjectHandler;
import org.apache.ibatis.reflection.MetaObject;

import java.time.LocalDateTime;
import java.util.Objects;

/**
 * MyBatis-Plus 审计字段自动填充处理器（适配 {@link BaseEntity}）。
 */
public class DefaultDBFieldHandler implements MetaObjectHandler {

    private final CurrentUserIdSupplier userIdSupplier;

    public DefaultDBFieldHandler(CurrentUserIdSupplier userIdSupplier) {
        this.userIdSupplier = userIdSupplier;
    }

    @Override
    public void insertFill(MetaObject metaObject) {
        if (Objects.isNull(metaObject) || !(metaObject.getOriginalObject() instanceof BaseEntity entity)) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        if (Objects.isNull(entity.getCreateTime())) {
            entity.setCreateTime(now);
        }
        if (Objects.isNull(entity.getUpdateTime())) {
            entity.setUpdateTime(now);
        }
        String userId = currentUserId();
        if (Objects.isNull(entity.getCreator())) {
            entity.setCreator(userId);
        }
        if (Objects.isNull(entity.getUpdater())) {
            entity.setUpdater(userId);
        }
        if (Objects.isNull(entity.getDeleted())) {
            entity.setDeleted(Boolean.FALSE);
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
