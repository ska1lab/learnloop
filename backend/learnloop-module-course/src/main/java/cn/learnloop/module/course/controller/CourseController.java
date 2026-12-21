package cn.learnloop.module.course.controller;

import cn.learnloop.framework.common.exception.ServiceException;
import cn.learnloop.framework.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.common.pojo.CommonResult;
import cn.learnloop.framework.security.core.LoginUser;
import cn.learnloop.framework.security.core.SecurityFrameworkUtils;
import cn.learnloop.module.course.dal.dataobject.CourseDO;
import cn.learnloop.module.course.dal.dataobject.CourseMemberDO;
import cn.learnloop.module.course.dal.mapper.CourseMapper;
import cn.learnloop.module.course.dal.mapper.CourseMemberMapper;
import cn.learnloop.module.course.enums.CourseErrorCodeConstants;
import cn.learnloop.module.course.service.member.CourseMembershipService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.Data;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "课程与成员管理")
@RestController
@RequestMapping("/api/course/courses")
public class CourseController {

    private final CourseMapper courseMapper;
    private final CourseMemberMapper memberMapper;
    private final CourseMembershipService membershipService;

    public CourseController(CourseMapper courseMapper,
                            CourseMemberMapper memberMapper,
                            CourseMembershipService membershipService) {
        this.courseMapper = courseMapper;
        this.memberMapper = memberMapper;
        this.membershipService = membershipService;
    }

    @Operation(summary = "创建课程（创建者自动加入授课教师成员）")
    @PostMapping
    @PreAuthorize("@ss.hasPermission('course:manage')")
    @Transactional(rollbackFor = Exception.class)
    public CommonResult<Long> create(@Valid @RequestBody CourseCreateReqVO reqVO) {
        LoginUser user = currentUser();
        if (courseMapper.selectByCode(reqVO.getCode()) != null) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_CODE_EXISTS);
        }
        CourseDO course = new CourseDO();
        course.setCode(reqVO.getCode());
        course.setName(reqVO.getName());
        course.setDescription(reqVO.getDescription() == null ? "" : reqVO.getDescription());
        course.setTerm(reqVO.getTerm() == null ? "" : reqVO.getTerm());
        course.setTeacherId(user.getUserId());
        course.setStatus(0);
        courseMapper.insert(course);

        CourseMemberDO teacher = new CourseMemberDO();
        teacher.setCourseId(course.getId());
        teacher.setUserId(user.getUserId());
        teacher.setMemberRole("teacher");
        memberMapper.insert(teacher);
        return CommonResult.success(course.getId());
    }

    @Operation(summary = "查询课程详情（仅课程成员可访问）")
    @GetMapping("/{courseId}")
    @PreAuthorize("@ss.hasPermission('course:query')")
    public CommonResult<CourseDO> get(@PathVariable("courseId") Long courseId) {
        LoginUser user = currentUser();
        membershipService.requireMember(courseId, user.getUserId(), "/api/course/courses/" + courseId);
        CourseDO course = courseMapper.selectById(courseId);
        if (course == null) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_NOT_EXISTS);
        }
        return CommonResult.success(course);
    }

    @Operation(summary = "查询课程成员列表（仅课程成员可访问）")
    @GetMapping("/{courseId}/members")
    @PreAuthorize("@ss.hasPermission('course:query')")
    public CommonResult<List<CourseMemberDO>> listMembers(@PathVariable("courseId") Long courseId) {
        LoginUser user = currentUser();
        membershipService.requireMember(courseId, user.getUserId(), "/api/course/courses/" + courseId + "/members");
        return CommonResult.success(memberMapper.selectListByCourse(courseId));
    }

    @Operation(summary = "添加课程成员（仅授课教师可操作）")
    @PostMapping("/{courseId}/members")
    @PreAuthorize("@ss.hasPermission('course:member:manage')")
    public CommonResult<Long> addMember(@PathVariable("courseId") Long courseId,
                                        @Valid @RequestBody AddMemberReqVO reqVO) {
        LoginUser user = currentUser();
        membershipService.requireTeacher(courseId, user.getUserId(), "/api/course/courses/" + courseId + "/members");
        CourseMemberDO existing = memberMapper.selectByCourseAndUser(courseId, reqVO.getUserId());
        if (existing != null) {
            return CommonResult.success(existing.getId());
        }
        CourseMemberDO member = new CourseMemberDO();
        member.setCourseId(courseId);
        member.setUserId(reqVO.getUserId());
        member.setMemberRole(reqVO.getMemberRole());
        memberMapper.insert(member);
        return CommonResult.success(member.getId());
    }

    private LoginUser currentUser() {
        return SecurityFrameworkUtils.getLoginUser()
                .orElseThrow(() -> new ServiceException(GlobalErrorCodeConstants.UNAUTHORIZED));
    }

    @Data
    public static class CourseCreateReqVO {
        @NotBlank(message = "课程编码不能为空")
        private String code;
        @NotBlank(message = "课程名称不能为空")
        private String name;
        private String description;
        private String term;
    }

    @Data
    public static class AddMemberReqVO {
        @NotNull(message = "用户 ID 不能为空")
        private Long userId;
        @NotBlank(message = "成员角色不能为空")
        @Pattern(regexp = "teacher|student", message = "成员角色仅支持 teacher / student")
        private String memberRole;
    }
}
