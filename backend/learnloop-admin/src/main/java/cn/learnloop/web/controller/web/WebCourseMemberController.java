package cn.learnloop.web.controller.web;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.common.pojo.PageParam;
import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.system.course.domain.entity.CourseMember;
import cn.learnloop.system.course.domain.enums.CourseMemberRole;
import cn.learnloop.system.course.domain.student.CourseMemberAddBO;
import cn.learnloop.system.course.domain.student.CourseMemberEventItemVO;
import cn.learnloop.system.course.domain.student.CourseMemberEventPageQueryBO;
import cn.learnloop.system.course.domain.student.CourseMemberLookupBO;
import cn.learnloop.system.course.domain.student.CourseMemberPageQueryBO;
import cn.learnloop.system.course.domain.team.bo.AddCollaboratorBO;
import cn.learnloop.system.course.domain.team.bo.TeacherLookupBO;
import cn.learnloop.system.course.domain.team.bo.TeacherMemberPageQueryBO;
import cn.learnloop.system.course.mapper.CourseMemberMapper;
import cn.learnloop.system.course.service.student.ICourseStudentMemberService;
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
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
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
 * Web 端课程成员统一入口控制器（/api/web/courses/{courseId}/members* 与 /member-events）。
 * <p>按成员角色安全分发至教师团队服务（#72）与学生成员服务（#73）；移除操作先由下层服务完成授权复核，fail-closed 不泄露跨课存在性。</p>
 */
@Slf4j
@RestController
@Validated
@RequestMapping("/api/web/courses/{courseId}")
@RequiredArgsConstructor
public class WebCourseMemberController {

    private final ICourseTeacherTeamService teacherTeamService;
    private final ICourseStudentMemberService studentMemberService;
    private final CourseMemberMapper courseMemberMapper;

    @GetMapping("/members")
    @PreAuthorize("@ss.hasPermission('course:member:list')")
    public CommonResult<PageResult<?>> pageMembers(@PathVariable("courseId") Long courseId,
                                                   @Valid CourseMemberPageRequest query,
                                                   HttpServletRequest request,
                                                   HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        CourseMemberRole role = parseRequiredRole(query.getMemberRole());
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);

        if (role == CourseMemberRole.TEACHER) {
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

        CourseMemberPageQueryBO studentQuery = new CourseMemberPageQueryBO();
        studentQuery.setPageNo(query.getPageNo());
        studentQuery.setPageSize(query.getPageSize());
        studentQuery.setMemberRole(CourseMemberRole.STUDENT.name());
        studentQuery.setMemberStatus(query.getMemberStatus());
        studentQuery.setClassName(query.getClassName());
        studentQuery.setKeyword(query.getKeyword());
        return CommonResult.success(studentMemberService.pageStudentMembers(
                actor,
                courseId,
                studentQuery,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @GetMapping("/member-events")
    @PreAuthorize("@ss.hasPermission('course:member:history')")
    public CommonResult<PageResult<CourseMemberEventItemVO>> pageMemberEvents(
            @PathVariable("courseId") Long courseId,
            @Valid CourseMemberEventPageQueryBO query,
            HttpServletRequest request,
            HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(studentMemberService.pageCourseMemberEvents(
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
        CourseMemberRole role = parseRequiredRole(body.getMemberRole());
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);

        if (role == CourseMemberRole.TEACHER) {
            TeacherLookupBO bo = new TeacherLookupBO();
            bo.setUsername(body.getUsername());
            return CommonResult.success(teacherTeamService.lookupTeacher(
                    actor,
                    courseId,
                    bo,
                    AuthControllerSupport.extractMeta(request),
                    request.getRequestURI()
            ));
        }

        CourseMemberLookupBO bo = new CourseMemberLookupBO();
        bo.setUsername(body.getUsername());
        bo.setMemberRole(CourseMemberRole.STUDENT.name());
        return CommonResult.success(studentMemberService.lookupStudent(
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
        CourseMemberRole role = parseRequiredRole(body.getMemberRole());
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);

        if (role == CourseMemberRole.TEACHER) {
            AddCollaboratorBO bo = new AddCollaboratorBO();
            bo.setUserId(body.getUserId());
            bo.setUsername(body.getUsername());
            return CommonResult.success(teacherTeamService.addCollaborator(
                    actor,
                    courseId,
                    bo,
                    AuthControllerSupport.extractMeta(request),
                    request.getRequestURI()
            ));
        }

        CourseMemberAddBO bo = new CourseMemberAddBO();
        bo.setUserId(body.getUserId());
        bo.setUsername(body.getUsername());
        bo.setMemberRole(CourseMemberRole.STUDENT.name());
        bo.setConfirmRestore(body.getConfirmRestore());
        return CommonResult.success(studentMemberService.addOrRestoreStudent(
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

        // 无论目标是否存在，都交由对应服务在锁内优先校验调用者课程权限（越权/跨课一律 403，不泄露目标信息）。
        CourseMember target;
        try {
            target = courseMemberMapper.selectMember(courseId, userId);
        } catch (DataAccessException ex) {
            log.error("[course-member][db error routing delete courseId={} err={}]",
                    courseId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }

        if (target != null && CourseMemberRole.TEACHER.name().equals(target.getMemberRole())) {
            teacherTeamService.removeCollaborator(
                    actor,
                    courseId,
                    userId,
                    AuthControllerSupport.extractMeta(request),
                    request.getRequestURI()
            );
        } else {
            studentMemberService.removeStudent(
                    actor,
                    courseId,
                    userId,
                    AuthControllerSupport.extractMeta(request),
                    request.getRequestURI()
            );
        }
        return CommonResult.success(null);
    }

    private static CourseMemberRole parseRequiredRole(String rawRole) {
        if (rawRole == null || rawRole.isBlank()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请指定成员角色（TEACHER 或 STUDENT）");
        }
        String normalized = rawRole.strip().toUpperCase(Locale.ROOT);
        if (CourseMemberRole.TEACHER.name().equals(normalized)) {
            return CourseMemberRole.TEACHER;
        }
        if (CourseMemberRole.STUDENT.name().equals(normalized)) {
            return CourseMemberRole.STUDENT;
        }
        throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "不支持的成员角色: " + rawRole);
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
