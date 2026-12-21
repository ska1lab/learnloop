package cn.learnloop.module.system.service.auth;

import cn.learnloop.framework.security.core.LoginUser;
import cn.learnloop.framework.security.core.service.TokenAuthenticator;
import cn.learnloop.module.system.dal.dataobject.OAuth2AccessTokenDO;
import cn.learnloop.module.system.dal.dataobject.SystemUserDO;
import cn.learnloop.module.system.dal.mapper.OAuth2AccessTokenMapper;
import cn.learnloop.module.system.dal.mapper.SystemUserMapper;
import cn.learnloop.module.system.dal.redis.OAuth2TokenRedisDAO;
import cn.learnloop.module.system.service.permission.PermissionService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Optional;

/**
 * 双 Token 认证器：优先读 Redis，未命中回源 PostgreSQL；任意异常/过期/注销一律返回空（fail-closed）。
 */
@Slf4j
public class RedisPgTokenAuthenticator implements TokenAuthenticator {

    private final OAuth2TokenRedisDAO tokenRedisDAO;
    private final OAuth2AccessTokenMapper accessTokenMapper;
    private final SystemUserMapper userMapper;
    private final PermissionService permissionService;

    public RedisPgTokenAuthenticator(OAuth2TokenRedisDAO tokenRedisDAO,
                                     OAuth2AccessTokenMapper accessTokenMapper,
                                     SystemUserMapper userMapper,
                                     PermissionService permissionService) {
        this.tokenRedisDAO = tokenRedisDAO;
        this.accessTokenMapper = accessTokenMapper;
        this.userMapper = userMapper;
        this.permissionService = permissionService;
    }

    @Override
    public Optional<LoginUser> authenticate(String accessToken) {
        if (!StringUtils.hasText(accessToken)) {
            return Optional.empty();
        }
        try {
            Optional<LoginUser> cached = tokenRedisDAO.get(accessToken);
            if (cached.isPresent()) {
                return cached;
            }
            OAuth2AccessTokenDO tokenDO = accessTokenMapper.selectByAccessToken(accessToken);
            if (tokenDO == null || tokenDO.getExpiresTime() == null
                    || tokenDO.getExpiresTime().isBefore(LocalDateTime.now())) {
                return Optional.empty();
            }
            SystemUserDO user = userMapper.selectById(tokenDO.getUserId());
            if (user == null || user.getStatus() == null || user.getStatus() != 0) {
                return Optional.empty();
            }
            LoginUser loginUser = buildLoginUser(user, permissionService);
            Duration remaining = Duration.between(LocalDateTime.now(), tokenDO.getExpiresTime());
            if (!remaining.isNegative() && !remaining.isZero()) {
                tokenRedisDAO.set(accessToken, loginUser, remaining);
            }
            return Optional.of(loginUser);
        } catch (Exception ex) {
            log.warn("[tokenAuthenticator][lookup failed={}]", ex.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    static LoginUser buildLoginUser(SystemUserDO user, PermissionService permissionService) {
        LoginUser loginUser = new LoginUser();
        loginUser.setUserId(user.getId());
        loginUser.setUserType(user.getUserType());
        loginUser.setDeptId(user.getDeptId());
        loginUser.setRoles(permissionService.getUserRoleCodes(user.getId()));
        loginUser.setPermissions(permissionService.getUserPermissions(user.getId()));
        return loginUser;
    }
}
