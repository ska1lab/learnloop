package cn.learnloop.module.system.dal.dataobject;

import cn.learnloop.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;

@Data
@EqualsAndHashCode(callSuper = true)
@ToString(exclude = "password")
@TableName("system_users")
public class SystemUserDO extends BaseDO {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String username;
    /** BCrypt 密码哈希（禁止出现在日志与响应体） */
    private String password;
    private String nickname;
    /** student / teacher / admin */
    private String userType;
    private String email;
    private Long deptId;
    private Long classId;
    /** 0 启用，1 禁用 */
    private Integer status;
}
