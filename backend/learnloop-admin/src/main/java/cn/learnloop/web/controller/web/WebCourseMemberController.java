package cn.learnloop.web.controller.web;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.common.pojo.PageParam;
import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.system.course.domain.enums.CourseMemberRole;
import cn.learnloop.system.course.domain.team.bo.AddCollaboratorBO;
import cn.learnloop.system.course.domain.team.bo.TeacherLookupBO;
import cn.learnloop.system.course.domain.team.bo.TeacherMemberEventPageQueryBO;
import cn.learnloop.system.course.domain.team.bo.TeacherMemberPageQueryBO;
import cn.learnloop.system.course.domain.team.vo.TeacherMemberEventItemVO;
import cn.learnloop.system.course.service.team.ICourseTeacherTeamService;
import cn.learnloop.web.controller.common.AuthControllerSupport;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Web 端课程成员共用入口控制器（/api/web/courses/{courseId}/members* 与 /member-events）。
 * <p>M2.1 #72 先接入教师团队与成员变更记录，后续 #73 在同一入口接入学生成员分支。</p>
 */
@RestController
@Validated
@RequestMapping("/api/web/courses/{courseId}")
@RequiredArgsConstructor
public class WebCourseMemberController {

    private final ICourseTeacherTeamService teacherTeamService;

    @GetMapping("/members")
    @PreAuthorize("@ss.hasPermission('course:member:list')")
    public CommonResult<PageResult<?>> pageMembers(@PathVariable("courseId") Long courseId,
                                                   @Valid CourseMemberPageRequest query,
                                                   HttpServletRequest request,
                                                   HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        String role = requireSupportedTeacherRole(query.getMemberRole());
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);

        TeacherMemberPageQueryBO teacherQuery = new TeacherMemberPageQueryBO();
        teacherQuery.setPageNo(query.getPageNo());
        teacherQuery.setPageSize(query.getPageSize());
        teacherQuery.setMemberStatus(query.getMemberStatus());
        teacherQuery.setKeyword(query.getKeyword());
        return CommonResult.success(teacherTeamService.pageTeacherMembers(
                actor,
                courseId,
                teacherQuery,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @GetMapping("/member-events")
    @PreAuthorize("@ss.hasPermission('course:member:history')")
    public CommonResult<PageResult<TeacherMemberEventItemVO>> pageMemberEvents(
            @PathVariable("courseId") Long courseId,
            @Valid TeacherMemberEventPageQueryBO query,
            HttpServletRequest request,
            HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(teacherTeamService.pageMemberEvents(
                actor,
                courseId,
                query,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @PostMapping("/members/lookup")
    @PreAuthorize("@ss.hasPermission('course:member:lookup')")
    public CommonResult<?> lookupMember(@PathVariable("courseId") Long courseId,
                                        @Valid @RequestBody CourseMemberLookupRequest body,
                                        HttpServletRequest request,
                                        HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        if (body.hasUnknownFields()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求包含不支持的字段");
        }
        requireSupportedTeacherRole(body.getMemberRole());

        TeacherLookupBO bo = new TeacherLookupBO();
        bo.setUsername(body.getUsername());
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(teacherTeamService.lookupTeacher(
                actor,
                courseId,
                bo,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @PostMapping("/members")
    @PreAuthorize("@ss.hasPermission('course:member:add')")
    public CommonResult<?> addMember(@PathVariable("courseId") Long courseId,
                                     @Valid @RequestBody CourseMemberAddRequest body,
                                     HttpServletRequest request,
                                     HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        if (body.hasUnknownFields()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求包含不支持的字段");
        }
        requireSupportedTeacherRole(body.getMemberRole());

        AddCollaboratorBO bo = new AddCollaboratorBO();
        bo.setUserId(body.getUserId());
        bo.setUsername(body.getUsername());
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(teacherTeamService.addCollaborator(
                actor,
                courseId,
                bo,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @DeleteMapping("/members/{userId}")
    @PreAuthorize("@ss.hasPermission('course:member:remove')")
    public CommonResult<Void> removeMember(@PathVariable("courseId") Long courseId,
                                           @PathVariable("userId") Long userId,
                                           HttpServletRequest request,
                                           HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        teacherTeamService.removeCollaborator(
                actor,
                courseId,
                userId,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        );
        return CommonResult.success(null);
    }

    private static String requireSupportedTeacherRole(String rawRole) {
        if (rawRole == null || rawRole.isBlank()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请指定成员角色（TEACHER）");
        }
        String normalized = rawRole.strip().toUpperCase(Locale.ROOT);
        if (CourseMemberRole.TEACHER.name().equals(normalized)) {
            return normalized;
        }
        throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "当前接口版本仅支持 TEACHER 成员角色");
    }

    @Data
    @EqualsAndHashCode(callSuper = true)
    public static class CourseMemberPageRequest extends PageParam {
        private String memberRole;
        private String memberStatus;
        private String className;
        private String keyword;
    }

    @Data
    @JsonIgnoreProperties(ignoreUnknown = false)
    public static class CourseMemberLookupRequest {

        @NotBlank(message = "学号或工号不能为空")
        @Size(max = 64, message = "学号或工号长度不能超过 64 个字符")
        private String username;

        @NotBlank(message = "成员角色不能为空")
        private String memberRole;

        @Getter(AccessLevel.NONE)
        private final Set<String> unknownFields = new LinkedHashSet<>();

        @JsonAnySetter
        public void captureUnknownField(String name, Object value) {
            if (name != null) {
                this.unknownFields.add(name);
            }
        }

        public boolean hasUnknownFields() {
            return !unknownFields.isEmpty();
        }
    }

    @Data
    @JsonIgnoreProperties(ignoreUnknown = false)
    public static class CourseMemberAddRequest {

        @NotBlank(message = "目标用户 ID 不能为空")
        @Pattern(regexp = "^[1-9][0-9]*$", message = "目标用户 ID 必须为正整数字符串")
        private String userId;

        @NotBlank(message = "学号或工号不能为空")
        @Size(max = 64, message = "学号或工号长度不能超过 64 个字符")
        private String username;

        @NotBlank(message = "成员角色不能为空")
        private String memberRole;

        private Boolean confirmRestore;

        @Getter(AccessLevel.NONE)
        private final Set<String> unknownFields = new LinkedHashSet<>();

        @JsonAnySetter
        public void captureUnknownField(String name, Object value) {
            if (name != null) {
                this.unknownFields.add(name);
            }
        }

        public boolean hasUnknownFields() {
            return !unknownFields.isEmpty();
        }
    }
}
