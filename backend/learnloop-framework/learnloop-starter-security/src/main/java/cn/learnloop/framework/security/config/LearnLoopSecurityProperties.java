package cn.learnloop.framework.security.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * 安全配置属性（前缀：learnloop.security）。
 */
@Data
@ConfigurationProperties(prefix = "learnloop.security")
public class LearnLoopSecurityProperties {

    /** 额外允许匿名访问的 URL 模式 */
    private List<String> permitAllUrls = new ArrayList<>();
}
