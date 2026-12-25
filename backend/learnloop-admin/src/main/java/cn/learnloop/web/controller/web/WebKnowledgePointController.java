package cn.learnloop.web.controller.web;

import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.system.course.domain.knowledge.CreateKnowledgePointBO;
import cn.learnloop.system.course.domain.knowledge.KnowledgePointDetailVO;
import cn.learnloop.system.course.domain.knowledge.KnowledgeTreeQueryBO;
import cn.learnloop.system.course.domain.knowledge.KnowledgeTreeVO;
import cn.learnloop.system.course.domain.knowledge.MoveKnowledgePointBO;
import cn.learnloop.system.course.domain.knowledge.UpdateKnowledgePointBO;
import cn.learnloop.system.course.domain.knowledge.UpdateKnowledgePointPrerequisitesBO;
import cn.learnloop.system.course.domain.knowledge.UpdateKnowledgePointStatusBO;
import cn.learnloop.system.course.service.knowledge.IKnowledgePointService;
import cn.learnloop.web.controller.common.AuthControllerSupport;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Web 端课程知识点目录树、前置关系与引用保护接口（/api/web/courses/{courseId}/knowledge-points）。
 */
@RestController
@Validated
@RequestMapping("/api/web/courses/{courseId}/knowledge-points")
@RequiredArgsConstructor
public class WebKnowledgePointController {

    private final IKnowledgePointService knowledgePointService;

    @GetMapping
    @PreAuthorize("@ss.hasPermission('course:knowledge:list')")
    public CommonResult<KnowledgeTreeVO> listKnowledgeTree(@PathVariable("courseId") Long courseId,
                                                           @Valid KnowledgeTreeQueryBO query,
                                                           HttpServletRequest request,
                                                           HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(knowledgePointService.listKnowledgeTree(
                actor,
                courseId,
                query,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @GetMapping("/{pointId}")
    @PreAuthorize("@ss.hasPermission('course:knowledge:query')")
    public CommonResult<KnowledgePointDetailVO> getKnowledgePointDetail(@PathVariable("courseId") Long courseId,
                                                                        @PathVariable("pointId") Long pointId,
                                                                        HttpServletRequest request,
                                                                        HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(knowledgePointService.getKnowledgePointDetail(
                actor,
                courseId,
                pointId,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @PostMapping
    @PreAuthorize("@ss.hasPermission('course:knowledge:create')")
    public CommonResult<KnowledgePointDetailVO> createKnowledgePoint(@PathVariable("courseId") Long courseId,
                                                                     @Valid @RequestBody CreateKnowledgePointBO bo,
                                                                     @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                                                     HttpServletRequest request,
                                                                     HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(knowledgePointService.createKnowledgePoint(
                actor,
                courseId,
                bo,
                idempotencyKey,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @PatchMapping("/{pointId}")
    @PreAuthorize("@ss.hasPermission('course:knowledge:update')")
    public CommonResult<KnowledgePointDetailVO> updateKnowledgePoint(@PathVariable("courseId") Long courseId,
                                                                     @PathVariable("pointId") Long pointId,
                                                                     @Valid @RequestBody UpdateKnowledgePointBO bo,
                                                                     HttpServletRequest request,
                                                                     HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(knowledgePointService.updateKnowledgePoint(
                actor,
                courseId,
                pointId,
                bo,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @PutMapping("/{pointId}/position")
    @PreAuthorize("@ss.hasPermission('course:knowledge:move')")
    public CommonResult<KnowledgePointDetailVO> moveKnowledgePoint(@PathVariable("courseId") Long courseId,
                                                                   @PathVariable("pointId") Long pointId,
                                                                   @Valid @RequestBody MoveKnowledgePointBO bo,
                                                                   HttpServletRequest request,
                                                                   HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(knowledgePointService.moveKnowledgePoint(
                actor,
                courseId,
                pointId,
                bo,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @PutMapping("/{pointId}/prerequisites")
    @PreAuthorize("@ss.hasPermission('course:knowledge:prerequisite')")
    public CommonResult<KnowledgePointDetailVO> updatePrerequisites(@PathVariable("courseId") Long courseId,
                                                                    @PathVariable("pointId") Long pointId,
                                                                    @Valid @RequestBody UpdateKnowledgePointPrerequisitesBO bo,
                                                                    HttpServletRequest request,
                                                                    HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(knowledgePointService.updatePrerequisites(
                actor,
                courseId,
                pointId,
                bo,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @PutMapping("/{pointId}/status")
    @PreAuthorize("@ss.hasPermission('course:knowledge:status')")
    public CommonResult<KnowledgePointDetailVO> updateStatus(@PathVariable("courseId") Long courseId,
                                                             @PathVariable("pointId") Long pointId,
                                                             @Valid @RequestBody UpdateKnowledgePointStatusBO bo,
                                                             HttpServletRequest request,
                                                             HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(knowledgePointService.updateStatus(
                actor,
                courseId,
                pointId,
                bo,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @DeleteMapping("/{pointId}")
    @PreAuthorize("@ss.hasPermission('course:knowledge:delete')")
    public CommonResult<Void> deleteKnowledgePoint(@PathVariable("courseId") Long courseId,
                                                   @PathVariable("pointId") Long pointId,
                                                   @RequestParam("version") @Min(value = 1, message = "version 必须为正整数") Integer version,
                                                   HttpServletRequest request,
                                                   HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        knowledgePointService.deleteKnowledgePoint(
                actor,
                courseId,
                pointId,
                version,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        );
        return CommonResult.success(null);
    }
}
