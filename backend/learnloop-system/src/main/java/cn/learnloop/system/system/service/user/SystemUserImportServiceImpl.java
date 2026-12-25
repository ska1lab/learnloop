package cn.learnloop.system.system.service.user;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.system.domain.entity.SysRole;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.domain.enums.UserStatus;
import cn.learnloop.system.system.domain.enums.UserType;
import cn.learnloop.system.system.domain.vo.UserImportResultVO;
import cn.learnloop.system.system.domain.vo.UserImportResultVO.Credential;
import cn.learnloop.system.system.domain.vo.UserImportResultVO.RowError;
import cn.learnloop.system.system.mapper.SysPermissionMapper;
import cn.learnloop.system.system.mapper.SysRoleMapper;
import cn.learnloop.system.system.mapper.SysSessionMapper;
import cn.learnloop.system.system.mapper.SysUserMapper;
import cn.learnloop.system.system.service.UsernameNormalizer;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import cn.learnloop.system.system.service.user.UserImportWorkbook.Entry;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.TransactionException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Supplier;

@Service
@RequiredArgsConstructor
public class SystemUserImportServiceImpl implements ISystemUserImportService {
    private final ManagementScopeGuard scopeGuard;
    private final SysUserMapper users;
    private final SysRoleMapper roles;
    private final SysSessionMapper sessions;
    private final SysPermissionMapper permissions;
    private final UserCreationSupport creation;
    private final AuditLogService audit;
    private final PlatformTransactionManager txManager;

    @Override
    public UserImportResultVO importUsers(LoginUser actor, MultipartFile file, HttpRequestMeta meta, String path) {
        scopeGuard.requireAnyScope(actor, meta, path);
        String ip = AuditLogService.sanitizeIp(meta.clientIp());
        List<Entry> rows = List.of();
        List<RowError> errors = new ArrayList<>();
        try {
            rows = UserImportWorkbook.read(file, errors);
            Map<String, List<Integer>> names = new HashMap<>();
            var accounts = validate(rows, names, errors);
            if (errors.isEmpty()) {
                try {
                    return createBatch(actor, ip, rows, accounts);
                } catch (DataIntegrityViolationException ex) {
                    // PostgreSQL 唯一冲突后事务已终止，退出事务再定位实际冲突行。
                    if (!usernameConflict(ex) || !checkOccupied(names, errors)) {
                        throw ex;
                    }
                }
            }
        } catch (ServiceException ex) {
            failure(actor, ip, rows, errors.size(), rows.isEmpty() ? "INVALID_WORKBOOK" : "IMPORT_DENIED");
            throw ex;
        } catch (DataAccessException | TransactionException ex) {
            failure(actor, ip, rows, errors.size(), "IMPORT_FAILED");
            throw ex;
        } catch (RuntimeException ex) {
            failure(actor, ip, rows, errors.size(), "IMPORT_FAILED");
            // 不向日志或客户端传播可能含数据库参数的异常。
            throw new ServiceException(GlobalErrorCodeConstants.INTERNAL_SERVER_ERROR, "批量开户失败，请核对导入结果");
        }
        failure(actor, ip, rows, errors.size(), "INVALID_ROWS");
        errors.sort(Comparator.comparingInt(RowError::row));
        return new UserImportResultVO(false, rows.size(), 0, errors, null);
    }

    private Map<Integer, UserCreationSupport.Account> validate(List<Entry> rows, Map<String, List<Integer>> names,
                                                                List<RowError> errors) {
        Map<Integer, UserCreationSupport.Account> accounts = new LinkedHashMap<>();
        for (Entry row : rows) {
            var input = row.input();
            int n = row.row();
            String username = check(n, "username", errors,
                    () -> UsernameNormalizer.validateAndNormalizeForStorage(input.getUsername()));
            if (username != null) {
                names.computeIfAbsent(UsernameNormalizer.normalizeForLookup(username), key -> new ArrayList<>()).add(n);
            }
            String realName = check(n, "realName", errors, () -> UserCreationSupport.realName(input.getRealName()));
            String college = check(n, "college", errors, () -> UserCreationSupport.college(input.getCollege()));
            UserType type = UserType.fromCode(input.getUserType());
            if (type != UserType.STUDENT && type != UserType.TEACHER) {
                errors.add(new RowError(n, "userType", "用户类型仅允许 student 或 teacher"));
                continue;
            }
            var profiles = UserCreationSupport.NormalizedProfiles.empty();
            var student = input.getStudentProfile();
            if (student != null) {
                if (type == UserType.TEACHER) {
                    if (student.getMajor() != null) {
                        errors.add(new RowError(n, "major", "教师不能填写专业"));
                    }
                    if (student.getGrade() != null) {
                        errors.add(new RowError(n, "grade", "教师不能填写年级"));
                    }
                    if (student.getClassName() != null) {
                        errors.add(new RowError(n, "className", "教师不能填写行政班级"));
                    }
                } else {
                    profiles = UserCreationSupport.NormalizedProfiles.student(
                            check(n, "major", errors, () -> UserCreationSupport.major(student.getMajor())),
                            check(n, "grade", errors, () -> UserCreationSupport.grade(student.getGrade())),
                            check(n, "className", errors, () -> UserCreationSupport.className(student.getClassName())));
                }
            }
            if (input.getTeacherProfile() != null) {
                if (type == UserType.STUDENT) {
                    errors.add(new RowError(n, "professionalTitle", "学生不能填写职称"));
                } else {
                    profiles = UserCreationSupport.NormalizedProfiles.teacher(check(n, "professionalTitle", errors,
                            () -> UserCreationSupport.professionalTitle(input.getTeacherProfile().getProfessionalTitle())));
                }
            }
            accounts.put(n, new UserCreationSupport.Account(type, username, realName, college, null, null, null, profiles));
        }
        for (var lines : names.values()) {
            if (lines.size() > 1) {
                lines.forEach(n -> errors.add(new RowError(n, "username", "表内登录名重复")));
            }
        }
        checkOccupied(names, errors);
        return accounts;
    }

    private static String check(int row, String field, List<RowError> errors, Supplier<String> rule) {
        try {
            return rule.get();
        } catch (ServiceException ex) {
            errors.add(new RowError(row, field, ex.getMessage()));
            return null;
        }
    }

    private boolean checkOccupied(Map<String, List<Integer>> names, List<RowError> errors) {
        if (names.isEmpty()) {
            return false;
        }
        var occupied = users.selectOccupiedUsernames(names.keySet());
        for (String name : occupied) {
            names.get(name).forEach(n -> errors.add(new RowError(n, "username", "登录名已存在")));
        }
        return !occupied.isEmpty();
    }

    private UserImportResultVO createBatch(LoginUser actor, String ip, List<Entry> rows,
                                           Map<Integer, UserCreationSupport.Account> accounts) {
        // 事务外生成 BCrypt，事务内按规范化登录名稳定排序以避免交叉批次反向争锁。
        var pending = new TreeMap<String, UserCreationSupport.Prepared>();
        List<Credential> credentials = new ArrayList<>();
        accounts.forEach((row, account) -> {
            var prepared = creation.prepare(actor, account);
            pending.put(UsernameNormalizer.normalizeForLookup(account.username()), prepared);
            credentials.add(new Credential(row, account.username(), account.realName(),
                    account.type().getCode(), prepared.password()));
        });
        return new TransactionTemplate(txManager).execute(status -> {
            verifyActor(actor);
            var baseRoles = new EnumMap<UserType, SysRole>(UserType.class);
            for (var prepared : pending.values()) {
                var type = UserType.fromCode(prepared.user().getUserType());
                var role = baseRoles.computeIfAbsent(type,
                        key -> roles.selectByRoleCode(UserCreationSupport.resolveBaseRoleCode(key).getCode()));
                creation.insert(prepared, role);
            }
            audit.recordInCurrentTx(AuditEventType.USER_IMPORTED, actor.getUserId(), null, actor.getSessionId(),
                    actor.getClientType(), ip, true, null, summary(rows, rows.size(), 0));
            return new UserImportResultVO(true, rows.size(), rows.size(), List.of(), credentials);
        });
    }

    private void verifyActor(LoginUser actor) {
        var user = users.selectByIdForUpdate(actor.getUserId());
        var session = sessions.selectByIdForUpdate(actor.getSessionId());
        if (user == null || !UserStatus.ENABLED.getCode().equals(user.getStatus())
                || !actor.getUserType().equals(user.getUserType())
                || session == null || !actor.getUserId().equals(session.getUserId()) || session.getRevokedAt() != null
                || !session.getExpiresAt().isAfter(LocalDateTime.now(ZoneOffset.UTC))
                || !roles.selectRoleCodesByUserIdFresh(actor.getUserId()).contains("admin")
                || !permissions.selectPermissionCodesByUserId(actor.getUserId()).contains("system:user:import")) {
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
    }

    private static boolean usernameConflict(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql && "23505".equals(sql.getSQLState())
                    && sql.getMessage() != null && sql.getMessage().contains("uk_sys_user_username_norm")) {
                return true;
            }
        }
        return false;
    }

    private void failure(LoginUser actor, String ip, List<Entry> rows, int errors, String reason) {
        audit.recordIndependent(AuditEventType.USER_IMPORTED, actor.getUserId(), null, actor.getSessionId(),
                actor.getClientType(), ip, false, reason, summary(rows, 0, errors));
    }

    private static Map<String, Object> summary(List<Entry> rows, int success, int errors) {
        long students = rows.stream().filter(row -> "student".equals(row.input().getUserType())).count();
        long teachers = rows.stream().filter(row -> "teacher".equals(row.input().getUserType())).count();
        return Map.of("total", rows.size(), "successCount", success, "errorCount", errors,
                "studentCount", students, "teacherCount", teachers);
    }
}
