package cn.learnloop.module.system.service.auth;

import cn.learnloop.framework.common.exception.ServiceException;
import cn.learnloop.framework.security.core.LoginUser;
import cn.learnloop.module.system.controller.admin.auth.vo.AuthLoginReqVO;
import cn.learnloop.module.system.controller.admin.auth.vo.AuthLoginRespVO;
import cn.learnloop.module.system.controller.admin.auth.vo.AuthUserInfoRespVO;
import cn.learnloop.module.system.dal.dataobject.OAuth2AccessTokenDO;
import cn.learnloop.module.system.dal.dataobject.OAuth2RefreshTokenDO;
import cn.learnloop.module.system.dal.dataobject.SystemUserDO;
import cn.learnloop.module.system.dal.mapper.OAuth2AccessTokenMapper;
import cn.learnloop.module.system.dal.mapper.OAuth2RefreshTokenMapper;
import cn.learnloop.module.system.dal.mapper.SystemUserMapper;
import cn.learnloop.module.system.dal.redis.OAuth2TokenRedisDAO;
import cn.learnloop.module.system.enums.SystemErrorCodeConstants;
import cn.learnloop.module.system.service.permission.PermissionService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;

/**
 * 双 Token 认证服务实现（PostgreSQL 持久化 + Redis 缓存，无多租户）。
 */
@Slf4j
public class AuthServiceImpl implements AuthService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final SystemUserMapper userMapper;
    private final OAuth2AccessTokenMapper accessTokenMapper;
    private final OAuth2RefreshTokenMapper refreshTokenMapper;
    private final OAuth2TokenRedisDAO tokenRedisDAO;
    private final PermissionService permissionService;
    private final PasswordEncoder passwordEncoder;
    private final AuthProperties authProperties;

    public AuthServiceImpl(SystemUserMapper userMapper,
                           OAuth2AccessTokenMapper accessTokenMapper,
                           OAuth2RefreshTokenMapper refreshTokenMapper,
                           OAuth2TokenRedisDAO tokenRedisDAO,
                           PermissionService permissionService,
                           PasswordEncoder passwordEncoder,
                           AuthProperties authProperties) {
        this.userMapper = userMapper;
        this.accessTokenMapper = accessTokenMapper;
        this.refreshTokenMapper = refreshTokenMapper;
        this.tokenRedisDAO = tokenRedisDAO;
        this.permissionService = permissionService;
        this.passwordEncoder = passwordEncoder;
        this.authProperties = authProperties;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AuthLoginRespVO login(AuthLoginReqVO reqVO) {
        SystemUserDO user = userMapper.selectByUsername(reqVO.getUsername());
        if (user == null || !passwordEncoder.matches(reqVO.getPassword(), user.getPassword())) {
            log.warn("[login][failed username={}]", reqVO.getUsername());
            throw new ServiceException(SystemErrorCodeConstants.AUTH_LOGIN_BAD_CREDENTIALS);
        }
        if (user.getStatus() == null || user.getStatus() != 0) {
            throw new ServiceException(SystemErrorCodeConstants.AUTH_LOGIN_USER_DISABLED);
        }

        OAuth2RefreshTokenDO refreshTokenDO = createRefreshToken(user);
        OAuth2AccessTokenDO accessTokenDO = createAccessToken(user, refreshTokenDO.getRefreshToken());
        return toLoginResp(accessTokenDO);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AuthLoginRespVO refreshToken(String refreshToken) {
        if (!StringUtils.hasText(refreshToken)) {
            throw new ServiceException(SystemErrorCodeConstants.AUTH_REFRESH_TOKEN_INVALID);
        }
        OAuth2RefreshTokenDO refreshTokenDO = refreshTokenMapper.selectByRefreshToken(refreshToken);
        if (refreshTokenDO == null || refreshTokenDO.getExpiresTime() == null
                || refreshTokenDO.getExpiresTime().isBefore(LocalDateTime.now())) {
            throw new ServiceException(SystemErrorCodeConstants.AUTH_REFRESH_TOKEN_INVALID);
        }
        SystemUserDO user = userMapper.selectById(refreshTokenDO.getUserId());
        if (user == null || user.getStatus() == null || user.getStatus() != 0) {
            throw new ServiceException(SystemErrorCodeConstants.AUTH_LOGIN_USER_DISABLED);
        }

        // 撤销该 refreshToken 下旧的 accessToken（PG + Redis 同步失效）
        List<OAuth2AccessTokenDO> oldTokens = accessTokenMapper.selectListByRefreshToken(refreshToken);
        if (!oldTokens.isEmpty()) {
            tokenRedisDAO.deleteList(oldTokens.stream().map(OAuth2AccessTokenDO::getAccessToken).toList());
            accessTokenMapper.deleteByRefreshToken(refreshToken);
        }

        OAuth2AccessTokenDO newAccessToken = createAccessToken(user, refreshToken);
        return toLoginResp(newAccessToken);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void logout(String accessToken) {
        if (!StringUtils.hasText(accessToken)) {
            return;
        }
        tokenRedisDAO.delete(accessToken);
        OAuth2AccessTokenDO accessTokenDO = accessTokenMapper.selectByAccessToken(accessToken);
        if (accessTokenDO != null) {
            accessTokenMapper.deleteByAccessToken(accessToken);
            if (StringUtils.hasText(accessTokenDO.getRefreshToken())) {
                List<OAuth2AccessTokenDO> siblings =
                        accessTokenMapper.selectListByRefreshToken(accessTokenDO.getRefreshToken());
                tokenRedisDAO.deleteList(siblings.stream().map(OAuth2AccessTokenDO::getAccessToken).toList());
                accessTokenMapper.deleteByRefreshToken(accessTokenDO.getRefreshToken());
                refreshTokenMapper.deleteByRefreshToken(accessTokenDO.getRefreshToken());
            }
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void kickOutUser(Long userId) {
        List<OAuth2AccessTokenDO> accessTokens = accessTokenMapper.selectListByUserId(userId);
        if (!accessTokens.isEmpty()) {
            tokenRedisDAO.deleteList(accessTokens.stream().map(OAuth2AccessTokenDO::getAccessToken).toList());
        }
        accessTokenMapper.deleteByUserId(userId);
        refreshTokenMapper.deleteByUserId(userId);
        log.info("[kickOutUser][userId={} revokedTokens={}]", userId, accessTokens.size());
    }

    @Override
    public AuthUserInfoRespVO getUserInfo(Long userId) {
        SystemUserDO user = userMapper.selectById(userId);
        if (user == null) {
            throw new ServiceException(SystemErrorCodeConstants.USER_NOT_EXISTS);
        }
        AuthUserInfoRespVO vo = new AuthUserInfoRespVO();
        vo.setUserId(user.getId());
        vo.setUsername(user.getUsername());
        vo.setNickname(user.getNickname());
        vo.setUserType(user.getUserType());
        vo.setDeptId(user.getDeptId());
        vo.setClassId(user.getClassId());
        vo.setRoles(permissionService.getUserRoleCodes(user.getId()));
        vo.setPermissions(permissionService.getUserPermissions(user.getId()));
        return vo;
    }

    private OAuth2RefreshTokenDO createRefreshToken(SystemUserDO user) {
        OAuth2RefreshTokenDO token = new OAuth2RefreshTokenDO();
        token.setRefreshToken(generateToken());
        token.setUserId(user.getId());
        token.setUserType(user.getUserType());
        token.setExpiresTime(LocalDateTime.now().plus(authProperties.getRefreshTokenTtl()));
        refreshTokenMapper.insert(token);
        return token;
    }

    private OAuth2AccessTokenDO createAccessToken(SystemUserDO user, String refreshToken) {
        OAuth2AccessTokenDO token = new OAuth2AccessTokenDO();
        token.setAccessToken(generateToken());
        token.setRefreshToken(refreshToken);
        token.setUserId(user.getId());
        token.setUserType(user.getUserType());
        token.setExpiresTime(LocalDateTime.now().plus(authProperties.getAccessTokenTtl()));
        accessTokenMapper.insert(token);

        LoginUser loginUser = RedisPgTokenAuthenticator.buildLoginUser(user, permissionService);
        tokenRedisDAO.set(token.getAccessToken(), loginUser, authProperties.getAccessTokenTtl());
        return token;
    }

    private static AuthLoginRespVO toLoginResp(OAuth2AccessTokenDO token) {
        AuthLoginRespVO resp = new AuthLoginRespVO();
        resp.setUserId(token.getUserId());
        resp.setUserType(token.getUserType());
        resp.setAccessToken(token.getAccessToken());
        resp.setRefreshToken(token.getRefreshToken());
        resp.setExpiresTime(token.getExpiresTime());
        return resp;
    }

    private static String generateToken() {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
