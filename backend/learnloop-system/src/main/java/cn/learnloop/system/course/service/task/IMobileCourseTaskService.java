package cn.learnloop.system.course.service.task;

import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.task.MobileTaskCompletionBO;
import cn.learnloop.system.course.domain.task.MobileTaskDetailVO;
import cn.learnloop.system.course.domain.task.MobileTaskListVO;
import cn.learnloop.system.course.domain.task.MobileTaskProgressEventListVO;
import cn.learnloop.system.course.domain.task.MobileTaskProgressVO;
import cn.learnloop.system.course.domain.task.MobileTaskSubmissionBO;
import cn.learnloop.system.course.domain.task.MobileTaskSubmissionResultVO;
import cn.learnloop.system.course.domain.task.MobileTaskTodoVO;
import cn.learnloop.system.course.domain.task.MobileTaskViewVO;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;

/**
 * Mobile H5 学生端个人任务执行、进度与待办服务（Issue #78）。
 */
public interface IMobileCourseTaskService {

    MobileTaskTodoVO getTodo(LoginUser actor, HttpRequestMeta meta, String requestPath);

    MobileTaskListVO listCourseTasks(LoginUser actor,
                                     Long courseId,
                                     String scope,
                                     String completion,
                                     String due,
                                     HttpRequestMeta meta,
                                     String requestPath);

    MobileTaskDetailVO getTaskDetail(LoginUser actor,
                                     Long courseId,
                                     Long taskId,
                                     HttpRequestMeta meta,
                                     String requestPath);

    MobileTaskViewVO reportView(LoginUser actor,
                                Long courseId,
                                Long taskId,
                                HttpRequestMeta meta,
                                String requestPath);

    MobileTaskProgressVO updateCompletion(LoginUser actor,
                                          Long courseId,
                                          Long taskId,
                                          MobileTaskCompletionBO bo,
                                          HttpRequestMeta meta,
                                          String requestPath);

    MobileTaskSubmissionResultVO submitTask(LoginUser actor,
                                            Long courseId,
                                            Long taskId,
                                            MobileTaskSubmissionBO bo,
                                            HttpRequestMeta meta,
                                            String requestPath);

    MobileTaskProgressEventListVO listProgressEvents(LoginUser actor,
                                                     Long courseId,
                                                     Long taskId,
                                                     HttpRequestMeta meta,
                                                     String requestPath);
}
