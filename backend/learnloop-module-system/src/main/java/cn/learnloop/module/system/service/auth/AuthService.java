package cn.learnloop.module.system.service.auth;

import cn.learnloop.module.system.controller.admin.auth.vo.AuthLoginReqVO;
import cn.learnloop.module.system.controller.admin.auth.vo.AuthLoginRespVO;
import cn.learnloop.module.system.controller.admin.auth.vo.AuthUserInfoRespVO;

public interface AuthService {

    AuthLoginRespVO login(AuthLoginReqVO reqVO);

    AuthLoginRespVO refreshToken(String refreshToken);

    void logout(String accessToken);

    void kickOutUser(Long userId);

    AuthUserInfoRespVO getUserInfo(Long userId);
}
