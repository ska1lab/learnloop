package cn.learnloop.module.system.controller.admin.user.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 用户响应对象（严禁暴露密码哈希）。
 */
@Data
public class UserRespVO {

    private Long id;
    private String username;
    private String nickname;
    private String userType;
    private String email;
    private Long deptId;
    private Long classId;
    private Integer status;
    private LocalDateTime createTime;
}
