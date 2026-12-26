package cn.learnloop.system.course.service.task;

/**
 * 学生端任务进度状态（服务端按当前截止时间与服务器时钟派生，客户端不自行判断逾期）。
 */
public enum StudentTaskProgressState {
    NOT_STARTED,
    PENDING,
    OVERDUE,
    COMPLETED,
    OVERDUE_COMPLETED,
    INCOMPLETE
}
