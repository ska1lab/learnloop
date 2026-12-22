package cn.learnloop.system.system.service.bootstrap;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.system.system.domain.entity.SysRole;
import cn.learnloop.system.system.domain.entity.SysUser;
import cn.learnloop.system.system.domain.enums.RoleCode;
import cn.learnloop.system.system.domain.enums.UserStatus;
import cn.learnloop.system.system.domain.enums.UserType;
import cn.learnloop.system.system.mapper.SysRoleMapper;
import cn.learnloop.system.system.mapper.SysUserMapper;
import cn.learnloop.system.system.mapper.SysUserRoleMapper;
import cn.learnloop.system.system.service.UsernameNormalizer;
import cn.learnloop.system.system.service.auth.PasswordPolicyValidator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 首次部署独立管理员幂等初始化服务。
 * <p>已有独立管理员时绝不重复创建或覆盖其密码。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminBootstrapService {

    private final SysUserMapper sysUserMapper;
    private final SysRoleMapper sysRoleMapper;
    private final SysUserRoleMapper sysUserRoleMapper;
    private final PasswordEncoder passwordEncoder;
    private final PasswordPolicyValidator passwordPolicyValidator;
    private final AdminBootstrapProperties properties;

    @Transactional(rollbackFor = Exception.class)
    public boolean initializeIfAbsent() {
        if (sysUserMapper.countFormalIndependentAdmins() > 0) {
            log.info("Formal independent admin account already exists; skipping bootstrap.");
            return false;
        }

        String username = UsernameNormalizer.trimPreservingLeadingZeros(properties.getUsername());
        String password = properties.getPassword() == null ? "" : properties.getPassword();
        boolean hasUsername = !username.isEmpty();
        boolean hasPassword = !password.isEmpty();

        if (!hasUsername && !hasPassword) {
            log.warn("No formal independent admin exists and LEARNLOOP_BOOTSTRAP_ADMIN_USERNAME/PASSWORD are not configured; skipping bootstrap.");
            return false;
        }
        if (!hasUsername || !hasPassword) {
            throw new IllegalStateException(
                    "Both LEARNLOOP_BOOTSTRAP_ADMIN_USERNAME and LEARNLOOP_BOOTSTRAP_ADMIN_PASSWORD must be provided for admin bootstrap.");
        }

        try {
            passwordPolicyValidator.validate(password, username, null, passwordEncoder);
        } catch (ServiceException ex) {
            throw new IllegalStateException("Bootstrap admin password does not satisfy password policy: " + ex.getMessage(), ex);
        }

        SysUser existing = sysUserMapper.selectByNormalizedUsername(username);
        if (existing != null) {
            throw new IllegalStateException("Bootstrap admin username conflicts with an existing account.");
        }

        SysRole adminRole = sysRoleMapper.selectByRoleCode(RoleCode.ADMIN.getCode());
        if (adminRole == null) {
            throw new IllegalStateException("Preset role 'admin' not found. Ensure Flyway migrations have completed.");
        }

        String realName = properties.getRealName() == null || properties.getRealName().isBlank()
                ? "平台管理员"
                : properties.getRealName().strip();

        SysUser admin = new SysUser();
        admin.setUsername(username);
        admin.setPasswordHash(passwordEncoder.encode(password));
        admin.setRealName(realName);
        admin.setUserType(UserType.ADMIN.getCode());
        admin.setStatus(UserStatus.ENABLED.getCode());
        admin.setMustChangePassword(properties.isMustChangePassword());
        admin.setCredentialVersion(1L);
        admin.setCreator("bootstrap");
        admin.setUpdater("bootstrap");
        sysUserMapper.insert(admin);

        sysUserRoleMapper.insertIgnore(admin.getId(), adminRole.getId());
        log.info("Bootstrapped initial independent admin account (userId={}, username={}).", admin.getId(), admin.getUsername());
        return true;
    }
}
