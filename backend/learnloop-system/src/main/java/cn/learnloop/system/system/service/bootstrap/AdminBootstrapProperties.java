package cn.learnloop.system.system.service.bootstrap;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 首次部署初始化独立管理员配置（凭据从环境变量读取，禁止提交到仓库）。
 */
@Data
@ConfigurationProperties(prefix = "learnloop.bootstrap.admin")
public class AdminBootstrapProperties {

    private String username = "";

    private String password = "";

    private String realName = "平台管理员";

    private boolean mustChangePassword = false;
}
