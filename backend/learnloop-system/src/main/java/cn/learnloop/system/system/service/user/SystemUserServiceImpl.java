package cn.learnloop.system.system.service.user;

import cn.learnloop.common.domain.BaseEntity;
import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.AuthErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.common.exception.enums.SystemErrorCodeConstants;
import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.system.domain.bo.CreateUserBO;
import cn.learnloop.system.system.domain.bo.UpdateUserBO;
import cn.learnloop.system.system.domain.bo.UpdateUserRolesBO;
import cn.learnloop.system.system.domain.bo.UpdateUserStatusBO;
import cn.learnloop.system.system.domain.bo.UserPageFilter;
import cn.learnloop.system.system.domain.bo.UserPageQueryBO;
import cn.learnloop.system.system.domain.entity.SysRole;
import cn.learnloop.system.system.domain.entity.SysStudentProfile;
import cn.learnloop.system.system.domain.entity.SysTeacherProfile;
import cn.learnloop.system.system.domain.entity.SysUser;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.domain.enums.RoleCode;
import cn.learnloop.system.system.domain.enums.UserStatus;
import cn.learnloop.system.system.domain.enums.UserType;
import cn.learnloop.system.system.domain.vo.CreateUserVO;
import cn.learnloop.system.system.domain.vo.ResetPasswordVO;
import cn.learnloop.system.system.domain.vo.RoleVO;
import cn.learnloop.system.system.domain.vo.UserDetailVO;
import cn.learnloop.system.system.domain.vo.UserQueryRow;
import cn.learnloop.system.system.domain.vo.UserRoleCodeRow;
import cn.learnloop.system.system.domain.vo.UserSummaryVO;
import cn.learnloop.system.system.mapper.SysRoleMapper;
import cn.learnloop.system.system.mapper.SysStudentProfileMapper;
import cn.learnloop.system.system.mapper.SysTeacherProfileMapper;
import cn.learnloop.system.system.mapper.SysUserMapper;
import cn.learnloop.system.system.mapper.SysUserRoleMapper;
import cn.learnloop.system.system.service.ContactFieldValidator;
import cn.learnloop.system.system.service.UsernameNormalizer;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import cn.learnloop.system.system.service.auth.TemporaryPasswordGenerator;
import cn.learnloop.system.system.service.auth.UserSessionRevocationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 平台用户管理服务实现。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SystemUserServiceImpl implements ISystemUserService {

    private static final int MAX_REAL_NAME_LENGTH = 64;
    private static final int MAX_COLLEGE_LENGTH = 128;
    private static final int MAX_REMARK_LENGTH = 500;
    private static final int MAX_MAJOR_LENGTH = 128;
    private static final int MAX_GRADE_LENGTH = 32;
    private static final int MAX_CLASS_NAME_LENGTH = 128;
    private static final int MAX_PROFESSIONAL_TITLE_LENGTH = 64;
    private static final String PG_UNIQUE_VIOLATION_SQL_STATE = "23505";

    private final SysUserMapper sysUserMapper;
    private final SysRoleMapper sysRoleMapper;
    private final SysStudentProfileMapper sysStudentProfileMapper;
    private final SysTeacherProfileMapper sysTeacherProfileMapper;
    private final SysUserRoleMapper sysUserRoleMapper;
    private final PasswordEncoder passwordEncoder;
    private final TemporaryPasswordGenerator temporaryPasswordGenerator;
    private final AuditLogService auditLogService;
    private final ManagementScopeGuard managementScopeGuard;
    private final UserProfileAssembler userProfileAssembler;
    private final UserSessionRevocationService userSessionRevocationService;
    private final PlatformTransactionManager transactionManager;

    @Override
    public PageResult<UserSummaryVO> pageUsers(LoginUser actor,
                                               UserPageQueryBO query,
                                               HttpRequestMeta meta,
                                               String requestPath) {
        ManagementScope scope = managementScopeGuard.requireAnyScope(actor, meta, requestPath);

        UserPageFilter filter = buildFilter(query);
        long total = sysUserMapper.countUserPage(filter, scope.name());
        if (total == 0L) {
            return PageResult.empty();
        }

        int pageNo = query.getPageNo();
        int pageSize = query.getPageSize();
        long offset = (long) (pageNo - 1) * pageSize;

        List<UserQueryRow> rows = sysUserMapper.selectUserPage(filter, scope.name(), offset, pageSize);
        if (rows == null || rows.isEmpty()) {
            return PageResult.empty(total);
        }

        List<Long> userIds = rows.stream().map(UserQueryRow::getId).toList();
        Map<Long, List<String>> roleMap = loadRolesByUserIds(userIds);

        List<UserSummaryVO> list = new ArrayList<>(rows.size());
        for (UserQueryRow row : rows) {
            list.add(userProfileAssembler.toSummaryVO(row, roleMap.getOrDefault(row.getId(), List.of())));
        }
        return new PageResult<>(list, total);
    }

    @Override
    public UserDetailVO getUserDetail(LoginUser actor, Long targetUserId, HttpRequestMeta meta, String requestPath) {
        // 先校验操作者本身具备管理范围，再查目标行，避免无权调用方通过 101003 vs 403 探测用户 ID 是否存在
        managementScopeGuard.requireAnyScope(actor, meta, requestPath);

        if (targetUserId == null || targetUserId <= 0) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "用户 ID 不合法");
        }
        UserQueryRow row = sysUserMapper.selectUserDetailRowById(targetUserId);
        if (row == null) {
            throw new ServiceException(SystemErrorCodeConstants.USER_NOT_FOUND);
        }
        List<String> roles = sysRoleMapper.selectRoleCodesByUserId(targetUserId);
        List<String> safeRoles = roles == null ? List.of() : roles;

        managementScopeGuard.assertCanManageTarget(
                actor,
                row.getId(),
                row.getUserType(),
                safeRoles,
                meta,
                requestPath
        );
        return userProfileAssembler.toDetailVO(row, safeRoles);
    }

    @Override
    public CreateUserVO createUser(LoginUser actor, CreateUserBO bo, HttpRequestMeta meta, String requestPath) {
        // 范围校验、入参校验与 BCrypt 计算均在事务外执行，避免嵌套 REQUIRES_NEW 审计在小容量连接池下死锁
        ManagementScope scope = managementScopeGuard.requireAnyScope(actor, meta, requestPath);

        if (bo == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求体不能为空");
        }
        if (bo.hasUnknownFields()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "包含不支持或受限字段");
        }

        String rawUserType = trimToNull(bo.getUserType());
        UserType userType = UserType.fromCode(rawUserType);
        if (userType == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "不支持的业务身份");
        }

        managementScopeGuard.assertCanCreateUserType(scope, actor, userType, meta, requestPath);

        String username = UsernameNormalizer.validateAndNormalizeForStorage(bo.getUsername());
        String realName = requireNonBlankWithMaxLength(bo.getRealName(), MAX_REAL_NAME_LENGTH, "真实姓名不能为空",
                "真实姓名长度不能超过 64 个字符");
        String college = normalizeOptionalWithMaxLength(bo.getCollege(), MAX_COLLEGE_LENGTH, "学院长度不能超过 128 个字符");
        String remark = normalizeOptionalWithMaxLength(bo.getRemark(), MAX_REMARK_LENGTH, "管理员备注长度不能超过 500 个字符");
        String mobile = ContactFieldValidator.normalizeAndValidateMobile(bo.getMobile());
        String email = ContactFieldValidator.normalizeAndValidateEmail(bo.getEmail());

        NormalizedProfiles profiles = validateAndNormalizeProfiles(userType, bo);

        if (sysUserMapper.selectByNormalizedUsername(username) != null) {
            throw new ServiceException(AuthErrorCodeConstants.USERNAME_EXISTS);
        }

        RoleCode baseRoleCode = resolveBaseRoleCode(userType);
        SysRole baseRole = sysRoleMapper.selectByRoleCode(baseRoleCode.getCode());
        if (baseRole == null) {
            throw new IllegalStateException("Preset base role not found: " + baseRoleCode.getCode());
        }

        String tempPassword = temporaryPasswordGenerator.generate();
        String passwordHash = passwordEncoder.encode(tempPassword);
        LocalDateTime nowUtc = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
        String operator = String.valueOf(actor.getUserId());

        SysUser user = new SysUser();
        user.setUsername(username);
        user.setPasswordHash(passwordHash);
        user.setRealName(realName);
        user.setUserType(userType.getCode());
        user.setCollege(college);
        user.setMobile(mobile);
        user.setEmail(email);
        user.setRemark(remark);
        user.setStatus(UserStatus.ENABLED.getCode());
        user.setMustChangePassword(Boolean.TRUE);
        user.setCredentialVersion(1L);
        stampAuditFields(user, operator, nowUtc);

        TransactionTemplate txTemplate = new TransactionTemplate(transactionManager);
        return txTemplate.execute(status -> {
            try {
                sysUserMapper.insert(user);
            } catch (DuplicateKeyException ex) {
                throw new ServiceException(AuthErrorCodeConstants.USERNAME_EXISTS);
            } catch (DataIntegrityViolationException ex) {
                if (isPgUniqueViolation(ex)) {
                    throw new ServiceException(AuthErrorCodeConstants.USERNAME_EXISTS);
                }
                throw ex;
            }

            if (profiles.hasStudentProfile()) {
                SysStudentProfile studentProfile = new SysStudentProfile();
                studentProfile.setUserId(user.getId());
                studentProfile.setMajor(profiles.major());
                studentProfile.setGrade(profiles.grade());
                studentProfile.setClassName(profiles.className());
                stampAuditFields(studentProfile, operator, nowUtc);
                sysStudentProfileMapper.insert(studentProfile);
            } else if (profiles.hasTeacherProfile()) {
                SysTeacherProfile teacherProfile = new SysTeacherProfile();
                teacherProfile.setUserId(user.getId());
                teacherProfile.setProfessionalTitle(profiles.professionalTitle());
                stampAuditFields(teacherProfile, operator, nowUtc);
                sysTeacherProfileMapper.insert(teacherProfile);
            }

            sysUserRoleMapper.insertIgnore(user.getId(), baseRole.getId());

            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("username", user.getUsername());
            detail.put("userType", userType.getCode());
            detail.put("roleCode", baseRoleCode.getCode());
            detail.put("path", requestPath == null ? "" : requestPath);
            if (actor.getClientType() != null) {
                detail.put("clientType", actor.getClientType());
            }

            auditLogService.recordInCurrentTx(
                    AuditEventType.USER_CREATED,
                    actor.getUserId(),
                    user.getId(),
                    actor.getSessionId(),
                    actor.getClientType(),
                    meta != null ? AuditLogService.sanitizeIp(meta.clientIp()) : null,
                    true,
                    null,
                    detail
            );

            return CreateUserVO.builder()
                    .id(String.valueOf(user.getId()))
                    .username(user.getUsername())
                    .temporaryPassword(tempPassword)
                    .build();
        });
    }

    @Override
    public void updateUser(LoginUser actor, Long targetUserId, UpdateUserBO bo, HttpRequestMeta meta, String requestPath) {
        // 范围校验、入参规范化均在事务外执行，避免持锁事务内嵌套 REQUIRES_NEW 审计导致死锁
        managementScopeGuard.requireAnyScope(actor, meta, requestPath);

        if (targetUserId == null || targetUserId <= 0) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "用户 ID 不合法");
        }
        if (bo == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求体不能为空");
        }
        if (bo.hasUnknownFields()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "包含不支持或受限字段");
        }

        UserQueryRow row = requireManagedTarget(actor, targetUserId, meta, requestPath);
        UserType targetUserType = UserType.fromCode(row.getUserType());
        if (targetUserType == null) {
            throw new ServiceException(GlobalErrorCodeConstants.INTERNAL_SERVER_ERROR, "账号业务身份异常");
        }

        String normalizedUsername = bo.isUsernamePresent()
                ? UsernameNormalizer.validateAndNormalizeForStorage(bo.getUsername())
                : null;
        String normalizedRealName = bo.isRealNamePresent()
                ? requireNonBlankWithMaxLength(bo.getRealName(), MAX_REAL_NAME_LENGTH, "真实姓名不能为空",
                        "真实姓名长度不能超过 64 个字符")
                : null;
        String normalizedCollege = bo.isCollegePresent()
                ? normalizeOptionalWithMaxLength(bo.getCollege(), MAX_COLLEGE_LENGTH, "学院长度不能超过 128 个字符")
                : null;
        String normalizedMobile = bo.isMobilePresent()
                ? ContactFieldValidator.normalizeAndValidateMobile(bo.getMobile())
                : null;
        String normalizedEmail = bo.isEmailPresent()
                ? ContactFieldValidator.normalizeAndValidateEmail(bo.getEmail())
                : null;
        String normalizedRemark = bo.isRemarkPresent()
                ? normalizeOptionalWithMaxLength(bo.getRemark(), MAX_REMARK_LENGTH, "管理员备注长度不能超过 500 个字符")
                : null;
        ProfilePatchValues profilePatch = validateAndNormalizeProfilePatch(targetUserType, bo);

        if (!bo.hasAnyPresentField()) {
            return;
        }

        String operator = String.valueOf(actor.getUserId());
        String clientIp = meta != null ? AuditLogService.sanitizeIp(meta.clientIp()) : null;
        TransactionTemplate txTemplate = new TransactionTemplate(transactionManager);
        try {
            txTemplate.executeWithoutResult(status -> {
                SysUser lockedUser = lockManagedTarget(actor, targetUserId, targetUserType.getCode());

                boolean usernameChanged = bo.isUsernamePresent()
                        && !Objects.equals(lockedUser.getUsername(), normalizedUsername);
                if (usernameChanged) {
                    SysUser existing = sysUserMapper.selectByNormalizedUsername(normalizedUsername);
                    if (existing != null && !existing.getId().equals(targetUserId)) {
                        throw new ServiceException(AuthErrorCodeConstants.USERNAME_EXISTS);
                    }
                }

                boolean realNameChanged = bo.isRealNamePresent()
                        && !Objects.equals(lockedUser.getRealName(), normalizedRealName);
                boolean collegeChanged = bo.isCollegePresent()
                        && !Objects.equals(lockedUser.getCollege(), normalizedCollege);
                boolean mobileChanged = bo.isMobilePresent()
                        && !Objects.equals(lockedUser.getMobile(), normalizedMobile);
                boolean emailChanged = bo.isEmailPresent()
                        && !Objects.equals(lockedUser.getEmail(), normalizedEmail);
                boolean remarkChanged = bo.isRemarkPresent()
                        && !Objects.equals(lockedUser.getRemark(), normalizedRemark);

                List<String> changedProfileFields = new ArrayList<>(9);
                if (realNameChanged) changedProfileFields.add("realName");
                if (collegeChanged) changedProfileFields.add("college");
                if (mobileChanged) changedProfileFields.add("mobile");
                if (emailChanged) changedProfileFields.add("email");
                if (remarkChanged) changedProfileFields.add("remark");

                SysStudentProfile existingStudent = null;
                boolean majorChanged = false;
                boolean gradeChanged = false;
                boolean classNameChanged = false;
                if (targetUserType == UserType.STUDENT && profilePatch.hasAnyStudentFieldPresent()) {
                    existingStudent = sysStudentProfileMapper.selectActiveByUserId(targetUserId);
                    String oldMajor = existingStudent != null ? existingStudent.getMajor() : null;
                    String oldGrade = existingStudent != null ? existingStudent.getGrade() : null;
                    String oldClassName = existingStudent != null ? existingStudent.getClassName() : null;
                    majorChanged = profilePatch.majorPresent() && !Objects.equals(oldMajor, profilePatch.major());
                    gradeChanged = profilePatch.gradePresent() && !Objects.equals(oldGrade, profilePatch.grade());
                    classNameChanged = profilePatch.classNamePresent() && !Objects.equals(oldClassName, profilePatch.className());
                    if (majorChanged) changedProfileFields.add("major");
                    if (gradeChanged) changedProfileFields.add("grade");
                    if (classNameChanged) changedProfileFields.add("className");
                }

                SysTeacherProfile existingTeacher = null;
                boolean titleChanged = false;
                if (targetUserType == UserType.TEACHER && profilePatch.professionalTitlePresent()) {
                    existingTeacher = sysTeacherProfileMapper.selectActiveByUserId(targetUserId);
                    String oldTitle = existingTeacher != null ? existingTeacher.getProfessionalTitle() : null;
                    titleChanged = !Objects.equals(oldTitle, profilePatch.professionalTitle());
                    if (titleChanged) changedProfileFields.add("professionalTitle");
                }

                boolean mainTableChanged = usernameChanged
                        || realNameChanged
                        || collegeChanged
                        || mobileChanged
                        || emailChanged
                        || remarkChanged;
                if (!mainTableChanged && changedProfileFields.isEmpty()) {
                    return;
                }

                LocalDateTime nowUtc = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
                // 即使仅修改扩展资料也同步刷新 sys_user.update_time/updater，确保详情页“最近更新”准确
                try {
                    sysUserMapper.updateUserByAdmin(
                            targetUserId,
                            usernameChanged,
                            normalizedUsername,
                            realNameChanged,
                            normalizedRealName,
                            collegeChanged,
                            normalizedCollege,
                            mobileChanged,
                            normalizedMobile,
                            emailChanged,
                            normalizedEmail,
                            remarkChanged,
                            normalizedRemark,
                            operator,
                            nowUtc
                    );
                } catch (DuplicateKeyException ex) {
                    throw new ServiceException(AuthErrorCodeConstants.USERNAME_EXISTS);
                } catch (DataIntegrityViolationException ex) {
                    if (isPgUniqueViolation(ex)) {
                        throw new ServiceException(AuthErrorCodeConstants.USERNAME_EXISTS);
                    }
                    throw ex;
                }

                if (majorChanged || gradeChanged || classNameChanged) {
                    if (existingStudent == null) {
                        String nextMajor = profilePatch.majorPresent() ? profilePatch.major() : null;
                        String nextGrade = profilePatch.gradePresent() ? profilePatch.grade() : null;
                        String nextClassName = profilePatch.classNamePresent() ? profilePatch.className() : null;
                        if (nextMajor != null || nextGrade != null || nextClassName != null) {
                            SysStudentProfile studentProfile = new SysStudentProfile();
                            studentProfile.setUserId(targetUserId);
                            studentProfile.setMajor(nextMajor);
                            studentProfile.setGrade(nextGrade);
                            studentProfile.setClassName(nextClassName);
                            stampAuditFields(studentProfile, operator, nowUtc);
                            sysStudentProfileMapper.insert(studentProfile);
                        }
                    } else {
                        sysStudentProfileMapper.updateStudentProfileByAdmin(
                                targetUserId,
                                majorChanged,
                                profilePatch.major(),
                                gradeChanged,
                                profilePatch.grade(),
                                classNameChanged,
                                profilePatch.className(),
                                operator,
                                nowUtc
                        );
                    }
                }

                if (titleChanged) {
                    if (existingTeacher == null) {
                        if (profilePatch.professionalTitle() != null) {
                            SysTeacherProfile teacherProfile = new SysTeacherProfile();
                            teacherProfile.setUserId(targetUserId);
                            teacherProfile.setProfessionalTitle(profilePatch.professionalTitle());
                            stampAuditFields(teacherProfile, operator, nowUtc);
                            sysTeacherProfileMapper.insert(teacherProfile);
                        }
                    } else {
                        sysTeacherProfileMapper.updateTeacherProfileByAdmin(
                                targetUserId,
                                true,
                                profilePatch.professionalTitle(),
                                operator,
                                nowUtc
                        );
                    }
                }

                if (usernameChanged) {
                    int revokedCount = userSessionRevocationService.revokeAllUserSessionsInCurrentTx(
                            targetUserId, actor.getUserId(), "USERNAME_CHANGED", clientIp);
                    Map<String, Object> renameDetail = new LinkedHashMap<>();
                    renameDetail.put("oldUsername", lockedUser.getUsername());
                    renameDetail.put("newUsername", normalizedUsername);
                    renameDetail.put("count", revokedCount);
                    renameDetail.put("path", requestPath == null ? "" : requestPath);
                    if (actor.getClientType() != null) {
                        renameDetail.put("clientType", actor.getClientType());
                    }
                    auditLogService.recordInCurrentTx(
                            AuditEventType.USERNAME_CHANGED,
                            actor.getUserId(),
                            targetUserId,
                            actor.getSessionId(),
                            actor.getClientType(),
                            clientIp,
                            true,
                            "ADMIN_USERNAME_CHANGED",
                            renameDetail
                    );
                }

                if (!changedProfileFields.isEmpty()) {
                    Map<String, Object> updateDetail = new LinkedHashMap<>();
                    updateDetail.put("path", requestPath == null ? "" : requestPath);
                    updateDetail.put("updatedFields", String.join(",", changedProfileFields));
                    if (actor.getClientType() != null) {
                        updateDetail.put("clientType", actor.getClientType());
                    }
                    auditLogService.recordInCurrentTx(
                            AuditEventType.USER_UPDATED,
                            actor.getUserId(),
                            targetUserId,
                            actor.getSessionId(),
                            actor.getClientType(),
                            clientIp,
                            true,
                            "ADMIN_USER_UPDATED",
                            updateDetail
                    );
                }
            });
        } catch (ScopeDeniedUnderLockException ex) {
            throw managementScopeGuard.scopeDenied(actor, targetUserId, meta, requestPath, ex.targetUserType);
        }
    }

    @Override
    public ResetPasswordVO resetPassword(LoginUser actor, Long targetUserId, HttpRequestMeta meta, String requestPath) {
        managementScopeGuard.requireAnyScope(actor, meta, requestPath);
        if (targetUserId == null || targetUserId <= 0) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "用户 ID 不合法");
        }
        UserQueryRow target = requireManagedTarget(actor, targetUserId, meta, requestPath);
        if (targetUserId.equals(actor.getUserId())) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请前往个人中心修改本人密码");
        }

        // BCrypt 在事务外执行，持锁后复查目标权限，拒绝审计在释放连接后独立写入。
        String temporaryPassword = temporaryPasswordGenerator.generate();
        String hash = passwordEncoder.encode(temporaryPassword);
        String clientIp = meta == null ? null : AuditLogService.sanitizeIp(meta.clientIp());
        String username;
        try {
            username = new TransactionTemplate(transactionManager).execute(status -> {
                SysUser locked = lockManagedTarget(actor, targetUserId, target.getUserType());
                int updated = sysUserMapper.resetPasswordByAdmin(targetUserId, locked.getCredentialVersion(),
                        hash, actor.getUserId().toString(), LocalDateTime.now(ZoneOffset.UTC));
                if (updated != 1) {
                    throw new ServiceException(SystemErrorCodeConstants.USER_NOT_FOUND);
                }
                int count = userSessionRevocationService.revokeAllUserSessionsInCurrentTx(
                        targetUserId, actor.getUserId(), "PASSWORD_RESET", clientIp);
                auditLogService.enqueueOutboxInCurrentTx(AuditEventType.PASSWORD_RESET, actor.getUserId(),
                        targetUserId, actor.getSessionId(), actor.getClientType(), clientIp,
                        true, "ADMIN_PASSWORD_RESET", Map.of("count", count));
                auditLogService.scheduleOutboxFlushAfterCommit(Math.max(20, count + 5));
                return locked.getUsername();
            });
        } catch (ScopeDeniedUnderLockException ex) {
            throw managementScopeGuard.scopeDenied(actor, targetUserId, meta, requestPath, ex.targetUserType);
        }

        return new ResetPasswordVO(targetUserId.toString(), username, temporaryPassword);
    }

    @Override
    public void updateUserStatus(LoginUser actor,
                                 Long targetUserId,
                                 UpdateUserStatusBO bo,
                                 HttpRequestMeta meta,
                                 String requestPath) {
        managementScopeGuard.requireAnyScope(actor, meta, requestPath);
        if (targetUserId == null || targetUserId <= 0) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "用户 ID 不合法");
        }
        if (bo == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求体不能为空");
        }
        if (bo.hasUnknownFields()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "包含不支持或受限字段");
        }
        if (!bo.isStatusPresent()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "账号状态不能为空");
        }
        UserStatus nextStatus = UserStatus.fromCode(trimToNull(bo.getStatus()));
        if (nextStatus == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "不支持的账号状态");
        }

        UserQueryRow target = requireManagedTarget(actor, targetUserId, meta, requestPath);
        if (targetUserId.equals(actor.getUserId())) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "禁止修改当前登录账号的状态");
        }

        String operator = String.valueOf(actor.getUserId());
        String clientIp = meta == null ? null : AuditLogService.sanitizeIp(meta.clientIp());
        TransactionTemplate txTemplate = new TransactionTemplate(transactionManager);
        try {
            txTemplate.executeWithoutResult(status -> {
                // 固定无死锁锁序：独立管理员禁用先获取事务级咨询锁，再锁目标用户行与会话行
                if (UserType.ADMIN.getCode().equals(target.getUserType()) && nextStatus == UserStatus.DISABLED) {
                    sysUserMapper.lockIndependentAdminGuard();
                }

                SysUser locked = lockManagedTarget(actor, targetUserId, target.getUserType());
                if (nextStatus.getCode().equals(locked.getStatus())) {
                    return;
                }

                LocalDateTime nowUtc = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
                if (nextStatus == UserStatus.DISABLED) {
                    if (UserType.ADMIN.getCode().equals(locked.getUserType())
                            && sysUserMapper.countEnabledIndependentAdmins() <= 1L) {
                        throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST,
                                "系统至少须保留一名启用的独立管理员");
                    }
                    int updated = sysUserMapper.disableUserByAdmin(targetUserId, operator, nowUtc);
                    if (updated != 1) {
                        throw new ServiceException(SystemErrorCodeConstants.USER_NOT_FOUND);
                    }
                    int revokedCount = userSessionRevocationService.revokeAllUserSessionsInCurrentTx(
                            targetUserId, actor.getUserId(), "ACCOUNT_DISABLED", clientIp);

                    Map<String, Object> detail = statusAuditDetail(
                            actor, locked.getStatus(), UserStatus.DISABLED.getCode(), requestPath);
                    detail.put("count", revokedCount);
                    auditLogService.enqueueOutboxInCurrentTx(
                            AuditEventType.USER_DISABLED,
                            actor.getUserId(),
                            targetUserId,
                            actor.getSessionId(),
                            actor.getClientType(),
                            clientIp,
                            true,
                            "ADMIN_USER_DISABLED",
                            detail
                    );
                    auditLogService.scheduleOutboxFlushAfterCommit(Math.max(20, revokedCount + 5));
                } else {
                    int updated = sysUserMapper.enableUserByAdmin(targetUserId, operator, nowUtc);
                    if (updated != 1) {
                        throw new ServiceException(SystemErrorCodeConstants.USER_NOT_FOUND);
                    }
                    Map<String, Object> detail = statusAuditDetail(
                            actor, locked.getStatus(), UserStatus.ENABLED.getCode(), requestPath);
                    auditLogService.recordInCurrentTx(
                            AuditEventType.USER_ENABLED,
                            actor.getUserId(),
                            targetUserId,
                            actor.getSessionId(),
                            actor.getClientType(),
                            clientIp,
                            true,
                            "ADMIN_USER_ENABLED",
                            detail
                    );
                }
            });
        } catch (ScopeDeniedUnderLockException ex) {
            throw managementScopeGuard.scopeDenied(actor, targetUserId, meta, requestPath, ex.targetUserType);
        }
    }

    private static Map<String, Object> statusAuditDetail(LoginUser actor,
                                                         String oldStatus,
                                                         String newStatus,
                                                         String requestPath) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("oldStatus", oldStatus);
        detail.put("newStatus", newStatus);
        detail.put("path", requestPath == null ? "" : requestPath);
        if (actor.getClientType() != null) {
            detail.put("clientType", actor.getClientType());
        }
        return detail;
    }

    @Override
    public List<RoleVO> listAssignableRoles(LoginUser actor, HttpRequestMeta meta, String requestPath) {
        managementScopeGuard.requireIndependentAdminScope(actor, null, meta, requestPath);
        List<SysRole> roles = sysRoleMapper.selectAllActiveRoles();
        if (roles == null || roles.isEmpty()) {
            return List.of();
        }
        List<RoleVO> result = new ArrayList<>(roles.size());
        for (SysRole role : roles) {
            result.add(RoleVO.builder()
                    .id(String.valueOf(role.getId()))
                    .roleCode(role.getRoleCode())
                    .roleName(role.getRoleName())
                    .description(role.getDescription())
                    .build());
        }
        return result;
    }

    @Override
    public void updateUserRoles(LoginUser actor,
                                Long targetUserId,
                                UpdateUserRolesBO bo,
                                HttpRequestMeta meta,
                                String requestPath) {
        // 先校验独立管理员范围（兼任管理员的教师虽持有 assign-role 权限，仍须 403 + 审计拒绝）
        managementScopeGuard.requireIndependentAdminScope(actor, targetUserId, meta, requestPath);

        if (targetUserId == null || targetUserId <= 0) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "用户 ID 不合法");
        }
        if (bo == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求体不能为空");
        }
        if (bo.hasUnknownFields()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "包含不支持或受限字段");
        }
        if (!bo.isRolesPresent() || bo.getRoles() == null || bo.getRoles().isEmpty()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "角色集合不能为空");
        }

        Set<RoleCode> desiredRoles = parseAndValidateRoleSet(bo.getRoles());
        if (targetUserId.equals(actor.getUserId())) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "禁止修改本人系统角色");
        }

        UserQueryRow target = sysUserMapper.selectUserDetailRowById(targetUserId);
        if (target == null) {
            throw new ServiceException(SystemErrorCodeConstants.USER_NOT_FOUND);
        }
        UserType targetUserType = UserType.fromCode(target.getUserType());
        validateRoleCombination(targetUserType, desiredRoles);

        SysRole adminRole = sysRoleMapper.selectByRoleCode(RoleCode.ADMIN.getCode());
        if (adminRole == null) {
            throw new IllegalStateException("Preset role not found: " + RoleCode.ADMIN.getCode());
        }

        String operator = String.valueOf(actor.getUserId());
        String clientIp = meta == null ? null : AuditLogService.sanitizeIp(meta.clientIp());
        String rolesText = desiredRoles.stream()
                .map(RoleCode::getCode)
                .sorted()
                .collect(Collectors.joining(","));

        TransactionTemplate txTemplate = new TransactionTemplate(transactionManager);
        txTemplate.executeWithoutResult(status -> {
            SysUser locked = sysUserMapper.selectByIdForUpdate(targetUserId);
            if (locked == null) {
                throw new ServiceException(SystemErrorCodeConstants.USER_NOT_FOUND);
            }
            UserType lockedType = UserType.fromCode(locked.getUserType());
            validateRoleCombination(lockedType, desiredRoles);

            List<String> currentCodes = sysRoleMapper.selectRoleCodesByUserIdFresh(targetUserId);
            Set<RoleCode> currentRoles = EnumSet.noneOf(RoleCode.class);
            if (currentCodes != null) {
                for (String code : currentCodes) {
                    RoleCode parsed = RoleCode.fromCode(code);
                    if (parsed == null) {
                        throw new ServiceException(GlobalErrorCodeConstants.INTERNAL_SERVER_ERROR, "账号现有角色数据异常");
                    }
                    currentRoles.add(parsed);
                }
            }
            if (currentRoles.equals(desiredRoles)) {
                return;
            }

            boolean grantAdmin = desiredRoles.contains(RoleCode.ADMIN) && !currentRoles.contains(RoleCode.ADMIN);
            boolean revokeAdmin = !desiredRoles.contains(RoleCode.ADMIN) && currentRoles.contains(RoleCode.ADMIN);
            if (!grantAdmin && !revokeAdmin) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "当前账号角色组合不支持变更");
            }

            LocalDateTime nowUtc = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
            if (grantAdmin) {
                sysUserRoleMapper.insertIgnore(targetUserId, adminRole.getId());
            } else {
                sysUserRoleMapper.deleteRelation(targetUserId, adminRole.getId());
            }
            if (sysUserMapper.touchUpdatedByAdmin(targetUserId, operator, nowUtc) != 1) {
                throw new ServiceException(SystemErrorCodeConstants.USER_NOT_FOUND);
            }

            int revokedCount = userSessionRevocationService.revokeAllUserSessionsInCurrentTx(
                    targetUserId, actor.getUserId(), "ROLE_CHANGED", clientIp);

            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("roleCode", RoleCode.ADMIN.getCode());
            detail.put("roles", rolesText);
            detail.put("count", revokedCount);
            detail.put("path", requestPath == null ? "" : requestPath);
            if (actor.getClientType() != null) {
                detail.put("clientType", actor.getClientType());
            }

            if (grantAdmin) {
                // 授权变更与正式审计同事务提交，审计写入失败整事务回滚（含角色变更与会话撤销）
                auditLogService.recordInCurrentTx(
                        AuditEventType.ROLE_GRANTED,
                        actor.getUserId(),
                        targetUserId,
                        actor.getSessionId(),
                        actor.getClientType(),
                        clientIp,
                        true,
                        "ADMIN_ROLE_GRANTED",
                        detail
                );
            } else {
                // 收权动作与待补偿事件同事务提交，复用 #42 统一合并补写与定时幂等重试机制
                auditLogService.enqueueOutboxInCurrentTx(
                        AuditEventType.ROLE_REVOKED,
                        actor.getUserId(),
                        targetUserId,
                        actor.getSessionId(),
                        actor.getClientType(),
                        clientIp,
                        true,
                        "ADMIN_ROLE_REVOKED",
                        detail
                );
                auditLogService.scheduleOutboxFlushAfterCommit(Math.max(20, revokedCount + 5));
            }
        });
    }

    private static Set<RoleCode> parseAndValidateRoleSet(List<String> rawRoles) {
        Set<RoleCode> result = EnumSet.noneOf(RoleCode.class);
        for (String raw : rawRoles) {
            RoleCode parsed = RoleCode.fromCode(raw);
            if (parsed == null) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "包含不支持的系统角色");
            }
            if (!result.add(parsed)) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "角色集合不能包含重复项");
            }
        }
        return result;
    }

    private static void validateRoleCombination(UserType userType, Set<RoleCode> roles) {
        if (userType == null) {
            throw new ServiceException(GlobalErrorCodeConstants.INTERNAL_SERVER_ERROR, "账号业务身份异常");
        }
        boolean valid = switch (userType) {
            case STUDENT -> roles.equals(EnumSet.of(RoleCode.STUDENT));
            case ADMIN -> roles.equals(EnumSet.of(RoleCode.ADMIN));
            case TEACHER -> roles.equals(EnumSet.of(RoleCode.TEACHER))
                    || roles.equals(EnumSet.of(RoleCode.TEACHER, RoleCode.ADMIN));
        };
        if (!valid) {
            String message = switch (userType) {
                case STUDENT -> "学生账号仅允许保留学生基础角色，不能授予管理员角色";
                case ADMIN -> "独立管理员账号仅允许保留管理员基础角色";
                case TEACHER -> "教师账号必须保留教师基础角色，且仅可附加管理员角色";
            };
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, message);
        }
    }

    private UserQueryRow requireManagedTarget(LoginUser actor, Long targetUserId, HttpRequestMeta meta, String requestPath) {
        UserQueryRow target = sysUserMapper.selectUserDetailRowById(targetUserId);
        if (target == null) {
            throw new ServiceException(SystemErrorCodeConstants.USER_NOT_FOUND);
        }
        managementScopeGuard.assertCanManageTarget(actor, targetUserId, target.getUserType(),
                sysRoleMapper.selectRoleCodesByUserId(targetUserId), meta, requestPath);
        return target;
    }

    private SysUser lockManagedTarget(LoginUser actor, Long targetUserId, String expectedType) {
        SysUser locked = sysUserMapper.selectByIdForUpdate(targetUserId);
        if (locked == null) {
            throw new ServiceException(SystemErrorCodeConstants.USER_NOT_FOUND);
        }
        List<String> roles = sysRoleMapper.selectRoleCodesByUserId(targetUserId);
        if (!Objects.equals(expectedType, locked.getUserType())
                || !managementScopeGuard.canManageTarget(actor, locked.getUserType(), roles)) {
            throw new ScopeDeniedUnderLockException(locked.getUserType());
        }
        return locked;
    }

    private UserPageFilter buildFilter(UserPageQueryBO query) {
        String userType = validateEnumFilter(query.getUserType(), UserType::fromCode, UserType::getCode, "不支持的业务身份筛选值");
        String status = validateEnumFilter(query.getStatus(), UserStatus::fromCode, UserStatus::getCode, "不支持的账号状态筛选值");
        String roleCode = validateEnumFilter(query.getRoleCode(), RoleCode::fromCode, RoleCode::getCode, "不支持的系统角色筛选值");

        return UserPageFilter.builder()
                .keywordPattern(toContainsLikePattern(query.getKeyword()))
                .userType(userType)
                .status(status)
                .roleCode(roleCode)
                .collegePattern(toContainsLikePattern(query.getCollege()))
                .majorPattern(toContainsLikePattern(query.getMajor()))
                .grade(trimToNull(query.getGrade()))
                .classNamePattern(toContainsLikePattern(query.getClassName()))
                .professionalTitlePattern(toContainsLikePattern(query.getProfessionalTitle()))
                .build();
    }

    private NormalizedProfiles validateAndNormalizeProfiles(UserType userType, CreateUserBO bo) {
        CreateUserBO.StudentProfileInput stu = bo.getStudentProfile();
        CreateUserBO.TeacherProfileInput tch = bo.getTeacherProfile();
        return switch (userType) {
            case STUDENT -> {
                if (tch != null) {
                    throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "学生账号不能填写教师资料");
                }
                if (stu == null) {
                    yield NormalizedProfiles.empty();
                }
                String major = normalizeOptionalWithMaxLength(stu.getMajor(), MAX_MAJOR_LENGTH, "专业长度不能超过 128 个字符");
                String grade = normalizeOptionalWithMaxLength(stu.getGrade(), MAX_GRADE_LENGTH, "年级长度不能超过 32 个字符");
                String className = normalizeOptionalWithMaxLength(stu.getClassName(), MAX_CLASS_NAME_LENGTH, "行政班级长度不能超过 128 个字符");
                yield NormalizedProfiles.student(major, grade, className);
            }
            case TEACHER -> {
                if (stu != null) {
                    throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "教师账号不能填写学生资料");
                }
                if (tch == null) {
                    yield NormalizedProfiles.empty();
                }
                String title = normalizeOptionalWithMaxLength(tch.getProfessionalTitle(), MAX_PROFESSIONAL_TITLE_LENGTH,
                        "职称长度不能超过 64 个字符");
                yield NormalizedProfiles.teacher(title);
            }
            case ADMIN -> {
                if (stu != null || tch != null) {
                    throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "独立管理员账号不能填写师生专属资料");
                }
                yield NormalizedProfiles.empty();
            }
        };
    }

    private static RoleCode resolveBaseRoleCode(UserType userType) {
        return switch (userType) {
            case STUDENT -> RoleCode.STUDENT;
            case TEACHER -> RoleCode.TEACHER;
            case ADMIN -> RoleCode.ADMIN;
        };
    }

    private static void stampAuditFields(BaseEntity entity, String operator, LocalDateTime nowUtc) {
        entity.setCreator(operator);
        entity.setUpdater(operator);
        entity.setCreateTime(nowUtc);
        entity.setUpdateTime(nowUtc);
        entity.setDeleted(Boolean.FALSE);
    }

    private static boolean isPgUniqueViolation(Throwable ex) {
        Throwable current = ex;
        while (current != null) {
            if (current instanceof SQLException sqlEx && PG_UNIQUE_VIOLATION_SQL_STATE.equals(sqlEx.getSQLState())) {
                String msg = sqlEx.getMessage();
                return msg == null || msg.contains("uk_sys_user_username_norm");
            }
            current = current.getCause();
        }
        return false;
    }

    private Map<Long, List<String>> loadRolesByUserIds(List<Long> userIds) {
        Map<Long, List<String>> roleMap = new HashMap<>();
        List<UserRoleCodeRow> roleRows = sysRoleMapper.selectRoleCodesByUserIds(userIds);
        if (roleRows == null) {
            return roleMap;
        }
        for (UserRoleCodeRow row : roleRows) {
            roleMap.computeIfAbsent(row.getUserId(), ignored -> new ArrayList<>()).add(row.getRoleCode());
        }
        return roleMap;
    }

    private static <E> String validateEnumFilter(String raw,
                                                 Function<String, E> parser,
                                                 Function<E, String> codeGetter,
                                                 String errorMessage) {
        String trimmed = trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        E parsed = parser.apply(trimmed);
        if (parsed == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, errorMessage);
        }
        return codeGetter.apply(parsed);
    }

    static String toContainsLikePattern(String raw) {
        String trimmed = trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        String escaped = trimmed
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
        return "%" + escaped + "%";
    }

    private static String requireNonBlankWithMaxLength(String raw, int maxLen, String emptyMsg, String maxMsg) {
        String trimmed = trimToNull(raw);
        if (trimmed == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, emptyMsg);
        }
        if (trimmed.length() > maxLen) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, maxMsg);
        }
        return trimmed;
    }

    private static String normalizeOptionalWithMaxLength(String raw, int maxLen, String maxMsg) {
        String trimmed = trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        if (trimmed.length() > maxLen) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, maxMsg);
        }
        return trimmed;
    }

    private static String trimToNull(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.strip();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private ProfilePatchValues validateAndNormalizeProfilePatch(UserType userType, UpdateUserBO bo) {
        return switch (userType) {
            case STUDENT -> {
                if (bo.isTeacherProfilePresent()) {
                    throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "学生账号不能填写教师资料");
                }
                if (!bo.isStudentProfilePresent()) {
                    yield ProfilePatchValues.empty();
                }
                UpdateUserBO.StudentProfilePatch stu = bo.getStudentProfile();
                if (stu == null) {
                    yield ProfilePatchValues.student(true, null, true, null, true, null);
                }
                String major = stu.isMajorPresent()
                        ? normalizeOptionalWithMaxLength(stu.getMajor(), MAX_MAJOR_LENGTH, "专业长度不能超过 128 个字符")
                        : null;
                String grade = stu.isGradePresent()
                        ? normalizeOptionalWithMaxLength(stu.getGrade(), MAX_GRADE_LENGTH, "年级长度不能超过 32 个字符")
                        : null;
                String className = stu.isClassNamePresent()
                        ? normalizeOptionalWithMaxLength(stu.getClassName(), MAX_CLASS_NAME_LENGTH, "行政班级长度不能超过 128 个字符")
                        : null;
                yield ProfilePatchValues.student(
                        stu.isMajorPresent(), major,
                        stu.isGradePresent(), grade,
                        stu.isClassNamePresent(), className
                );
            }
            case TEACHER -> {
                if (bo.isStudentProfilePresent()) {
                    throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "教师账号不能填写学生资料");
                }
                if (!bo.isTeacherProfilePresent()) {
                    yield ProfilePatchValues.empty();
                }
                UpdateUserBO.TeacherProfilePatch tch = bo.getTeacherProfile();
                if (tch == null) {
                    yield ProfilePatchValues.teacher(true, null);
                }
                String title = tch.isProfessionalTitlePresent()
                        ? normalizeOptionalWithMaxLength(tch.getProfessionalTitle(), MAX_PROFESSIONAL_TITLE_LENGTH,
                                "职称长度不能超过 64 个字符")
                        : null;
                yield ProfilePatchValues.teacher(tch.isProfessionalTitlePresent(), title);
            }
            case ADMIN -> {
                if (bo.isStudentProfilePresent() || bo.isTeacherProfilePresent()) {
                    throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "独立管理员账号不能填写师生专属资料");
                }
                yield ProfilePatchValues.empty();
            }
        };
    }

    private record ProfilePatchValues(boolean majorPresent,
                                      String major,
                                      boolean gradePresent,
                                      String grade,
                                      boolean classNamePresent,
                                      String className,
                                      boolean professionalTitlePresent,
                                      String professionalTitle) {
        static ProfilePatchValues empty() {
            return new ProfilePatchValues(false, null, false, null, false, null, false, null);
        }

        static ProfilePatchValues student(boolean majorPresent, String major,
                                          boolean gradePresent, String grade,
                                          boolean classNamePresent, String className) {
            return new ProfilePatchValues(majorPresent, major, gradePresent, grade, classNamePresent, className, false, null);
        }

        static ProfilePatchValues teacher(boolean professionalTitlePresent, String professionalTitle) {
            return new ProfilePatchValues(false, null, false, null, false, null, professionalTitlePresent, professionalTitle);
        }

        boolean hasAnyStudentFieldPresent() {
            return majorPresent || gradePresent || classNamePresent;
        }
    }

    private static final class ScopeDeniedUnderLockException extends RuntimeException {
        private final String targetUserType;

        private ScopeDeniedUnderLockException(String targetUserType) {
            this.targetUserType = targetUserType;
        }
    }

    private record NormalizedProfiles(String major, String grade, String className, String professionalTitle) {
        static NormalizedProfiles empty() {
            return new NormalizedProfiles(null, null, null, null);
        }

        static NormalizedProfiles student(String major, String grade, String className) {
            return new NormalizedProfiles(major, grade, className, null);
        }

        static NormalizedProfiles teacher(String professionalTitle) {
            return new NormalizedProfiles(null, null, null, professionalTitle);
        }

        boolean hasStudentProfile() {
            return major != null || grade != null || className != null;
        }

        boolean hasTeacherProfile() {
            return professionalTitle != null;
        }
    }
}
