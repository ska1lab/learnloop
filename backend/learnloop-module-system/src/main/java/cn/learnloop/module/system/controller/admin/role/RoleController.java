package cn.learnloop.module.system.controller.admin.role;

import cn.learnloop.framework.common.exception.ServiceException;
import cn.learnloop.framework.common.pojo.CommonResult;
import cn.learnloop.module.system.dal.dataobject.SystemRoleDO;
import cn.learnloop.module.system.dal.mapper.SystemRoleMapper;
import cn.learnloop.module.system.enums.SystemErrorCodeConstants;
import cn.learnloop.module.system.service.permission.PermissionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Set;

@Tag(name = "角色与权限管理")
@RestController
@RequestMapping("/api/system/roles")
public class RoleController {

    private final SystemRoleMapper roleMapper;
    private final PermissionService permissionService;

    public RoleController(SystemRoleMapper roleMapper, PermissionService permissionService) {
        this.roleMapper = roleMapper;
        this.permissionService = permissionService;
    }

    @Operation(summary = "查询角色列表")
    @GetMapping
    @PreAuthorize("@ss.hasPermission('system:role:query')")
    public CommonResult<List<RoleRespVO>> list() {
        List<RoleRespVO> result = roleMapper.selectList(null).stream().map(r -> {
            RoleRespVO vo = new RoleRespVO();
            vo.setId(r.getId());
            vo.setName(r.getName());
            vo.setCode(r.getCode());
            vo.setSort(r.getSort());
            vo.setStatus(r.getStatus());
            vo.setRemark(r.getRemark());
            return vo;
        }).toList();
        return CommonResult.success(result);
    }

    @Operation(summary = "创建角色")
    @PostMapping
    @PreAuthorize("@ss.hasPermission('system:role:manage')")
    public CommonResult<Long> create(@Valid @RequestBody RoleCreateReqVO reqVO) {
        if (roleMapper.selectByCode(reqVO.getCode()) != null) {
            throw new ServiceException(SystemErrorCodeConstants.ROLE_CODE_EXISTS);
        }
        SystemRoleDO role = new SystemRoleDO();
        role.setName(reqVO.getName());
        role.setCode(reqVO.getCode());
        role.setSort(reqVO.getSort() == null ? 0 : reqVO.getSort());
        role.setRemark(reqVO.getRemark() == null ? "" : reqVO.getRemark());
        role.setStatus(0);
        roleMapper.insert(role);
        return CommonResult.success(role.getId());
    }

    @Operation(summary = "给用户分配角色")
    @PutMapping("/assign-user/{userId}")
    @PreAuthorize("@ss.hasPermission('system:role:manage')")
    public CommonResult<Void> assignUserRoles(@PathVariable("userId") Long userId,
                                              @RequestBody Set<Long> roleIds) {
        permissionService.assignUserRoles(userId, roleIds);
        return CommonResult.success();
    }

    @Data
    public static class RoleCreateReqVO {
        @NotBlank(message = "角色名称不能为空")
        private String name;
        @NotBlank(message = "角色编码不能为空")
        private String code;
        private Integer sort;
        private String remark;
    }

    @Data
    public static class RoleRespVO {
        private Long id;
        private String name;
        private String code;
        private Integer sort;
        private Integer status;
        private String remark;
    }
}
