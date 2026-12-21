package cn.learnloop.module.ai.config;

import cn.learnloop.module.ai.controller.AgentController;
import cn.learnloop.module.ai.controller.RagController;
import cn.learnloop.module.ai.dal.mapper.AiAgentDraftMapper;
import cn.learnloop.module.ai.dal.mapper.AiAgentRunLogMapper;
import cn.learnloop.module.ai.dal.mapper.AiMaterialChunkMapper;
import cn.learnloop.module.ai.dal.mapper.AiRagQaLogMapper;
import cn.learnloop.module.ai.service.agent.AgentWorkflowService;
import cn.learnloop.module.ai.service.rag.*;
import cn.learnloop.module.course.dal.mapper.CourseMaterialMapper;
import cn.learnloop.module.course.service.member.CourseMembershipService;
import cn.learnloop.module.infra.service.audit.AuditLogService;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

@AutoConfiguration
@EnableConfigurationProperties(RagProperties.class)
@MapperScan("cn.learnloop.module.ai.dal.mapper")
@Import({
        RagController.class,
        AgentController.class
})
public class LearnLoopAiAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public EmbeddingProvider embeddingProvider(RagProperties properties) {
        return new DeterministicHashEmbeddingProvider(properties.getEmbeddingDim());
    }

    @Bean
    @ConditionalOnMissingBean
    public LlmClient llmClient() {
        return new ExtractiveFallbackLlmClient();
    }

    @Bean
    @ConditionalOnMissingBean
    public RagIndexService ragIndexService(CourseMembershipService membershipService,
                                           CourseMaterialMapper materialMapper,
                                           AiMaterialChunkMapper chunkMapper,
                                           EmbeddingProvider embeddingProvider,
                                           RagProperties properties) {
        return new RagIndexService(membershipService, materialMapper, chunkMapper, embeddingProvider, properties);
    }

    @Bean
    @ConditionalOnMissingBean
    public RagQaService ragQaService(CourseMembershipService membershipService,
                                     AiMaterialChunkMapper chunkMapper,
                                     AiRagQaLogMapper qaLogMapper,
                                     EmbeddingProvider embeddingProvider,
                                     LlmClient llmClient,
                                     RagProperties properties) {
        return new RagQaService(membershipService, chunkMapper, qaLogMapper, embeddingProvider, llmClient, properties);
    }

    @Bean
    @ConditionalOnMissingBean
    public AgentWorkflowService agentWorkflowService(CourseMembershipService membershipService,
                                                     RagQaService ragQaService,
                                                     AiAgentDraftMapper draftMapper,
                                                     AiAgentRunLogMapper runLogMapper,
                                                     AuditLogService auditLogService) {
        return new AgentWorkflowService(membershipService, ragQaService, draftMapper, runLogMapper, auditLogService);
    }
}
