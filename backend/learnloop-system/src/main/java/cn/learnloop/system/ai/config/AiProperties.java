package cn.learnloop.system.ai.config;

import lombok.Data;
import lombok.ToString;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * 动态模型接入配置（prefix: {@code learnloop.ai}）。
 * <p>默认空白名单、空主密钥：应用可正常启动，非 AI 功能不受影响；模型配置保存与调用会被明确拒绝。</p>
 */
@Data
@ConfigurationProperties(prefix = "learnloop.ai")
public class AiProperties {

    private Security security = new Security();

    private Outbound outbound = new Outbound();

    private Registry registry = new Registry();

    private Retention retention = new Retention();

    @Data
    public static class Security {

        /**
         * 主密钥环，格式 {@code v2:<base64 32B>,v1:<base64 32B>}。禁止记录到日志/异常/审计。
         */
        @ToString.Exclude
        private String masterKeys = "";

        /**
         * 新加密使用的密钥版本（必须存在于密钥环且为合法标识）。
         */
        private String activeKeyVersion = "v1";
    }

    @Data
    public static class Outbound {

        /**
         * 部署方批准的模型服务目标（origin + 可选路径前缀），逐项规范化后匹配。
         */
        private List<String> approvedTargets = new ArrayList<>();

        /**
         * 是否允许获批的本地/内网目标（仅非生产环境，prod 由守卫强制关闭）。
         */
        private boolean allowLocalTargets = false;
    }

    @Data
    public static class Registry {

        /**
         * 旧实例排空等待上限；超时后强制关闭并取消剩余在途调用。
         */
        private Duration drainTimeout = Duration.ofSeconds(30);
    }

    @Data
    public static class Retention {

        private boolean enabled = true;

        private String cron = "0 30 3 * * *";

        private String zone = "UTC";

        private Duration invocationLogRetention = Duration.ofDays(90);

        private Duration indexJobRetention = Duration.ofDays(90);

        private int batchSize = 100;

        private int maxBatchesPerRun = 20;
    }
}
