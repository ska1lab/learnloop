package cn.learnloop.system.system.domain.bo;

import cn.learnloop.common.pojo.PageParam;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 管理员在线会话分页查询入参（对齐 docs/subsystems/auth-api.md GET /system/sessions）。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class SessionPageQueryBO extends PageParam {

    /** 目标用户 ID（可选） */
    private Long userId;

    /** 登录名或姓名模糊关键词 */
    @Size(max = 64, message = "关键词长度不能超过 64 个字符")
    private String keyword;

    /** 终端类型：Web / Mobile */
    @Size(max = 20, message = "终端类型长度不合法")
    private String clientType;

    /** 登录开始时间（UTC ISO-8601） */
    @Size(max = 64, message = "开始时间格式不合法")
    private String loginFrom;

    /** 登录结束时间（UTC ISO-8601） */
    @Size(max = 64, message = "结束时间格式不合法")
    private String loginTo;
}
