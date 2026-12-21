package cn.learnloop.web;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * LearnLoop 后端服务启动入口。
 */
@SpringBootApplication(scanBasePackages = "cn.learnloop")
public class LearnLoopApplication {

    public static void main(String[] args) {
        SpringApplication.run(LearnLoopApplication.class, args);
    }
}
