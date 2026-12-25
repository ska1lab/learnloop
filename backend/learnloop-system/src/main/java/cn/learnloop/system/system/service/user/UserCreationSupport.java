package cn.learnloop.system.system.service.user;

import cn.learnloop.common.domain.BaseEntity;
import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.system.domain.bo.CreateUserBO;
import cn.learnloop.system.system.domain.entity.SysRole;
import cn.learnloop.system.system.domain.entity.SysStudentProfile;
import cn.learnloop.system.system.domain.entity.SysTeacherProfile;
import cn.learnloop.system.system.domain.entity.SysUser;
import cn.learnloop.system.system.domain.enums.RoleCode;
import cn.learnloop.system.system.domain.enums.UserStatus;
import cn.learnloop.system.system.domain.enums.UserType;
import cn.learnloop.system.system.mapper.SysStudentProfileMapper;
import cn.learnloop.system.system.mapper.SysTeacherProfileMapper;
import cn.learnloop.system.system.mapper.SysUserMapper;
import cn.learnloop.system.system.mapper.SysUserRoleMapper;
import cn.learnloop.system.system.service.ContactFieldValidator;
import cn.learnloop.system.system.service.UsernameNormalizer;
import cn.learnloop.system.system.service.auth.TemporaryPasswordGenerator;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

@Component
@RequiredArgsConstructor
final class UserCreationSupport {
    private final SysUserMapper sysUserMapper;
    private final SysStudentProfileMapper sysStudentProfileMapper;
    private final SysTeacherProfileMapper sysTeacherProfileMapper;
    private final SysUserRoleMapper sysUserRoleMapper;
    private final PasswordEncoder passwordEncoder;
    private final TemporaryPasswordGenerator temporaryPasswordGenerator;

    private static final int MAX_REAL_NAME_LENGTH = 64;
    private static final int MAX_COLLEGE_LENGTH = 128;
    private static final int MAX_REMARK_LENGTH = 500;
    private static final int MAX_MAJOR_LENGTH = 128;
    private static final int MAX_GRADE_LENGTH = 32;
    private static final int MAX_CLASS_NAME_LENGTH = 128;
    private static final int MAX_PROFESSIONAL_TITLE_LENGTH = 64;

    record Prepared(SysUser user, NormalizedProfiles profiles, String password) {
        @Override
        public String toString() {
            return "Prepared[PROTECTED]";
        }
    }

    static String realName(String value) {
        return requireNonBlankWithMaxLength(value, MAX_REAL_NAME_LENGTH, "真实姓名不能为空",
                "真实姓名长度不能超过 64 个字符");
    }

    static String college(String value) {
        return normalizeOptionalWithMaxLength(value, MAX_COLLEGE_LENGTH, "学院长度不能超过 128 个字符");
    }

    static String major(String value) {
        return normalizeOptionalWithMaxLength(value, MAX_MAJOR_LENGTH, "专业长度不能超过 128 个字符");
    }

    static String grade(String value) {
        return normalizeOptionalWithMaxLength(value, MAX_GRADE_LENGTH, "年级长度不能超过 32 个字符");
    }

    static String className(String value) {
        return normalizeOptionalWithMaxLength(value, MAX_CLASS_NAME_LENGTH, "行政班级长度不能超过 128 个字符");
    }

    static String professionalTitle(String value) {
        return normalizeOptionalWithMaxLength(value, MAX_PROFESSIONAL_TITLE_LENGTH,
                "职称长度不能超过 64 个字符");
    }

    static String remark(String value) {
        return normalizeOptionalWithMaxLength(value, MAX_REMARK_LENGTH, "管理员备注长度不能超过 500 个字符");
    }

    record Account(UserType type, String username, String realName, String college, String remark, String mobile,
                   String email, NormalizedProfiles profiles) {
    }

    static Account normalize(UserType type, CreateUserBO bo) {
        return new Account(type, UsernameNormalizer.validateAndNormalizeForStorage(bo.getUsername()),
                realName(bo.getRealName()), college(bo.getCollege()), remark(bo.getRemark()),
                ContactFieldValidator.normalizeAndValidateMobile(bo.getMobile()),
                ContactFieldValidator.normalizeAndValidateEmail(bo.getEmail()), validateAndNormalizeProfiles(type, bo));
    }

    Prepared prepare(LoginUser actor, Account account) {
        String tempPassword = temporaryPasswordGenerator.generate();
        String passwordHash = passwordEncoder.encode(tempPassword);
        LocalDateTime nowUtc = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
        String operator = String.valueOf(actor.getUserId());

        SysUser user = new SysUser();
        user.setUsername(account.username());
        user.setPasswordHash(passwordHash);
        user.setRealName(account.realName());
        user.setUserType(account.type().getCode());
        user.setCollege(account.college());
        user.setMobile(account.mobile());
        user.setEmail(account.email());
        user.setRemark(account.remark());
        user.setStatus(UserStatus.ENABLED.getCode());
        user.setMustChangePassword(Boolean.TRUE);
        user.setCredentialVersion(1L);
        stampAuditFields(user, operator, nowUtc);

        return new Prepared(user, account.profiles(), tempPassword);
    }

    // 由调用方决定事务边界和审计粒度，单个账号与整批开户共用同一写入路径。
    void insert(Prepared prepared, SysRole baseRole) {
        sysUserMapper.insert(prepared.user());
        insertProfileAndRole(prepared, baseRole);
    }

    void insertProfileAndRole(Prepared prepared, SysRole baseRole) {
        SysUser user = prepared.user();
        NormalizedProfiles profiles = prepared.profiles();
        String operator = user.getCreator();
        LocalDateTime nowUtc = user.getCreateTime();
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
    }

    static NormalizedProfiles validateAndNormalizeProfiles(UserType userType, CreateUserBO bo) {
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
                String major = major(stu.getMajor());
                String grade = grade(stu.getGrade());
                String className = className(stu.getClassName());
                yield NormalizedProfiles.student(major, grade, className);
            }
            case TEACHER -> {
                if (stu != null) {
                    throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "教师账号不能填写学生资料");
                }
                if (tch == null) {
                    yield NormalizedProfiles.empty();
                }
                String title = professionalTitle(tch.getProfessionalTitle());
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

    static RoleCode resolveBaseRoleCode(UserType userType) {
        return switch (userType) {
            case STUDENT -> RoleCode.STUDENT;
            case TEACHER -> RoleCode.TEACHER;
            case ADMIN -> RoleCode.ADMIN;
        };
    }

    static void stampAuditFields(BaseEntity entity, String operator, LocalDateTime nowUtc) {
        entity.setCreator(operator);
        entity.setUpdater(operator);
        entity.setCreateTime(nowUtc);
        entity.setUpdateTime(nowUtc);
        // deleted 交给 MyBatis-Plus 自动填充。当前全局处理器使用本地时间且未注入用户，保留 UTC 和操作人。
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

    static String trimToNull(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.strip();
        return trimmed.isEmpty() ? null : trimmed;
    }

    record NormalizedProfiles(String major, String grade, String className, String professionalTitle) {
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
