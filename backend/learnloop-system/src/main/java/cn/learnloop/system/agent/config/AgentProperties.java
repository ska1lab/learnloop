package cn.learnloop.system.agent.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * M4 助手运行保护配置（prefix: {@code learnloop.agent}）�?
 */
@Data
@ConfigurationProperties(prefix = "learnloop.agent")
public class AgentProperties {

    /** 平台级助手总开关，默认允许；课程自身开关另行检查。 */
    private boolean enabled = true;

    /** 每用户每分钟最多发起次数（固定窗口，默认 6）。 */
    private int perUserPerMinute = 6;

    /** 每用户同时运行数（默认 1）。 */
    private int perUserConcurrency = 1;

    /** 平台同时运行数（默认 4）。 */
    private int globalConcurrency = 4;

    /** 单次运行总超时（默认 60 秒）。 */
    private Duration runTimeout = Duration.ofSeconds(60);

    /** 最多工具调用轮数（默认 3）。 */
    private int maxToolRounds = 3;

    /** 每轮最多工具调用数（默认 2）。 */
    private int maxToolCallsPerRound = 2;

    /** 单次运行总工具调用上限（默认 4）。 */
    private int maxToolCalls = 4;

    /** 初始检索与证据累计上限（默认 8）。 */
    private int maxEvidence = 8;

    private int retrievalTopK = 8;

    /** 草案有效期（默认 24 小时）。 */
    private Duration draftTtl = Duration.ofHours(24);

    /** 输入要求最大字符数（默认 2000）。 */
    private int maxRequirementLength = 2000;
}
