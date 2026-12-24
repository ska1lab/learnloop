package cn.learnloop.system.system.service.user;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.common.exception.enums.SystemErrorCodeConstants;
import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.system.domain.bo.UserPageFilter;
import cn.learnloop.system.system.domain.bo.UserPageQueryBO;
import cn.learnloop.system.system.domain.enums.RoleCode;
import cn.learnloop.system.system.domain.enums.UserStatus;
import cn.learnloop.system.system.domain.enums.UserType;
import cn.learnloop.system.system.domain.vo.UserDetailVO;
import cn.learnloop.system.system.domain.vo.UserQueryRow;
import cn.learnloop.system.system.domain.vo.UserRoleCodeRow;
import cn.learnloop.system.system.domain.vo.UserSummaryVO;
import cn.learnloop.system.system.mapper.SysRoleMapper;
import cn.learnloop.system.system.mapper.SysUserMapper;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 平台用户管理查询服务实现。
 */
@Service
@RequiredArgsConstructor
public class SystemUserServiceImpl implements ISystemUserService {

    private final SysUserMapper sysUserMapper;
    private final SysRoleMapper sysRoleMapper;
    private final ManagementScopeGuard managementScopeGuard;
    private final UserProfileAssembler userProfileAssembler;

    @Override
    public PageResult<UserSummaryVO> pageUsers(LoginUser actor, UserPageQueryBO query) {
        ManagementScope scope = managementScopeGuard.resolveScope(actor);
        if (scope == ManagementScope.NONE) {
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }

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

    private UserPageFilter buildFilter(UserPageQueryBO query) {
        String userType = validateUserType(query.getUserType());
        String status = validateStatus(query.getStatus());
        String roleCode = validateRoleCode(query.getRoleCode());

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

    private static String validateUserType(String raw) {
        String trimmed = trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        UserType type = UserType.fromCode(trimmed);
        if (type == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "不支持的业务身份筛选值");
        }
        return type.getCode();
    }

    private static String validateStatus(String raw) {
        String trimmed = trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        for (UserStatus status : UserStatus.values()) {
            if (status.getCode().equals(trimmed)) {
                return status.getCode();
            }
        }
        throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "不支持的账号状态筛选值");
    }

    private static String validateRoleCode(String raw) {
        String trimmed = trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        for (RoleCode role : RoleCode.values()) {
            if (role.getCode().equals(trimmed)) {
                return role.getCode();
            }
        }
        throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "不支持的系统角色筛选值");
    }

    public static String toContainsLikePattern(String raw) {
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

    private static String trimToNull(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.strip();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
