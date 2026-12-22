package cn.learnloop.system.system.domain.bo;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 强制改密请求体。
 */
@Data
public class ChangeRequiredPasswordBO {

    @NotBlank(message = "请输入新密码")
    @Size(max = 256, message = "新密码长度超出限制")
    private String newPassword;
}
