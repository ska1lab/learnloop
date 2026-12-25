package cn.learnloop.system.system.domain.bo;

import cn.learnloop.common.pojo.PageParam;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 管理员安全审计日志分页查询入参（对齐 docs/subsystems/auth-api.md GET /system/audit-logs）。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class AuditLogPageQueryBO extends PageParam {

    /** 操作者用户 ID（可选） */
    private Long actorUserId;

    /** 操作者登录名或姓名模糊关键词 */
    @Size(max = 64, message = "操作者关键词长度不能超过 64 个字符")
    private String actorKeyword;

    /** 目标用户 ID（可选） */
    private Long targetUserId;

    /** 目标用户登录名或姓名模糊关键词 */
    @Size(max = 64, message = "目标用户关键词长度不能超过 64 个字符")
    private String targetKeyword;

    /** 安全审计事件类型编码 */
    @Size(max = 64, message = "事件类型长度不合法")
    private String eventType;

    /** 事件结果：SUCCESS / FAILURE */
    @Size(max = 20, message = "结果长度不合法")
    private String result;

    /** 发生开始时间（UTC ISO-8601） */
    @Size(max = 64, message = "开始时间格式不合法")
    private String occurredFrom;

    /** 发生结束时间（UTC ISO-8601） */
    @Size(max = 64, message = "结束时间格式不合法")
    private String occurredTo;
}
