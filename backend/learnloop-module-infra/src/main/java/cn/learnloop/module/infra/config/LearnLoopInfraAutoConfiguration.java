package cn.learnloop.module.infra.config;

import cn.learnloop.module.infra.controller.InfraAiModelConfigController;
import cn.learnloop.module.infra.controller.InfraAuditLogController;
import cn.learnloop.module.infra.controller.InfraFileController;
import cn.learnloop.module.infra.dal.mapper.InfraAiModelConfigMapper;
import cn.learnloop.module.infra.dal.mapper.InfraAuditLogMapper;
import cn.learnloop.module.infra.dal.mapper.InfraFileMapper;
import cn.learnloop.module.infra.service.audit.AuditLogService;
import cn.learnloop.module.infra.service.audit.AuditLogServiceImpl;
import cn.learnloop.module.infra.service.file.FileStorageClient;
import cn.learnloop.module.infra.service.file.FileStorageProperties;
import cn.learnloop.module.infra.service.file.InfraFileService;
import cn.learnloop.module.infra.service.file.InfraFileServiceImpl;
import cn.learnloop.module.infra.service.file.LocalFileStorageClient;
import cn.learnloop.module.infra.service.model.AiModelConfigService;
import cn.learnloop.module.infra.service.model.ApiKeyProtector;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

/**
 * infra 模块自动装配：文件存储、审计日志与 AI 模型配置。
 */
@AutoConfiguration
@EnableConfigurationProperties(FileStorageProperties.class)
@MapperScan("cn.learnloop.module.infra.dal.mapper")
@Import({
        InfraFileController.class,
        InfraAuditLogController.class,
        InfraAiModelConfigController.class
})
public class LearnLoopInfraAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public FileStorageClient fileStorageClient(FileStorageProperties properties) {
        return new LocalFileStorageClient(properties);
    }

    @Bean
    @ConditionalOnMissingBean
    public InfraFileService infraFileService(InfraFileMapper fileMapper,
                                             FileStorageClient storageClient,
                                             FileStorageProperties properties) {
        return new InfraFileServiceImpl(fileMapper, storageClient, properties);
    }

    @Bean
    @ConditionalOnMissingBean
    public AuditLogService auditLogService(InfraAuditLogMapper auditLogMapper) {
        return new AuditLogServiceImpl(auditLogMapper);
    }

    @Bean
    @ConditionalOnMissingBean
    public ApiKeyProtector apiKeyProtector(@Value("${LEARNLOOP_CRYPTO_KEY:}") String cryptoKey) {
        return new ApiKeyProtector(cryptoKey);
    }

    @Bean
    @ConditionalOnMissingBean
    public AiModelConfigService aiModelConfigService(InfraAiModelConfigMapper modelConfigMapper,
                                                     ApiKeyProtector apiKeyProtector) {
        return new AiModelConfigService(modelConfigMapper, apiKeyProtector);
    }
}
