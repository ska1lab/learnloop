package cn.learnloop.system.system.domain.bo;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 登录请求参数（仅接受 username 与 password，不信任客户端声明的角色或终端）。
 */
@Data
public class LoginBO {

    @NotBlank(message = "请输入登录名")
    @Size(max = 64, message = "登录名长度不能超过 64")
    private String username;

    @NotBlank(message = "请输入密码")
    @Size(max = 256, message = "密码长度超出限制")
    private String password;
}
