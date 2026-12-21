package cn.learnloop.module.infra.controller;

import cn.learnloop.framework.common.pojo.CommonResult;
import cn.learnloop.framework.security.core.LoginUser;
import cn.learnloop.framework.security.core.SecurityFrameworkUtils;
import cn.learnloop.module.infra.dal.dataobject.InfraAiModelConfigDO;
import cn.learnloop.module.infra.service.audit.AuditLogService;
import cn.learnloop.module.infra.service.model.AiModelConfigService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Data;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "AI 模型配置管理")
@RestController
@RequestMapping("/api/infra/ai-models")
public class InfraAiModelConfigController {

    private final AiModelConfigService modelConfigService;
    private final AuditLogService auditLogService;

    public InfraAiModelConfigController(AiModelConfigService modelConfigService,
                                        AuditLogService auditLogService) {
        this.modelConfigService = modelConfigService;
        this.auditLogService = auditLogService;
    }

    @Operation(summary = "查询 AI 模型配置列表（API Key 已脱敏）")
    @GetMapping
    @PreAuthorize("@ss.hasPermission('infra:ai-model:query')")
    public CommonResult<List<AiModelRespVO>> list() {
        return CommonResult.success(modelConfigService.list().stream().map(InfraAiModelConfigController::toResp).toList());
    }

    @Operation(summary = "新增 AI 模型配置")
    @PostMapping
    @PreAuthorize("@ss.hasPermission('infra:ai-model:manage')")
    public CommonResult<Long> create(@Valid @RequestBody AiModelCreateReqVO reqVO,
                                     HttpServletRequest request) {
        Long id = modelConfigService.create(
                reqVO.getName(), reqVO.getModelType(), reqVO.getProvider(),
                reqVO.getBaseUrl(), reqVO.getModelName(), reqVO.getApiKey(),
                reqVO.getApiKeyEnvVar(), reqVO.getEnabled(), reqVO.getIsDefault(), reqVO.getRemark()
        );
        LoginUser user = SecurityFrameworkUtils.getLoginUser().orElse(null);
        auditLogService.record(user == null ? null : user.getUserId(), "", "AI_MODEL_CREATE",
                "/api/infra/ai-models", null, "SUCCESS",
                "modelId=" + id + " type=" + reqVO.getModelType() + " model=" + reqVO.getModelName(),
                request.getRemoteAddr(), request.getHeader("User-Agent"));
        return CommonResult.success(id);
    }

    @Operation(summary = "删除 AI 模型配置")
    @DeleteMapping("/{id}")
    @PreAuthorize("@ss.hasPermission('infra:ai-model:manage')")
    public CommonResult<Void> delete(@PathVariable("id") Long id, HttpServletRequest request) {
        modelConfigService.delete(id);
        LoginUser user = SecurityFrameworkUtils.getLoginUser().orElse(null);
        auditLogService.record(user == null ? null : user.getUserId(), "", "AI_MODEL_DELETE",
                "/api/infra/ai-models/" + id, null, "SUCCESS", "deleted modelId=" + id,
                request.getRemoteAddr(), request.getHeader("User-Agent"));
        return CommonResult.success();
    }

    private static AiModelRespVO toResp(InfraAiModelConfigDO d) {
        AiModelRespVO vo = new AiModelRespVO();
        vo.setId(d.getId());
        vo.setName(d.getName());
        vo.setModelType(d.getModelType());
        vo.setProvider(d.getProvider());
        vo.setBaseUrl(d.getBaseUrl());
        vo.setModelName(d.getModelName());
        vo.setApiKeyMasked(d.getApiKeyMasked());
        vo.setApiKeyEnvVar(d.getApiKeyEnvVar());
        vo.setEnabled(d.getEnabled());
        vo.setIsDefault(d.getIsDefault());
        vo.setRemark(d.getRemark());
        return vo;
    }

    @Data
    public static class AiModelCreateReqVO {
        @NotBlank(message = "配置名称不能为空")
        private String name;
        @NotBlank(message = "模型类型不能为空")
        @Pattern(regexp = "chat|embedding|rerank", message = "模型类型仅支持 chat / embedding / rerank")
        private String modelType;
        private String provider;
        @NotBlank(message = "Base URL 不能为空")
        private String baseUrl;
        @NotBlank(message = "模型名称不能为空")
        private String modelName;
        /** 可选明文 API Key（写入时加密存储，响应仅返回脱敏值） */
        private String apiKey;
        /** 推荐：环境变量名引用（如 OPENAI_API_KEY） */
        private String apiKeyEnvVar;
        private Boolean enabled;
        private Boolean isDefault;
        private String remark;
    }

    @Data
    public static class AiModelRespVO {
        private Long id;
        private String name;
        private String modelType;
        private String provider;
        private String baseUrl;
        private String modelName;
        private String apiKeyMasked;
        private String apiKeyEnvVar;
        private Boolean enabled;
        private Boolean isDefault;
        private String remark;
    }
}
