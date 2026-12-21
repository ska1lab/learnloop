package cn.learnloop.module.system.controller.admin.user;

import cn.learnloop.framework.common.exception.ServiceException;
import cn.learnloop.framework.common.pojo.CommonResult;
import cn.learnloop.framework.common.pojo.PageParam;
import cn.learnloop.framework.common.pojo.PageResult;
import cn.learnloop.module.system.controller.admin.user.vo.UserCreateReqVO;
import cn.learnloop.module.system.controller.admin.user.vo.UserRespVO;
import cn.learnloop.module.system.dal.dataobject.SystemUserDO;
import cn.learnloop.module.system.dal.mapper.SystemUserMapper;
import cn.learnloop.module.system.enums.SystemErrorCodeConstants;
import cn.learnloop.module.system.service.permission.PermissionService;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "用户管理")
@RestController
@RequestMapping("/api/system/users")
public class UserController {

    private final SystemUserMapper userMapper;
    private final PermissionService permissionService;
    private final PasswordEncoder passwordEncoder;

    public UserController(SystemUserMapper userMapper,
                          PermissionService permissionService,
                          PasswordEncoder passwordEncoder) {
        this.userMapper = userMapper;
        this.permissionService = permissionService;
        this.passwordEncoder = passwordEncoder;
    }

    @Operation(summary = "分页查询用户")
    @GetMapping
    @PreAuthorize("@ss.hasPermission('system:user:query')")
    public CommonResult<PageResult<UserRespVO>> page(@Valid PageParam pageParam) {
        Page<SystemUserDO> page = userMapper.selectPage(
                new Page<>(pageParam.getPageNo(), pageParam.getPageSize()), null);
        List<UserRespVO> list = page.getRecords().stream().map(UserController::toResp).toList();
        return CommonResult.success(new PageResult<>(list, page.getTotal()));
    }

    @Operation(summary = "查询用户详情")
    @GetMapping("/{id}")
    @PreAuthorize("@ss.hasPermission('system:user:query')")
    public CommonResult<UserRespVO> get(@PathVariable("id") Long id) {
        SystemUserDO user = userMapper.selectById(id);
        if (user == null) {
            throw new ServiceException(SystemErrorCodeConstants.USER_NOT_EXISTS);
        }
        return CommonResult.success(toResp(user));
    }

    @Operation(summary = "创建用户")
    @PostMapping
    @PreAuthorize("@ss.hasPermission('system:user:manage')")
    @Transactional(rollbackFor = Exception.class)
    public CommonResult<Long> create(@Valid @RequestBody UserCreateReqVO reqVO) {
        if (userMapper.selectByUsername(reqVO.getUsername()) != null) {
            throw new ServiceException(SystemErrorCodeConstants.USER_USERNAME_EXISTS);
        }
        SystemUserDO user = new SystemUserDO();
        user.setUsername(reqVO.getUsername());
        user.setPassword(passwordEncoder.encode(reqVO.getPassword()));
        user.setNickname(reqVO.getNickname());
        user.setUserType(reqVO.getUserType());
        user.setEmail(reqVO.getEmail() == null ? "" : reqVO.getEmail());
        user.setDeptId(reqVO.getDeptId());
        user.setClassId(reqVO.getClassId());
        user.setStatus(0);
        userMapper.insert(user);
        if (reqVO.getRoleIds() != null && !reqVO.getRoleIds().isEmpty()) {
            permissionService.assignUserRoles(user.getId(), reqVO.getRoleIds());
        }
        return CommonResult.success(user.getId());
    }

    @Operation(summary = "删除用户")
    @DeleteMapping("/{id}")
    @PreAuthorize("@ss.hasPermission('system:user:manage')")
    public CommonResult<Void> delete(@PathVariable("id") Long id) {
        userMapper.deleteById(id);
        return CommonResult.success();
    }

    private static UserRespVO toResp(SystemUserDO user) {
        UserRespVO vo = new UserRespVO();
        vo.setId(user.getId());
        vo.setUsername(user.getUsername());
        vo.setNickname(user.getNickname());
        vo.setUserType(user.getUserType());
        vo.setEmail(user.getEmail());
        vo.setDeptId(user.getDeptId());
        vo.setClassId(user.getClassId());
        vo.setStatus(user.getStatus());
        vo.setCreateTime(user.getCreateTime());
        return vo;
    }
}
