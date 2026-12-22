package cn.learnloop.system.system.domain.entity;

import cn.learnloop.common.domain.BaseEntity;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 平台账号表 {@code sys_user}。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_user")
public class SysUser extends BaseEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String username;

    private String passwordHash;

    private String realName;

    /** student / teacher / admin */
    private String userType;

    private String avatarUrl;

    private String mobile;

    private String email;

    private String college;

    /** ENABLED / DISABLED */
    private String status;

    private Boolean mustChangePassword;

    private Long credentialVersion;

    private LocalDateTime passwordChangedAt;

    private LocalDateTime lastLoginAt;

    private String remark;
}
