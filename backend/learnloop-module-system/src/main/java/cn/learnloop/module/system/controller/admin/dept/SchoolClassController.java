package cn.learnloop.module.system.controller.admin.dept;

import cn.learnloop.framework.common.pojo.CommonResult;
import cn.learnloop.module.system.dal.dataobject.SystemClassDO;
import cn.learnloop.module.system.dal.mapper.SystemClassMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "班级管理")
@RestController
@RequestMapping("/api/system/classes")
public class SchoolClassController {

    private final SystemClassMapper classMapper;

    public SchoolClassController(SystemClassMapper classMapper) {
        this.classMapper = classMapper;
    }

    @Operation(summary = "查询班级列表")
    @GetMapping
    @PreAuthorize("@ss.hasPermission('system:class:query')")
    public CommonResult<List<ClassRespVO>> list() {
        List<ClassRespVO> result = classMapper.selectList(null).stream().map(c -> {
            ClassRespVO vo = new ClassRespVO();
            vo.setId(c.getId());
            vo.setName(c.getName());
            vo.setDeptId(c.getDeptId());
            vo.setGrade(c.getGrade());
            vo.setStatus(c.getStatus());
            return vo;
        }).toList();
        return CommonResult.success(result);
    }

    @Operation(summary = "创建班级")
    @PostMapping
    @PreAuthorize("@ss.hasPermission('system:class:manage')")
    public CommonResult<Long> create(@Valid @RequestBody ClassCreateReqVO reqVO) {
        SystemClassDO schoolClass = new SystemClassDO();
        schoolClass.setName(reqVO.getName());
        schoolClass.setDeptId(reqVO.getDeptId());
        schoolClass.setGrade(reqVO.getGrade() == null ? "" : reqVO.getGrade());
        schoolClass.setStatus(0);
        classMapper.insert(schoolClass);
        return CommonResult.success(schoolClass.getId());
    }

    @Operation(summary = "删除班级")
    @DeleteMapping("/{id}")
    @PreAuthorize("@ss.hasPermission('system:class:manage')")
    public CommonResult<Void> delete(@PathVariable("id") Long id) {
        classMapper.deleteById(id);
        return CommonResult.success();
    }

    @Data
    public static class ClassCreateReqVO {
        @NotBlank(message = "班级名称不能为空")
        private String name;
        @NotNull(message = "院系 ID 不能为空")
        private Long deptId;
        private String grade;
    }

    @Data
    public static class ClassRespVO {
        private Long id;
        private String name;
        private Long deptId;
        private String grade;
        private Integer status;
    }
}
