package cn.learnloop.web.controller.mobile;

import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.system.system.domain.bo.ChangePasswordBO;
import cn.learnloop.system.system.domain.bo.UpdateProfileBO;
import cn.learnloop.system.system.domain.enums.ClientType;
import cn.learnloop.system.system.domain.vo.MySessionVO;
import cn.learnloop.system.system.domain.vo.UserProfileVO;
import cn.learnloop.system.system.service.auth.AuthProperties;
import cn.learnloop.system.system.service.profile.IProfileService;
import cn.learnloop.system.system.service.session.IMySessionService;
import cn.learnloop.web.controller.common.ProfileControllerSupport;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Mobile H5 端个人中心接口（/api/mobile/profile，仅限当前登录的学生本人）。
 */
@RestController
@RequestMapping("/api/mobile/profile")
@RequiredArgsConstructor
public class MobileProfileController {

    private final IProfileService profileService;
    private final IMySessionService mySessionService;
    private final AuthProperties authProperties;

    @GetMapping
    public CommonResult<UserProfileVO> getProfile(HttpServletRequest request, HttpServletResponse response) {
        return ProfileControllerSupport.handleGetProfile(profileService, request, response);
    }

    @PatchMapping
    public CommonResult<Void> updateProfile(@RequestBody UpdateProfileBO bo,
                                            HttpServletRequest request,
                                            HttpServletResponse response) {
        return ProfileControllerSupport.handlePatchProfile(profileService, bo, request, response);
    }

    @PostMapping("/change-password")
    public CommonResult<Void> changePassword(@RequestBody ChangePasswordBO bo,
                                             HttpServletRequest request,
                                             HttpServletResponse response) {
        return ProfileControllerSupport.handleChangePassword(
                profileService, authProperties, ClientType.MOBILE, bo, request, response);
    }

    @GetMapping("/sessions")
    public CommonResult<List<MySessionVO>> listSessions(HttpServletRequest request, HttpServletResponse response) {
        return ProfileControllerSupport.handleListMySessions(mySessionService, request, response);
    }

    @DeleteMapping("/sessions/{id}")
    public CommonResult<Void> revokeSession(@PathVariable("id") Long id,
                                            HttpServletRequest request,
                                            HttpServletResponse response) {
        return ProfileControllerSupport.handleRevokeMySession(
                mySessionService, authProperties, ClientType.MOBILE, id, request, response);
    }
}
