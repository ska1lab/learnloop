package cn.learnloop.system.ai.service;

import cn.learnloop.framework.security.LoginUser;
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
import cn.learnloop.system.system.service.auth.HttpRequestMeta;

import java.util.List;

/**
 * 动态模型配置管理服务（独立管理员专用）。
 */
public interface IAiModelAdminService {

    AiModelConfigListVO listConfigs(LoginUser actor, String modelType, HttpRequestMeta meta, String requestPath);

    AiModelConfigDetailVO getConfigDetail(LoginUser actor, Long id, HttpRequestMeta meta, String requestPath);

    List<AiModelVersionVO> listVersions(LoginUser actor, Long id, HttpRequestMeta meta, String requestPath);

    AiModelConfigDetailVO createConfig(LoginUser actor, CreateAiModelConfigBO bo,
                                       HttpRequestMeta meta, String requestPath);

    AiModelConfigDetailVO updateMeta(LoginUser actor, Long id, UpdateAiModelConfigMetaBO bo,
                                     HttpRequestMeta meta, String requestPath);

    AiModelConfigDetailVO createVersion(LoginUser actor, Long id, CreateAiModelConfigVersionBO bo,
                                        HttpRequestMeta meta, String requestPath);

    AiModelTestResultVO testVersion(LoginUser actor, Long id, Integer versionNo, TestAiModelVersionBO bo,
                                    String idempotencyKey, HttpRequestMeta meta, String requestPath);

    AiModelConfigDetailVO activateVersion(LoginUser actor, Long id, Integer versionNo,
                                          ActivateAiModelVersionBO bo, HttpRequestMeta meta, String requestPath);

    void deleteConfig(LoginUser actor, Long id, Integer expectedConfigVersion,
                      HttpRequestMeta meta, String requestPath);

    AiModelConfigDetailVO disableConfig(LoginUser actor, Long id, DisableAiModelConfigBO bo,
                                        HttpRequestMeta meta, String requestPath);

    AiModelConfigListVO emergencyDisable(LoginUser actor, EmergencyDisableBO bo,
                                         HttpRequestMeta meta, String requestPath);

    AiModelConfigListVO emergencyRestore(LoginUser actor, EmergencyRestoreBO bo,
                                         HttpRequestMeta meta, String requestPath);
}
