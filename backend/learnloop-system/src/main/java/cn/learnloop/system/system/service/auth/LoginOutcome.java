package cn.learnloop.system.system.service.auth;

import cn.learnloop.system.system.domain.vo.LoginVO;

/**
 * 登录结果封装：body 返回给客户端 JSON，rawRefreshToken 仅写入 HttpOnly Cookie。
 */
public record LoginOutcome(LoginVO body, String rawRefreshToken, long refreshMaxAgeSeconds) {
}
