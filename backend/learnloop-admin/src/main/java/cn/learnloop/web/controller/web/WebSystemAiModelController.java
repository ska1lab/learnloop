package cn.learnloop.web.controller.web;

import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.system.ai.domain.bo.ActivateAiModelVersionBO;
import cn.learnloop.system.ai.domain.bo.CreateAiModelConfigBO;
import cn.learnloop.system.ai.domain.bo.CreateAiModelConfigVersionBO;
import cn.learnloop.system.ai.domain.bo.DisableAiModelConfigBO;
import cn.learnloop.system.ai.domain.bo.EmergencyDisableBO;
import cn.learnloop.system.ai.domain.bo.EmergencyRestoreBO;
import cn.learnloop.system.ai.domain.bo.TestAiModelVersionBO;
import cn.learnloop.system.ai.domain.bo.UpdateAiModelConfigMetaBO;
import cn.learnloop.system.ai.domain.vo.AiModelConfigDetailVO;
import cn.learnloop.system.ai.domain.vo.AiModelConfigListVO;
import cn.learnloop.system.ai.domain.vo.AiModelTestResultVO;
import cn.learnloop.system.ai.domain.vo.AiModelVersionVO;
import cn.learnloop.system.ai.service.IAiModelAdminService;
import cn.learnloop.web.controller.common.AuthControllerSupport;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Web 端动态 AI 模型配置管理接口（/api/web/system/ai-models，仅限独立管理员访问）。
 */
@RestController
@RequestMapping("/api/web/system/ai-models")
@RequiredArgsConstructor
public class WebSystemAiModelController {

    private final IAiModelAdminService aiModelAdminService;

    @GetMapping
    @PreAuthorize("@ss.hasPermission('system:ai-model:list')")
    public CommonResult<AiModelConfigListVO> listConfigs(
            @RequestParam(value = "modelType", required = false) String modelType,
            HttpServletRequest request,
            HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(aiModelAdminService.listConfigs(
                actor, modelType, AuthControllerSupport.extractMeta(request), request.getRequestURI()));
    }

    @PostMapping
    @PreAuthorize("@ss.hasPermission('system:ai-model:create')")
    public CommonResult<AiModelConfigDetailVO> createConfig(
            @RequestBody CreateAiModelConfigBO bo,
            HttpServletRequest request,
            HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(aiModelAdminService.createConfig(
                actor, bo, AuthControllerSupport.extractMeta(request), request.getRequestURI()));
    }

    @GetMapping("/{id}")
    @PreAuthorize("@ss.hasPermission('system:ai-model:query')")
    public CommonResult<AiModelConfigDetailVO> getConfigDetail(
            @PathVariable("id") Long id,
            HttpServletRequest request,
            HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(aiModelAdminService.getConfigDetail(
                actor, id, AuthControllerSupport.extractMeta(request), request.getRequestURI()));
    }

    @GetMapping("/{id}/versions")
    @PreAuthorize("@ss.hasPermission('system:ai-model:query')")
    public CommonResult<List<AiModelVersionVO>> listVersions(
            @PathVariable("id") Long id,
            HttpServletRequest request,
            HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(aiModelAdminService.listVersions(
                actor, id, AuthControllerSupport.extractMeta(request), request.getRequestURI()));
    }

    @PatchMapping("/{id}")
    @PreAuthorize("@ss.hasPermission('system:ai-model:update')")
    public CommonResult<AiModelConfigDetailVO> updateMeta(
            @PathVariable("id") Long id,
            @RequestBody UpdateAiModelConfigMetaBO bo,
            HttpServletRequest request,
            HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(aiModelAdminService.updateMeta(
                actor, id, bo, AuthControllerSupport.extractMeta(request), request.getRequestURI()));
    }

    @PostMapping("/{id}/versions")
    @PreAuthorize("@ss.hasPermission('system:ai-model:update')")
    public CommonResult<AiModelConfigDetailVO> createVersion(
            @PathVariable("id") Long id,
            @RequestBody CreateAiModelConfigVersionBO bo,
            HttpServletRequest request,
            HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(aiModelAdminService.createVersion(
                actor, id, bo, AuthControllerSupport.extractMeta(request), request.getRequestURI()));
    }

    @PostMapping("/{id}/versions/{versionNo}/test")
    @PreAuthorize("@ss.hasPermission('system:ai-model:test')")
    public CommonResult<AiModelTestResultVO> testVersion(
            @PathVariable("id") Long id,
            @PathVariable("versionNo") Integer versionNo,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody(required = false) TestAiModelVersionBO bo,
            HttpServletRequest request,
            HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(aiModelAdminService.testVersion(
                actor, id, versionNo, bo, idempotencyKey,
                AuthControllerSupport.extractMeta(request), request.getRequestURI()));
    }

    @PostMapping("/{id}/versions/{versionNo}/activate")
    @PreAuthorize("@ss.hasPermission('system:ai-model:activate')")
    public CommonResult<AiModelConfigDetailVO> activateVersion(
            @PathVariable("id") Long id,
            @PathVariable("versionNo") Integer versionNo,
            @RequestBody ActivateAiModelVersionBO bo,
            HttpServletRequest request,
            HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(aiModelAdminService.activateVersion(
                actor, id, versionNo, bo, AuthControllerSupport.extractMeta(request), request.getRequestURI()));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("@ss.hasPermission('system:ai-model:delete')")
    public CommonResult<Void> deleteConfig(
            @PathVariable("id") Long id,
            @RequestParam(value = "expectedConfigVersion", required = false) Integer expectedConfigVersion,
            HttpServletRequest request,
            HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        aiModelAdminService.deleteConfig(
                actor, id, expectedConfigVersion, AuthControllerSupport.extractMeta(request), request.getRequestURI());
        return CommonResult.success(null);
    }

    @PostMapping("/{id}/disable")
    @PreAuthorize("@ss.hasPermission('system:ai-model:disable')")
    public CommonResult<AiModelConfigDetailVO> disableConfig(
            @PathVariable("id") Long id,
            @RequestBody DisableAiModelConfigBO bo,
            HttpServletRequest request,
            HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(aiModelAdminService.disableConfig(
                actor, id, bo, AuthControllerSupport.extractMeta(request), request.getRequestURI()));
    }

    @PostMapping("/emergency-disable")
    @PreAuthorize("@ss.hasPermission('system:ai-model:emergency-disable')")
    public CommonResult<AiModelConfigListVO> emergencyDisable(
            @RequestBody(required = false) EmergencyDisableBO bo,
            HttpServletRequest request,
            HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(aiModelAdminService.emergencyDisable(
                actor, bo, AuthControllerSupport.extractMeta(request), request.getRequestURI()));
    }

    @PostMapping("/emergency-restore")
    @PreAuthorize("@ss.hasPermission('system:ai-model:emergency-restore')")
    public CommonResult<AiModelConfigListVO> emergencyRestore(
            @RequestBody EmergencyRestoreBO bo,
            HttpServletRequest request,
            HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(aiModelAdminService.emergencyRestore(
                actor, bo, AuthControllerSupport.extractMeta(request), request.getRequestURI()));
    }
}
