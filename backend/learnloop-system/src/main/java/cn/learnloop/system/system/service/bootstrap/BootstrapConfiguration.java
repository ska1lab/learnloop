package cn.learnloop.system.system.service.bootstrap;

import cn.learnloop.system.course.service.bootstrap.CourseDemoDataBootstrapService;
import cn.learnloop.system.course.service.bootstrap.CourseDemoTeachingDataBootstrapService;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;

/**
 * 账号与演示数据初始化装配。
 * <p>生产环境绝不加载演示数据 Runner。</p>
 */
@Configuration
@EnableConfigurationProperties({AdminBootstrapProperties.class, DemoDataProperties.class})
public class BootstrapConfiguration {

    @Bean
    @Order(10)
    public ApplicationRunner adminBootstrapRunner(AdminBootstrapService adminBootstrapService) {
        return args -> adminBootstrapService.initializeIfAbsent();
    }

    @Bean
    @Order(20)
    @Profile({"(dev | test) & !prod"})
    @ConditionalOnProperty(prefix = "learnloop.demo", name = "enabled", havingValue = "true")
    public ApplicationRunner demoDataBootstrapRunner(DemoDataBootstrapService demoDataBootstrapService) {
        return args -> demoDataBootstrapService.seedDemoUsers();
    }

    @Bean
    @Order(25)
    @Profile({"(dev | test) & !prod"})
    @ConditionalOnProperty(prefix = "learnloop.demo", name = "enabled", havingValue = "true")
    public ApplicationRunner courseDemoDataBootstrapRunner(CourseDemoDataBootstrapService courseDemoDataBootstrapService) {
        return args -> courseDemoDataBootstrapService.seedDemoCourses();
    }

    @Bean
    @Order(28)
    @Profile({"(dev | test) & !prod"})
    @ConditionalOnProperty(prefix = "learnloop.demo", name = "enabled", havingValue = "true")
    public ApplicationRunner courseDemoTeachingDataBootstrapRunner(
            CourseDemoTeachingDataBootstrapService courseDemoTeachingDataBootstrapService) {
        return args -> courseDemoTeachingDataBootstrapService.seedDemoTeachingData();
    }
}
