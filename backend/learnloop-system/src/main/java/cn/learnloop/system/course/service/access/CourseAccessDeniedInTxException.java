package cn.learnloop.system.course.service.access;

import lombok.Getter;

/**
 * 事务内课程鉴权拒绝异常。
 * <p>用于先回滚并释放当前数据库连接，再在事务外调用 {@code recordIndependent} 记录 {@code COURSE_ACCESS_DENIED}，
 * 避免在小连接池下触发 {@code REQUIRES_NEW} 嵌套死锁。</p>
 */
@Getter
public class CourseAccessDeniedInTxException extends RuntimeException {

    private final Long actorUserId;
    private final Long sessionId;
    private final String clientType;
    private final String ipAddress;
    private final Long courseId;
    private final String courseNo;
    private final String action;
    private final String reasonCode;
    private final String requestPath;
    private final String resourceType;

    public CourseAccessDeniedInTxException(Long actorUserId,
                                           Long sessionId,
                                           String clientType,
                                           String ipAddress,
                                           Long courseId,
                                           String courseNo,
                                           String action,
                                           String reasonCode,
                                           String requestPath,
                                           String resourceType) {
        super(reasonCode);
        this.actorUserId = actorUserId;
        this.sessionId = sessionId;
        this.clientType = clientType;
        this.ipAddress = ipAddress;
        this.courseId = courseId;
        this.courseNo = courseNo;
        this.action = action;
        this.reasonCode = reasonCode;
        this.requestPath = requestPath;
        this.resourceType = resourceType;
    }
}
