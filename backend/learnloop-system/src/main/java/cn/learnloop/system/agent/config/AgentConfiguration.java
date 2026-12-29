package cn.learnloop.system.agent.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * M4 助手运行保护配置装配。
 */
@Configuration
@EnableConfigurationProperties(AgentProperties.class)
public class AgentConfiguration {
}
