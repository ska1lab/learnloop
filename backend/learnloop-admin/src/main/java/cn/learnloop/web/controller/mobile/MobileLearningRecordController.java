package cn.learnloop.web.controller.mobile;

import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.system.agent.record.*;
import cn.learnloop.web.controller.common.AuthControllerSupport;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/mobile/courses/{courseId}/learning-records")
@PreAuthorize("@ss.hasPermission('course:record:manage')")
public class MobileLearningRecordController {
    private final ILearningRecordService records;
    private final IRecordAgentService agent;
    private static final String AI = "@ss.hasPermission('course:record:manage') and @ss.hasPermission('course:agent:record:generate')";
    private final HttpServletRequest request;
    private final HttpServletResponse response;

    private RecordRequest context(Long courseId) {
        AuthControllerSupport.setNoStoreHeaders(response);
        return new RecordRequest(SecurityFrameworkUtils.getLoginUser().orElse(null), courseId,
                AuthControllerSupport.extractMeta(request), request.getRequestURI());
    }

    @GetMapping
    public CommonResult<ILearningRecordService.ListVO> list(
            @PathVariable("courseId") Long courseId,
            @RequestParam(value = "pointId", required = false) String pointId) {
        return CommonResult.success(records.list(context(courseId), pointId));
    }

    @GetMapping("/{id}")
    public CommonResult<LearningRecordVO> get(@PathVariable("courseId") Long courseId, @PathVariable("id") Long id) {
        return CommonResult.success(records.get(context(courseId), id));
    }

    @PostMapping
    public CommonResult<LearningRecordVO> create(@PathVariable("courseId") Long courseId, @Valid @RequestBody LearningRecordBO body) {
        return CommonResult.success(records.save(context(courseId), null, body));
    }

    @PutMapping("/{id}")
    public CommonResult<LearningRecordVO> edit(@PathVariable("courseId") Long courseId, @PathVariable("id") Long id,
                                               @Valid @RequestBody LearningRecordBO body) {
        return CommonResult.success(records.save(context(courseId), id, body));
    }

    @PostMapping("/{id}/generate")
    @PreAuthorize(AI)
    public CommonResult<IRecordAgentService.DraftVO> generate(@PathVariable("courseId") Long courseId, @PathVariable("id") Long id,
                                                              @Valid @RequestBody IRecordAgentService.GenerateBO body) {
        return CommonResult.success(agent.generate(context(courseId), id, body));
    }

    @PostMapping("/drafts/{id}/confirm")
    @PreAuthorize(AI)
    public CommonResult<String> confirm(@PathVariable("courseId") Long courseId, @PathVariable("id") Long id,
                                        @Valid @RequestBody IRecordAgentService.ConfirmBO body) {
        return CommonResult.success(agent.confirm(context(courseId), id, body));
    }

    @PostMapping("/drafts/{id}/reject")
    @PreAuthorize(AI)
    public CommonResult<String> reject(@PathVariable("courseId") Long courseId, @PathVariable("id") Long id) {
        return CommonResult.success(agent.reject(context(courseId), id));
    }

    @DeleteMapping("/{id}")
    public CommonResult<Boolean> delete(@PathVariable("courseId") Long courseId, @PathVariable("id") Long id,
                                        @RequestParam("version") int version) {
        return CommonResult.success(records.delete(context(courseId), id, version));
    }
}
