package cn.learnloop.module.system.controller.admin.auth.vo;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class AuthLoginRespVO {

    private Long userId;
    private String userType;
    private String accessToken;
    private String refreshToken;
    private LocalDateTime expiresTime;
}
