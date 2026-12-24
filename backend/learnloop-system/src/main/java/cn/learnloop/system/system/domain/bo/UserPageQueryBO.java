package cn.learnloop.system.system.domain.bo;

import cn.learnloop.common.pojo.PageParam;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 管理员用户分页查询入参（对齐 docs/subsystems/auth-api.md GET /system/users）。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class UserPageQueryBO extends PageParam {

    /** 登录名或姓名模糊关键词 */
    @Size(max = 64, message = "关键词长度不能超过 64 个字符")
    private String keyword;

    /** 业务身份：student / teacher / admin */
    @Size(max = 20, message = "业务身份长度不合法")
    private String userType;

    /** 账号状态：ENABLED / DISABLED */
    @Size(max = 20, message = "账号状态长度不合法")
    private String status;

    /** 系统角色编码：student / teacher / admin */
    @Size(max = 64, message = "角色编码长度不合法")
    private String roleCode;

    /** 学院模糊匹配 */
    @Size(max = 128, message = "学院长度不能超过 128 个字符")
    private String college;

    /** 学生专业模糊匹配 */
    @Size(max = 128, message = "专业长度不能超过 128 个字符")
    private String major;

    /** 学生年级精确匹配（忽略首尾空白与大小写） */
    @Size(max = 32, message = "年级长度不能超过 32 个字符")
    private String grade;

    /** 学生行政班级模糊匹配 */
    @Size(max = 128, message = "班级长度不能超过 128 个字符")
    private String className;

    /** 教师职称模糊匹配 */
    @Size(max = 64, message = "职称长度不能超过 64 个字符")
    private String professionalTitle;
}
