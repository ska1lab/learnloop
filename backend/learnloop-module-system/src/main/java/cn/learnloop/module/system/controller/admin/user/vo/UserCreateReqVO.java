package cn.learnloop.module.system.controller.admin.user.vo;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.Set;

@Data
public class UserCreateReqVO {

    @NotBlank(message = "用户名不能为空")
    @Size(min = 3, max = 64, message = "用户名长度须在 3 到 64 之间")
    private String username;

    @NotBlank(message = "密码不能为空")
    @Size(min = 6, max = 64, message = "密码长度须在 6 到 64 之间")
    private String password;

    @NotBlank(message = "昵称不能为空")
    private String nickname;

    @NotBlank(message = "用户类型不能为空")
    @Pattern(regexp = "student|teacher|admin", message = "用户类型仅支持 student / teacher / admin")
    private String userType;

    private String email;
    private Long deptId;
    private Long classId;
    private Set<Long> roleIds;
}
