package cn.learnloop.web.controller.mobile;

import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.system.agent.plan.*;
import cn.learnloop.web.controller.common.AuthControllerSupport;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/mobile/courses/{courseId}/study-plan")
@PreAuthorize("@ss.hasPermission('course:plan:manage')")
public class MobileStudyPlanController {
    private static final String AI =
            "@ss.hasPermission('course:plan:manage') and @ss.hasPermission('course:agent:plan:generate')";
    private final IStudyPlanService plans;
    private final IStudyPlanAgentService agent;

    private PlanRequest context(Long courseId, HttpServletRequest request, HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        return new PlanRequest(SecurityFrameworkUtils.getLoginUser().orElse(null), courseId,
                AuthControllerSupport.extractMeta(request), request.getRequestURI());
    }

    @GetMapping
    public CommonResult<IStudyPlanService.ListVO> get(@PathVariable("courseId") Long courseId,
                                                      HttpServletRequest request, HttpServletResponse response) {
        return CommonResult.success(plans.get(context(courseId, request, response)));
    }

    @PostMapping
    public CommonResult<IStudyPlanService.PlanVO> create(@PathVariable("courseId") Long courseId,
                                                         @Valid @RequestBody IStudyPlanService.PlanInput body,
                                                         HttpServletRequest request, HttpServletResponse response) {
        return CommonResult.success(plans.create(context(courseId, request, response), body));
    }

    @PatchMapping
    public CommonResult<IStudyPlanService.PlanVO> update(@PathVariable("courseId") Long courseId,
                                                         @Valid @RequestBody IStudyPlanService.PlanPatchBO body,
                                                         HttpServletRequest request, HttpServletResponse response) {
        return CommonResult.success(plans.update(context(courseId, request, response), body));
    }

    @PostMapping("/items")
    public CommonResult<IStudyPlanService.PlanItemVO> addItem(@PathVariable("courseId") Long courseId,
                                                              @Valid @RequestBody IStudyPlanService.ItemBO body,
                                                              HttpServletRequest request, HttpServletResponse response) {
        return CommonResult.success(plans.addItem(context(courseId, request, response), body));
    }

    @PatchMapping("/items/{itemId}")
    public CommonResult<IStudyPlanService.PlanItemVO> updateItem(@PathVariable("courseId") Long courseId,
                                                                 @PathVariable("itemId") Long itemId,
                                                                 @RequestParam("version") int version,
                                                                 @Valid @RequestBody IStudyPlanService.ItemBO body,
                                                                 HttpServletRequest request, HttpServletResponse response) {
        return CommonResult.success(plans.updateItem(context(courseId, request, response), itemId, version, body));
    }

    @PutMapping("/items/{itemId}/completion")
    public CommonResult<IStudyPlanService.PlanItemVO> completeItem(@PathVariable("courseId") Long courseId,
                                                                   @PathVariable("itemId") Long itemId,
                                                                   @Valid @RequestBody IStudyPlanService.CompleteBO body,
                                                                   HttpServletRequest request, HttpServletResponse response) {
        return CommonResult.success(plans.completeItem(context(courseId, request, response), itemId, body));
    }

    @DeleteMapping("/items/{itemId}")
    public CommonResult<Boolean> deleteItem(@PathVariable("courseId") Long courseId,
                                            @PathVariable("itemId") Long itemId,
                                            @RequestParam("version") int version,
                                            HttpServletRequest request, HttpServletResponse response) {
        return CommonResult.success(plans.deleteItem(context(courseId, request, response), itemId, version));
    }

    @PutMapping("/share")
    public CommonResult<IStudyPlanService.ShareVO> updateShare(@PathVariable("courseId") Long courseId,
                                                               @Valid @RequestBody IStudyPlanService.ShareBO body,
                                                               HttpServletRequest request, HttpServletResponse response) {
        return CommonResult.success(plans.updateShare(context(courseId, request, response), body));
    }

    @PostMapping("/generations")
    @PreAuthorize(AI)
    public CommonResult<IStudyPlanService.PlanDraftVO> generate(@PathVariable("courseId") Long courseId,
                                                                @Valid @RequestBody IStudyPlanAgentService.GenerateBO body,
                                                                HttpServletRequest request, HttpServletResponse response) {
        return CommonResult.success(agent.generate(context(courseId, request, response), body));
    }

    @PostMapping("/adjustments")
    @PreAuthorize(AI)
    public CommonResult<IStudyPlanService.PlanDraftVO> adjust(@PathVariable("courseId") Long courseId,
                                                              @Valid @RequestBody IStudyPlanAgentService.AdjustBO body,
                                                              HttpServletRequest request, HttpServletResponse response) {
        return CommonResult.success(agent.adjust(context(courseId, request, response), body));
    }

    @PostMapping("/drafts/{draftId}/confirm")
    @PreAuthorize(AI)
    public CommonResult<IStudyPlanAgentService.PlanDecisionVO> confirm(@PathVariable("courseId") Long courseId,
                                                                       @PathVariable("draftId") Long draftId,
                                                                       @Valid @RequestBody IStudyPlanService.PlanInput body,
                                                                       HttpServletRequest request, HttpServletResponse response) {
        return CommonResult.success(agent.confirm(context(courseId, request, response), draftId, body));
    }

    @PostMapping("/drafts/{draftId}/reject")
    @PreAuthorize(AI)
    public CommonResult<IStudyPlanAgentService.PlanDecisionVO> reject(@PathVariable("courseId") Long courseId,
                                                                      @PathVariable("draftId") Long draftId,
                                                                      HttpServletRequest request, HttpServletResponse response) {
        return CommonResult.success(agent.reject(context(courseId, request, response), draftId));
    }

    @PostMapping("/drafts/{draftId}/regenerate")
    @PreAuthorize(AI)
    public CommonResult<IStudyPlanService.PlanDraftVO> regenerate(@PathVariable("courseId") Long courseId,
                                                                  @PathVariable("draftId") Long draftId,
                                                                  HttpServletRequest request, HttpServletResponse response) {
        return CommonResult.success(agent.regenerate(context(courseId, request, response), draftId));
    }
}
