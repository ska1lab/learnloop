package cn.learnloop.module.system.service.permission;

import cn.learnloop.module.system.dal.dataobject.SystemMenuDO;
import cn.learnloop.module.system.dal.dataobject.SystemRoleDO;
import cn.learnloop.module.system.dal.dataobject.SystemRoleMenuDO;
import cn.learnloop.module.system.dal.dataobject.SystemUserRoleDO;
import cn.learnloop.module.system.dal.mapper.SystemMenuMapper;
import cn.learnloop.module.system.dal.mapper.SystemRoleMapper;
import cn.learnloop.module.system.dal.mapper.SystemRoleMenuMapper;
import cn.learnloop.module.system.dal.mapper.SystemUserRoleMapper;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * RBAC 角色与权限查询实现（未配置或无匹配时默认返回空集合，遵循 fail-closed）。
 */
public class PermissionServiceImpl implements PermissionService {

    private final SystemUserRoleMapper userRoleMapper;
    private final SystemRoleMapper roleMapper;
    private final SystemRoleMenuMapper roleMenuMapper;
    private final SystemMenuMapper menuMapper;

    public PermissionServiceImpl(SystemUserRoleMapper userRoleMapper,
                                 SystemRoleMapper roleMapper,
                                 SystemRoleMenuMapper roleMenuMapper,
                                 SystemMenuMapper menuMapper) {
        this.userRoleMapper = userRoleMapper;
        this.roleMapper = roleMapper;
        this.roleMenuMapper = roleMenuMapper;
        this.menuMapper = menuMapper;
    }

    @Override
    public Set<String> getUserRoleCodes(Long userId) {
        List<Long> roleIds = activeRoleIds(userId);
        if (roleIds.isEmpty()) {
            return Collections.emptySet();
        }
        return roleMapper.selectByIds(roleIds).stream()
                .filter(role -> role.getStatus() != null && role.getStatus() == 0)
                .map(SystemRoleDO::getCode)
                .filter(StringUtils::hasText)
                .collect(Collectors.toSet());
    }

    @Override
    public Set<String> getUserPermissions(Long userId) {
        List<Long> roleIds = activeRoleIds(userId);
        if (roleIds.isEmpty()) {
            return Collections.emptySet();
        }
        List<SystemRoleMenuDO> roleMenus = roleMenuMapper.selectListByRoleIds(roleIds);
        if (roleMenus.isEmpty()) {
            return Collections.emptySet();
        }
        List<Long> menuIds = roleMenus.stream()
                .map(SystemRoleMenuDO::getMenuId)
                .distinct()
                .toList();
        return menuMapper.selectByIds(menuIds).stream()
                .filter(menu -> menu.getStatus() != null && menu.getStatus() == 0)
                .map(SystemMenuDO::getPermission)
                .filter(StringUtils::hasText)
                .collect(Collectors.toSet());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void assignUserRoles(Long userId, Set<Long> roleIds) {
        userRoleMapper.deleteByUserId(userId);
        if (roleIds == null || roleIds.isEmpty()) {
            return;
        }
        for (Long roleId : roleIds) {
            SystemUserRoleDO rel = new SystemUserRoleDO();
            rel.setUserId(userId);
            rel.setRoleId(roleId);
            userRoleMapper.insert(rel);
        }
    }

    private List<Long> activeRoleIds(Long userId) {
        if (userId == null) {
            return Collections.emptyList();
        }
        List<SystemUserRoleDO> userRoles = userRoleMapper.selectListByUserId(userId);
        if (userRoles.isEmpty()) {
            return Collections.emptyList();
        }
        return userRoles.stream()
                .map(SystemUserRoleDO::getRoleId)
                .distinct()
                .toList();
    }
}
