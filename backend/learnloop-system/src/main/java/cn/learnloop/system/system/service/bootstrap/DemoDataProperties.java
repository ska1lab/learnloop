package cn.learnloop.system.system.service.bootstrap;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 开发与测试环境虚构演示数据配置（生产环境禁止自动加载）。
 */
@Data
@ConfigurationProperties(prefix = "learnloop.demo")
public class DemoDataProperties {

    private boolean enabled = false;

    private String password = "";
}
