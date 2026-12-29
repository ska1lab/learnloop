package cn.learnloop.system.course.service.task;

import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.task.CourseTaskDetailVO;
import cn.learnloop.system.course.domain.task.CourseTaskListItemVO;
import cn.learnloop.system.course.domain.task.CourseTaskPageQueryBO;
import cn.learnloop.system.course.domain.task.CourseTaskProgressQueryBO;
import cn.learnloop.system.course.domain.task.CourseTaskProgressVO;
import cn.learnloop.system.course.domain.task.CourseTaskPublishPreviewVO;
import cn.learnloop.system.course.domain.task.CreateCourseTaskBO;
import cn.learnloop.system.course.domain.task.PublishCourseTaskBO;
import cn.learnloop.system.course.domain.task.UpdateCourseTaskBO;
import cn.learnloop.system.course.domain.task.WithdrawCourseTaskBO;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;

/**
 * 课程教学任务管理服务（M2.3 T07）。
 */
public interface ICourseTaskService {

    PageResult<CourseTaskListItemVO> pageTasks(LoginUser actor,
                                               Long courseId,
                                               CourseTaskPageQueryBO query,
                                               HttpRequestMeta meta,
                                               String requestPath);

    CourseTaskDetailVO getTaskDetail(LoginUser actor,
                                     Long courseId,
                                     Long taskId,
                                     HttpRequestMeta meta,
                                     String requestPath);

    CourseTaskDetailVO createDraft(LoginUser actor,
                                   Long courseId,
                                   CreateCourseTaskBO bo,
                                   String idempotencyKey,
                                   HttpRequestMeta meta,
                                   String requestPath);

    CourseTaskDetailVO createAgentDraft(LoginUser actor,
                                        Long courseId,
                                        String title,
                                        String instructions,
                                        Long pointId,
                                        String idempotencyKey,
                                        HttpRequestMeta meta,
                                        String requestPath);

    CourseTaskDetailVO updateDraft(LoginUser actor,
                                   Long courseId,
                                   Long taskId,
                                   UpdateCourseTaskBO bo,
                                   HttpRequestMeta meta,
                                   String requestPath);

    void deleteDraft(LoginUser actor,
                     Long courseId,
                     Long taskId,
                     Integer version,
                     HttpRequestMeta meta,
                     String requestPath);

    CourseTaskPublishPreviewVO getPublishPreview(LoginUser actor,
                                                 Long courseId,
                                                 Long taskId,
                                                 HttpRequestMeta meta,
                                                 String requestPath);

    CourseTaskDetailVO publishTask(LoginUser actor,
                                   Long courseId,
                                   Long taskId,
                                   PublishCourseTaskBO bo,
                                   HttpRequestMeta meta,
                                   String requestPath);

    CourseTaskDetailVO withdrawTask(LoginUser actor,
                                    Long courseId,
                                    Long taskId,
                                    WithdrawCourseTaskBO bo,
                                    HttpRequestMeta meta,
                                    String requestPath);

    CourseTaskDetailVO copyTask(LoginUser actor,
                                Long courseId,
                                Long taskId,
                                String idempotencyKey,
                                HttpRequestMeta meta,
                                String requestPath);

    CourseTaskProgressVO getTaskProgress(LoginUser actor,
                                         Long courseId,
                                         Long taskId,
                                         CourseTaskProgressQueryBO query,
                                         HttpRequestMeta meta,
                                         String requestPath);
}
