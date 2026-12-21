package cn.learnloop.module.infra.dal.dataobject;

import cn.learnloop.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("infra_audit_log")
public class InfraAuditLogDO extends BaseDO {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private String username;
    private String action;
    private String resource;
    private Long courseId;
    /** SUCCESS / DENIED / FAILED */
    private String result;
    /** 脱敏后的详情信息 */
    private String detail;
    private String ip;
    private String userAgent;
    private LocalDateTime occurredAt;
}
