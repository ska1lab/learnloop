package cn.learnloop.module.ai.controller;

import cn.learnloop.framework.common.exception.ServiceException;
import cn.learnloop.framework.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.common.pojo.CommonResult;
import cn.learnloop.framework.security.core.LoginUser;
import cn.learnloop.framework.security.core.SecurityFrameworkUtils;
import cn.learnloop.module.ai.service.rag.RagIndexService;
import cn.learnloop.module.ai.service.rag.RagQaService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@Tag(name = "课程级 RAG 知识库")
@RestController
@RequestMapping("/api/ai/courses/{courseId}/rag")
public class RagController {

    private final RagIndexService ragIndexService;
    private final RagQaService ragQaService;

    public RagController(RagIndexService ragIndexService, RagQaService ragQaService) {
        this.ragIndexService = ragIndexService;
        this.ragQaService = ragQaService;
    }

    @Operation(summary = "构建/重建课程资料向量索引（教师）")
    @PostMapping("/index")
    @PreAuthorize("@ss.hasPermission('ai:rag:index')")
    public CommonResult<Integer> indexMaterial(@PathVariable("courseId") Long courseId,
                                               @Valid @RequestBody IndexReqVO req) {
        return CommonResult.success(ragIndexService.indexMaterial(courseId, req.getMaterialId(), currentUserId()));
    }

    @Operation(summary = "课程资料 RAG 问答（附引用与拒答判定）")
    @PostMapping("/ask")
    @PreAuthorize("@ss.hasPermission('ai:rag:ask')")
    public CommonResult<RagQaService.RagAnswerResp> ask(@PathVariable("courseId") Long courseId,
                                                        @Valid @RequestBody AskReqVO req) {
        return CommonResult.success(ragQaService.ask(courseId, currentUserId(), req.getQuestion()));
    }

    private Long currentUserId() {
        return SecurityFrameworkUtils.getLoginUser()
                .map(LoginUser::getUserId)
                .orElseThrow(() -> new ServiceException(GlobalErrorCodeConstants.UNAUTHORIZED));
    }

    @Data
    public static class IndexReqVO {
        @NotNull(message = "资料 ID 不能为空")
        private Long materialId;
    }

    @Data
    public static class AskReqVO {
        @NotBlank(message = "提问内容不能为空")
        private String question;
    }
}
