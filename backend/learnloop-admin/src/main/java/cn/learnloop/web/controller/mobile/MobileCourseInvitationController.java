package cn.learnloop.web.controller.mobile;

import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.system.course.domain.invitation.MobileCourseInvitationJoinVO;
import cn.learnloop.system.course.domain.invitation.MobileCourseInvitationPreviewVO;
import cn.learnloop.system.course.domain.invitation.MobileInvitationCodeBO;
import cn.learnloop.system.course.service.invitation.ICourseInvitationService;
import cn.learnloop.web.controller.common.AuthControllerSupport;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Mobile H5 学生端邀请码预览与确认入课接口（/api/mobile/course-invitations，Issue #74）。
 */
@RestController
@Validated
@RequestMapping("/api/mobile/course-invitations")
@RequiredArgsConstructor
public class MobileCourseInvitationController {

    private final ICourseInvitationService invitationService;

    @PostMapping("/preview")
    @PreAuthorize("@ss.hasPermission('course:invitation:preview')")
    public CommonResult<MobileCourseInvitationPreviewVO> preview(@RequestBody @Valid MobileInvitationCodeBO bo,
                                                                 HttpServletRequest request,
                                                                 HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(invitationService.previewInvitation(
                actor,
                bo,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @PostMapping("/join")
    @PreAuthorize("@ss.hasPermission('course:invitation:join')")
    public CommonResult<MobileCourseInvitationJoinVO> join(@RequestBody @Valid MobileInvitationCodeBO bo,
                                                           HttpServletRequest request,
                                                           HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(invitationService.joinByInvitation(
                actor,
                bo,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }
}
