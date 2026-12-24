package cn.learnloop.system.system.service.profile;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.AuthErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.system.domain.bo.ChangePasswordBO;
import cn.learnloop.system.system.domain.bo.UpdateProfileBO;
import cn.learnloop.system.system.domain.entity.SysUser;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.domain.enums.UserStatus;
import cn.learnloop.system.system.domain.vo.UserProfileVO;
import cn.learnloop.system.system.domain.vo.UserQueryRow;
import cn.learnloop.system.system.mapper.SysRoleMapper;
import cn.learnloop.system.system.mapper.SysUserMapper;
import cn.learnloop.system.system.service.ContactFieldValidator;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.AuthRateLimiter;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import cn.learnloop.system.system.service.auth.PasswordPolicyValidator;
import cn.learnloop.system.system.service.auth.UserSessionRevocationService;
import cn.learnloop.system.system.service.user.UserProfileAssembler;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 双端共享个人中心资料服务实现。
 * <p>更新联系方式不递增凭据版本、不撤销任何会话，仅在同一事务内记录脱敏的 {@code USER_UPDATED} 审计（只记字段名，不记 PII 原文）。</p>
 * <p>主动改密在事务外执行限流校验、原密码验证与失败审计、密码策略校验和 BCrypt 哈希，
 * 仅用短 {@link TransactionTemplate} 执行加锁改密、全会话撤销与 {@code PASSWORD_CHANGED} 审计。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProfileServiceImpl implements IProfileService {

    private final SysUserMapper sysUserMapper;
    private final SysRoleMapper sysRoleMapper;
    private final UserProfileAssembler userProfileAssembler;
    private final AuditLogService auditLogService;
    private final PasswordEncoder passwordEncoder;
    private final PasswordPolicyValidator passwordPolicyValidator;
    private final AuthRateLimiter authRateLimiter;
    private final UserSessionRevocationService userSessionRevocationService;
    private final PlatformTransactionManager transactionManager;

    @Override
    public UserProfileVO getMyProfile(LoginUser actor) {
        Long userId = requireUserId(actor);
        UserQueryRow row = sysUserMapper.selectUserDetailRowById(userId);
        if (row == null || !UserStatus.ENABLED.getCode().equals(row.getStatus())) {
            throw new ServiceException(AuthErrorCodeConstants.SESSION_REVOKED);
        }
        List<String> roles = sysRoleMapper.selectRoleCodesByUserId(userId);
        return userProfileAssembler.toUserProfileVO(row, roles == null ? List.of() : roles);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateMyProfile(LoginUser actor, UpdateProfileBO bo, HttpRequestMeta meta, String requestPath) {
        Long userId = requireUserId(actor);
        if (bo == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求体不能为空");
        }
        if (!bo.getUnknownFields().isEmpty()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "仅允许修改手机号和邮箱，禁止修改受限字段");
        }
        if (!bo.isMobilePresent() && !bo.isEmailPresent()) {
            return;
        }

        String normalizedMobile = bo.isMobilePresent()
                ? ContactFieldValidator.normalizeAndValidateMobile(bo.getMobile())
                : null;
        String normalizedEmail = bo.isEmailPresent()
                ? ContactFieldValidator.normalizeAndValidateEmail(bo.getEmail())
                : null;

        LocalDateTime nowUtc = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
        int updated = sysUserMapper.updateMyContactInfo(
                userId,
                bo.isMobilePresent(),
                normalizedMobile,
                bo.isEmailPresent(),
                normalizedEmail,
                String.valueOf(userId),
                nowUtc
        );
        if (updated != 1) {
            throw new ServiceException(AuthErrorCodeConstants.SESSION_REVOKED);
        }

        List<String> changedFields = new ArrayList<>(2);
        if (bo.isMobilePresent()) {
            changedFields.add("mobile");
        }
        if (bo.isEmailPresent()) {
            changedFields.add("email");
        }

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("path", requestPath == null ? "" : requestPath);
        detail.put("updatedFields", String.join(",", changedFields));
        if (actor.getClientType() != null) {
            detail.put("clientType", actor.getClientType());
        }

        auditLogService.recordInCurrentTx(
                AuditEventType.USER_UPDATED,
                userId,
                userId,
                actor.getSessionId(),
                actor.getClientType(),
                meta != null ? AuditLogService.sanitizeIp(meta.clientIp()) : null,
                true,
                "SELF_PROFILE_UPDATED",
                detail
        );
    }

    @Override
    public void changeMyPassword(LoginUser actor, ChangePasswordBO bo, HttpRequestMeta meta, String requestPath) {
        Long userId = requireUserId(actor);
        if (bo == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求体不能为空");
        }
        if (!bo.getUnknownFields().isEmpty()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "仅允许提交原密码和新密码，禁止提交受限字段");
        }
        String oldPassword = bo.getOldPassword();
        String newPassword = bo.getNewPassword();
        if (oldPassword == null || oldPassword.isEmpty()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "原密码不能为空");
        }
        if (newPassword == null || newPassword.isEmpty()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "新密码不能为空");
        }

        String clientIp = meta != null ? AuditLogService.sanitizeIp(meta.clientIp()) : null;
        try {
            authRateLimiter.assertChangePasswordAllowed(userId);
        } catch (ServiceException ex) {
            if (GlobalErrorCodeConstants.TOO_MANY_REQUESTS.code().equals(ex.getCode())) {
                recordPasswordFailureAudit(actor, userId, clientIp, requestPath, "RATE_LIMITED");
            }
            throw ex;
        }

        SysUser user = sysUserMapper.selectById(userId);
        if (user == null || Boolean.TRUE.equals(user.getDeleted()) || !UserStatus.ENABLED.getCode().equals(user.getStatus())) {
            throw new ServiceException(AuthErrorCodeConstants.SESSION_REVOKED);
        }

        // 防御 Spring Security 7 BCryptPasswordEncoder 对超过 72 UTF-8 字节输入抛出 IllegalArgumentException
        boolean oldMatches = oldPassword.getBytes(StandardCharsets.UTF_8).length <= PasswordPolicyValidator.MAX_UTF8_BYTES
                && passwordEncoder.matches(oldPassword, user.getPasswordHash());
        if (!oldMatches) {
            authRateLimiter.recordChangePasswordFailure(userId);
            recordPasswordFailureAudit(actor, userId, clientIp, requestPath, "OLD_PASSWORD_WRONG");
            throw new ServiceException(AuthErrorCodeConstants.OLD_PASSWORD_WRONG);
        }

        passwordPolicyValidator.validate(newPassword, user.getUsername(), user.getPasswordHash(), passwordEncoder);

        String newHash = passwordEncoder.encode(newPassword);
        Long expectedVersion = user.getCredentialVersion();

        TransactionTemplate txTemplate = new TransactionTemplate(transactionManager);
        txTemplate.executeWithoutResult(status -> {
            sysUserMapper.lockUserById(userId);
            SysUser lockedUser = sysUserMapper.selectById(userId);
            if (lockedUser == null
                    || Boolean.TRUE.equals(lockedUser.getDeleted())
                    || !UserStatus.ENABLED.getCode().equals(lockedUser.getStatus())
                    || expectedVersion == null
                    || !expectedVersion.equals(lockedUser.getCredentialVersion())) {
                throw new ServiceException(AuthErrorCodeConstants.SESSION_REVOKED);
            }

            LocalDateTime nowUtc = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
            int updated = sysUserMapper.updatePasswordBySelf(
                    userId,
                    expectedVersion,
                    newHash,
                    String.valueOf(userId),
                    nowUtc
            );
            if (updated != 1) {
                throw new ServiceException(AuthErrorCodeConstants.SESSION_REVOKED);
            }

            int revokedCount = userSessionRevocationService.revokeAllUserSessionsInCurrentTx(
                    userId, userId, "PASSWORD_CHANGED", clientIp);

            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("path", requestPath == null ? "" : requestPath);
            detail.put("reason", "SELF_PASSWORD_CHANGE");
            detail.put("count", revokedCount);
            if (actor.getClientType() != null) {
                detail.put("clientType", actor.getClientType());
            }

            auditLogService.recordInCurrentTx(
                    AuditEventType.PASSWORD_CHANGED,
                    userId,
                    userId,
                    actor.getSessionId(),
                    actor.getClientType(),
                    clientIp,
                    true,
                    "SELF_PASSWORD_CHANGE",
                    detail
            );

            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        authRateLimiter.clearChangePasswordFailures(userId);
                    }
                });
            } else {
                authRateLimiter.clearChangePasswordFailures(userId);
            }
        });
    }

    private void recordPasswordFailureAudit(LoginUser actor,
                                            Long userId,
                                            String clientIp,
                                            String requestPath,
                                            String reasonCode) {
        try {
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("path", requestPath == null ? "" : requestPath);
            detail.put("reason", reasonCode);
            if (actor.getClientType() != null) {
                detail.put("clientType", actor.getClientType());
            }
            auditLogService.recordIndependent(
                    AuditEventType.PASSWORD_CHANGED,
                    userId,
                    userId,
                    actor.getSessionId(),
                    actor.getClientType(),
                    clientIp,
                    false,
                    reasonCode,
                    detail
            );
        } catch (Exception ex) {
            log.warn("[audit][change-password failure audit failed reason={} err={}]",
                    reasonCode, ex.getClass().getSimpleName());
        }
    }

    private static Long requireUserId(LoginUser actor) {
        if (actor == null || actor.getUserId() == null) {
            throw new ServiceException(GlobalErrorCodeConstants.UNAUTHORIZED);
        }
        return actor.getUserId();
    }
}
