package cn.learnloop.system.system.service.bootstrap;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.system.system.domain.entity.SysRole;
import cn.learnloop.system.system.domain.entity.SysStudentProfile;
import cn.learnloop.system.system.domain.entity.SysTeacherProfile;
import cn.learnloop.system.system.domain.entity.SysUser;
import cn.learnloop.system.system.domain.enums.RoleCode;
import cn.learnloop.system.system.domain.enums.UserStatus;
import cn.learnloop.system.system.domain.enums.UserType;
import cn.learnloop.system.system.mapper.SysRoleMapper;
import cn.learnloop.system.system.mapper.SysStudentProfileMapper;
import cn.learnloop.system.system.mapper.SysTeacherProfileMapper;
import cn.learnloop.system.system.mapper.SysUserMapper;
import cn.learnloop.system.system.mapper.SysUserRoleMapper;
import cn.learnloop.system.system.service.auth.PasswordPolicyValidator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 开发与测试环境虚构演示账号幂等初始化服务（不硬编码密码，不写入正式迁移脚本）。
 * <p>账号清单与 docs/subsystems/auth-acceptance.md 对齐。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DemoDataBootstrapService {

    private final SysUserMapper sysUserMapper;
    private final SysStudentProfileMapper sysStudentProfileMapper;
    private final SysTeacherProfileMapper sysTeacherProfileMapper;
    private final SysRoleMapper sysRoleMapper;
    private final SysUserRoleMapper sysUserRoleMapper;
    private final PasswordEncoder passwordEncoder;
    private final PasswordPolicyValidator passwordPolicyValidator;
    private final DemoDataProperties properties;

    @Transactional(rollbackFor = Exception.class)
    public int seedDemoUsers() {
        String rawPassword = properties.getPassword() == null ? "" : properties.getPassword();
        if (rawPassword.isBlank()) {
            throw new IllegalStateException("LEARNLOOP_DEMO_PASSWORD must be configured when learnloop.demo.enabled=true.");
        }
        try {
            passwordPolicyValidator.validate(rawPassword, "demo_admin", null, passwordEncoder);
        } catch (ServiceException ex) {
            throw new IllegalStateException("LEARNLOOP_DEMO_PASSWORD does not satisfy password policy.");
        }

        SysRole adminRole = requireRole(RoleCode.ADMIN.getCode());
        SysRole teacherRole = requireRole(RoleCode.TEACHER.getCode());
        SysRole studentRole = requireRole(RoleCode.STUDENT.getCode());

        int created = 0;
        created += createIfAbsent("demo_admin", "演示管理员", UserType.ADMIN, UserStatus.ENABLED,
                List.of(adminRole), null, null, null, null, rawPassword);
        created += createIfAbsent("T10001", "演示教师甲", UserType.TEACHER, UserStatus.ENABLED,
                List.of(teacherRole), null, null, null, "副教授", rawPassword);
        created += createIfAbsent("T10002", "演示兼管教师", UserType.TEACHER, UserStatus.ENABLED,
                List.of(teacherRole, adminRole), null, null, null, "教授", rawPassword);
        created += createIfAbsent("T10003", "演示教师乙", UserType.TEACHER, UserStatus.ENABLED,
                List.of(teacherRole), null, null, null, "讲师", rawPassword);
        created += createIfAbsent("T10004", "演示协作教师", UserType.TEACHER, UserStatus.ENABLED,
                List.of(teacherRole), null, null, null, "讲师", rawPassword);
        created += createIfAbsent("2023001001", "演示学生甲", UserType.STUDENT, UserStatus.ENABLED,
                List.of(studentRole), "软件工程", "2023", "一班", null, rawPassword);
        created += createIfAbsent("2023001002", "演示学生乙", UserType.STUDENT, UserStatus.ENABLED,
                List.of(studentRole), "软件工程", "2023", "一班", null, rawPassword);
        created += createIfAbsent("2023001003", "演示禁用学生", UserType.STUDENT, UserStatus.DISABLED,
                List.of(studentRole), "软件工程", "2023", "二班", null, rawPassword);
        created += createIfAbsent("0020231001", "演示前导零学生", UserType.STUDENT, UserStatus.ENABLED,
                List.of(studentRole), "软件工程", "2023", "一班", null, rawPassword);
        created += createIfAbsent("2023001004", "演示未入课学生", UserType.STUDENT, UserStatus.ENABLED,
                List.of(studentRole), "计算机科学", "2023", "三班", null, rawPassword);

        log.info("Demo data initialization completed (created={}).", created);
        return created;
    }

    private SysRole requireRole(String roleCode) {
        SysRole role = sysRoleMapper.selectByRoleCode(roleCode);
        if (role == null) {
            throw new IllegalStateException("Preset role not found: " + roleCode);
        }
        return role;
    }

    private int createIfAbsent(String username,
                               String realName,
                               UserType userType,
                               UserStatus status,
                               List<SysRole> roles,
                               String major,
                               String grade,
                               String className,
                               String professionalTitle,
                               String rawPassword) {
        if (sysUserMapper.selectByNormalizedUsername(username) != null) {
            return 0;
        }

        SysUser user = new SysUser();
        user.setUsername(username);
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        user.setRealName(realName);
        user.setUserType(userType.getCode());
        user.setCollege("计算机学院");
        user.setStatus(status.getCode());
        user.setMustChangePassword(Boolean.FALSE);
        user.setCredentialVersion(1L);
        user.setCreator("demo-seed");
        user.setUpdater("demo-seed");
        sysUserMapper.insert(user);

        for (SysRole role : roles) {
            sysUserRoleMapper.insertIgnore(user.getId(), role.getId());
        }

        if (userType == UserType.STUDENT) {
            SysStudentProfile profile = new SysStudentProfile();
            profile.setUserId(user.getId());
            profile.setMajor(major);
            profile.setGrade(grade);
            profile.setClassName(className);
            profile.setCreator("demo-seed");
            profile.setUpdater("demo-seed");
            sysStudentProfileMapper.insert(profile);
        } else if (userType == UserType.TEACHER) {
            SysTeacherProfile profile = new SysTeacherProfile();
            profile.setUserId(user.getId());
            profile.setProfessionalTitle(professionalTitle);
            profile.setCreator("demo-seed");
            profile.setUpdater("demo-seed");
            sysTeacherProfileMapper.insert(profile);
        }
        return 1;
    }
}
