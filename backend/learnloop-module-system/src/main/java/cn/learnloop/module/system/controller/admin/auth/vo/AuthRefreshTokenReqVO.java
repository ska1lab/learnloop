package cn.learnloop.module.system.controller.admin.auth.vo;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class AuthRefreshTokenReqVO {

    @NotBlank(message = "刷新令牌不能为空")
    private String refreshToken;
}
