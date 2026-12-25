package cn.learnloop.system.course.service.invitation;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * 课程邀请码配置装配。
 */
@Configuration
@EnableConfigurationProperties(CourseInvitationProperties.class)
public class CourseInvitationConfiguration {
}
