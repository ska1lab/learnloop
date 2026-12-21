package cn.learnloop.module.system.config;

import cn.learnloop.framework.mybatis.config.LearnLoopMybatisAutoConfiguration;
import cn.learnloop.framework.mybatis.core.handler.CurrentUserIdSupplier;
import cn.learnloop.framework.security.config.LearnLoopSecurityAutoConfiguration;
import cn.learnloop.framework.security.core.SecurityFrameworkUtils;
import cn.learnloop.framework.security.core.service.TokenAuthenticator;
import cn.learnloop.module.system.controller.admin.auth.AuthController;
import cn.learnloop.module.system.controller.admin.dept.DeptController;
import cn.learnloop.module.system.controller.admin.dept.SchoolClassController;
import cn.learnloop.module.system.controller.admin.role.RoleController;
import cn.learnloop.module.system.controller.admin.user.UserController;
import cn.learnloop.module.system.dal.mapper.*;
import cn.learnloop.module.system.dal.redis.OAuth2TokenRedisDAO;
import cn.learnloop.module.system.service.auth.AuthProperties;
import cn.learnloop.module.system.service.auth.AuthService;
import cn.learnloop.module.system.service.auth.AuthServiceImpl;
import cn.learnloop.module.system.service.auth.RedisPgTokenAuthenticator;
import cn.learnloop.module.system.service.permission.PermissionService;
import cn.learnloop.module.system.service.permission.PermissionServiceImpl;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * system 模块自动装配：Mapper 扫描、双 Token 认证器、权限服务、审计用户提供者与 REST 控制器。
 */
@AutoConfiguration(before = {
        LearnLoopSecurityAutoConfiguration.class,
        LearnLoopMybatisAutoConfiguration.class
})
@EnableConfigurationProperties(AuthProperties.class)
@MapperScan("cn.learnloop.module.system.dal.mapper")
@Import({
        AuthController.class,
        UserController.class,
        DeptController.class,
        SchoolClassController.class,
        RoleController.class
})
public class LearnLoopSystemAutoConfiguration {

    @Bean
    public OAuth2TokenRedisDAO oAuth2TokenRedisDAO(RedisTemplate<String, Object> redisTemplate) {
        return new OAuth2TokenRedisDAO(redisTemplate);
    }

    @Bean
    public PermissionService permissionService(SystemUserRoleMapper userRoleMapper,
                                               SystemRoleMapper roleMapper,
                                               SystemRoleMenuMapper roleMenuMapper,
                                               SystemMenuMapper menuMapper) {
        return new PermissionServiceImpl(userRoleMapper, roleMapper, roleMenuMapper, menuMapper);
    }

    @Bean
    public TokenAuthenticator tokenAuthenticator(OAuth2TokenRedisDAO tokenRedisDAO,
                                                 OAuth2AccessTokenMapper accessTokenMapper,
                                                 SystemUserMapper userMapper,
                                                 PermissionService permissionService) {
        return new RedisPgTokenAuthenticator(tokenRedisDAO, accessTokenMapper, userMapper, permissionService);
    }

    @Bean
    public AuthService authService(SystemUserMapper userMapper,
                                   OAuth2AccessTokenMapper accessTokenMapper,
                                   OAuth2RefreshTokenMapper refreshTokenMapper,
                                   OAuth2TokenRedisDAO tokenRedisDAO,
                                   PermissionService permissionService,
                                   PasswordEncoder passwordEncoder,
                                   AuthProperties authProperties) {
        return new AuthServiceImpl(userMapper, accessTokenMapper, refreshTokenMapper,
                tokenRedisDAO, permissionService, passwordEncoder, authProperties);
    }

    @Bean
    public CurrentUserIdSupplier currentUserIdSupplier() {
        return () -> SecurityFrameworkUtils.getLoginUser()
                .map(user -> String.valueOf(user.getUserId()));
    }
}
