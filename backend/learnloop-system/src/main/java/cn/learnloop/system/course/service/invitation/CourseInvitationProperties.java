package cn.learnloop.system.course.service.invitation;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * 课程邀请码与限流集中配置（prefix: {@code learnloop.course.invitation}）。
 */
@Data
@ConfigurationProperties(prefix = "learnloop.course.invitation")
public class CourseInvitationProperties {

    /**
     * 用于计算 HMAC-SHA256 校验值的服务端密钥（生产环境由 ProductionEnvironmentGuard 强校验）。
     */
    @lombok.ToString.Exclude
    private String verifierSecret = "";

    /**
     * 默认有效期（秒），默认 7 天。
     */
    private long defaultValidSeconds = 604_800L;

    /**
     * 允许的有效期白名单（秒）：24 小时、7 天、30 天。
     */
    private List<Long> allowedValidSeconds = new ArrayList<>(List.of(86_400L, 604_800L, 2_592_000L));

    /**
     * 预览与加入共享：每账号窗口内最大失败次数。
     */
    private int accountMaxFailures = 10;

    /**
     * 预览与加入共享：每账号统计窗口。
     */
    private Duration accountWindow = Duration.ofMinutes(10);

    /**
     * 预览与加入共享：每 IP 窗口内最大失败次数。
     */
    private int ipMaxFailures = 60;

    /**
     * 预览与加入共享：每 IP 统计窗口。
     */
    private Duration ipWindow = Duration.ofMinutes(10);
}
