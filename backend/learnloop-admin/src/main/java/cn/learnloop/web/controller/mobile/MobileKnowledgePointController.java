package cn.learnloop.web.controller.mobile;

import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.system.course.domain.knowledge.MobileKnowledgePointDetailVO;
import cn.learnloop.system.course.domain.knowledge.MobileKnowledgeTreeVO;
import cn.learnloop.system.course.service.knowledge.IMobileKnowledgePointService;
import cn.learnloop.web.controller.common.AuthControllerSupport;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Mobile H5 学生端知识点目录树与详情只读接口（/api/mobile/courses/{courseId}/knowledge-points，Issue #76）。
 */
@RestController
@RequestMapping("/api/mobile/courses/{courseId}/knowledge-points")
@RequiredArgsConstructor
public class MobileKnowledgePointController {

    private final IMobileKnowledgePointService mobileKnowledgePointService;

    @GetMapping
    @PreAuthorize("@ss.hasPermission('course:knowledge:list')")
    public CommonResult<MobileKnowledgeTreeVO> listKnowledgeTree(@PathVariable("courseId") Long courseId,
                                                                 @RequestParam(value = "keyword", required = false) String keyword,
                                                                 HttpServletRequest request,
                                                                 HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(mobileKnowledgePointService.listKnowledgeTree(
                actor,
                courseId,
                keyword,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @GetMapping("/{pointId}")
    @PreAuthorize("@ss.hasPermission('course:knowledge:query')")
    public CommonResult<MobileKnowledgePointDetailVO> getKnowledgePointDetail(@PathVariable("courseId") Long courseId,
                                                                              @PathVariable("pointId") Long pointId,
                                                                              HttpServletRequest request,
                                                                              HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(mobileKnowledgePointService.getKnowledgePointDetail(
                actor,
                courseId,
                pointId,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }
}
