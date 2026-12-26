package cn.learnloop.system.system.service.user;

import java.time.LocalDateTime;

/**
 * 学生平台账号从 DISABLED 恢复为 ENABLED 时的同事务扩展点（对齐 {@code CourseArchiveHook} 模式）。
 * <p>调用方已持有目标 {@code sys_user} 行锁；实现方须按升序锁定目标 {@code course} 行再复核 {@code course_member}，
 * 绝不得逆序加锁以免与课程写操作产生死锁。</p>
 */
public interface StudentAccountEnabledHook {

    void onStudentEnabledInTx(Long studentId, LocalDateTime enabledAtUtc);
}
