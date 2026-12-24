package cn.learnloop.system.system.service.profile;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.AuthErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.system.domain.bo.UpdateProfileBO;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.domain.enums.UserStatus;
import cn.learnloop.system.system.domain.vo.UserProfileVO;
import cn.learnloop.system.system.domain.vo.UserQueryRow;
import cn.learnloop.system.system.mapper.SysRoleMapper;
import cn.learnloop.system.system.mapper.SysUserMapper;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import cn.learnloop.system.system.service.user.UserProfileAssembler;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 双端共享个人中心资料服务实现。
 * <p>更新联系方式不递增凭据版本、不撤销任何会话，仅在同一事务内记录脱敏的 {@code USER_UPDATED} 审计（只记字段名，不记 PII 原文）。</p>
 */
@Service
@RequiredArgsConstructor
public class ProfileServiceImpl implements IProfileService {

    private static final int MAX_MOBILE_LENGTH = 32;
    private static final int MAX_EMAIL_LENGTH = 254;
    private static final Pattern MOBILE_PATTERN = Pattern.compile("^1[3-9]\\d{9}$");
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");

    private final SysUserMapper sysUserMapper;
    private final SysRoleMapper sysRoleMapper;
    private final UserProfileAssembler userProfileAssembler;
    private final AuditLogService auditLogService;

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

        String normalizedMobile = bo.isMobilePresent() ? normalizeAndValidateMobile(bo.getMobile()) : null;
        String normalizedEmail = bo.isEmailPresent() ? normalizeAndValidateEmail(bo.getEmail()) : null;

        LocalDateTime nowUtc = LocalDateTime.now(ZoneOffset.UTC);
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

    private static Long requireUserId(LoginUser actor) {
        if (actor == null || actor.getUserId() == null) {
            throw new ServiceException(GlobalErrorCodeConstants.UNAUTHORIZED);
        }
        return actor.getUserId();
    }

    private static String normalizeAndValidateMobile(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.strip();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > MAX_MOBILE_LENGTH || !MOBILE_PATTERN.matcher(trimmed).matches()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "手机号格式不正确");
        }
        return trimmed;
    }

    private static String normalizeAndValidateEmail(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.strip();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > MAX_EMAIL_LENGTH || !EMAIL_PATTERN.matcher(trimmed).matches()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "邮箱格式不正确");
        }
        return trimmed;
    }
}
