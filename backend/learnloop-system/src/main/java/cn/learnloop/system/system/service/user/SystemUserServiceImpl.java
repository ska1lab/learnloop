package cn.learnloop.system.system.service.user;

import cn.learnloop.common.domain.BaseEntity;
import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.AuthErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.common.exception.enums.SystemErrorCodeConstants;
import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.system.domain.bo.CreateUserBO;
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
import lombok.RequiredArgsConstructor;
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
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * 平台用户管理服务实现。
 */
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
