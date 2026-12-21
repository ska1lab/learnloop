package cn.learnloop.module.system.controller.admin.dept;

import cn.learnloop.framework.common.pojo.CommonResult;
import cn.learnloop.module.system.dal.dataobject.SystemDeptDO;
import cn.learnloop.module.system.dal.mapper.SystemDeptMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "院系管理")
@RestController
@RequestMapping("/api/system/depts")
public class DeptController {

    private final SystemDeptMapper deptMapper;

    public DeptController(SystemDeptMapper deptMapper) {
        this.deptMapper = deptMapper;
    }

    @Operation(summary = "查询院系列表")
    @GetMapping
    @PreAuthorize("@ss.hasPermission('system:dept:query')")
    public CommonResult<List<DeptRespVO>> list() {
        List<DeptRespVO> result = deptMapper.selectList(null).stream().map(d -> {
            DeptRespVO vo = new DeptRespVO();
            vo.setId(d.getId());
            vo.setName(d.getName());
            vo.setParentId(d.getParentId());
            vo.setSort(d.getSort());
            vo.setStatus(d.getStatus());
            return vo;
        }).toList();
        return CommonResult.success(result);
    }

    @Operation(summary = "创建院系")
    @PostMapping
    @PreAuthorize("@ss.hasPermission('system:dept:manage')")
    public CommonResult<Long> create(@Valid @RequestBody DeptCreateReqVO reqVO) {
        SystemDeptDO dept = new SystemDeptDO();
        dept.setName(reqVO.getName());
        dept.setParentId(reqVO.getParentId() == null ? 0L : reqVO.getParentId());
        dept.setSort(reqVO.getSort() == null ? 0 : reqVO.getSort());
        dept.setStatus(0);
        deptMapper.insert(dept);
        return CommonResult.success(dept.getId());
    }

    @Operation(summary = "删除院系")
    @DeleteMapping("/{id}")
    @PreAuthorize("@ss.hasPermission('system:dept:manage')")
    public CommonResult<Void> delete(@PathVariable("id") Long id) {
        deptMapper.deleteById(id);
        return CommonResult.success();
    }

    @Data
    public static class DeptCreateReqVO {
        @NotBlank(message = "院系名称不能为空")
        private String name;
        private Long parentId;
        private Integer sort;
    }

    @Data
    public static class DeptRespVO {
        private Long id;
        private String name;
        private Long parentId;
        private Integer sort;
        private Integer status;
    }
}
