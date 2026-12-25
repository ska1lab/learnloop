package cn.learnloop.framework.handler;

import cn.learnloop.common.domain.BaseEntity;
import com.baomidou.mybatisplus.core.handlers.MetaObjectHandler;
import org.apache.ibatis.reflection.MetaObject;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * MyBatis-Plus 审计字段自动填充处理器（适配 {@link BaseEntity}，统一写入 UTC 微秒精度时间）。
 */
public class DefaultDBFieldHandler implements MetaObjectHandler {

    private final CurrentUserIdSupplier userIdSupplier;
    private final Clock clock;

    public DefaultDBFieldHandler(CurrentUserIdSupplier userIdSupplier) {
        this(userIdSupplier, Clock.systemUTC());
    }

    public DefaultDBFieldHandler(CurrentUserIdSupplier userIdSupplier, Clock clock) {
        this.userIdSupplier = userIdSupplier;
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    public void insertFill(MetaObject metaObject) {
        if (Objects.isNull(metaObject) || !(metaObject.getOriginalObject() instanceof BaseEntity entity)) {
            return;
        }
        LocalDateTime now = nowUtcMicros();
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
            setFieldValByName("updateTime", nowUtcMicros(), metaObject);
        }
        Object currentUpdater = getFieldValByName("updater", metaObject);
        String userId = currentUserId();
        if (Objects.nonNull(userId) && Objects.isNull(currentUpdater)) {
            setFieldValByName("updater", userId, metaObject);
        }
    }

    private LocalDateTime nowUtcMicros() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
    }

    private String currentUserId() {
        if (userIdSupplier == null) {
            return "";
        }
        return userIdSupplier.getCurrentUserId().orElse("");
    }
}
