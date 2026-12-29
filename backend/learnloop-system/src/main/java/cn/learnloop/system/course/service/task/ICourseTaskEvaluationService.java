package cn.learnloop.system.course.service.task;

import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.service.access.CourseAccessContext;
import cn.learnloop.system.course.domain.task.CourseTaskEvaluationCorrectBO;
import cn.learnloop.system.course.domain.task.CourseTaskEvaluationPublishBO;
import cn.learnloop.system.course.domain.task.CourseTaskEvaluationVO;
import cn.learnloop.system.course.domain.task.CourseTaskSubmissionDetailVO;
import cn.learnloop.system.course.domain.task.CourseTaskSubmissionPageVO;
import cn.learnloop.system.course.domain.task.CourseTaskSubmissionQueryBO;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;

/**
 * M4 MVP-02 教师逐份批改与人工评价服务。
 */
public interface ICourseTaskEvaluationService {

    CourseTaskSubmissionPageVO listSubmissions(LoginUser actor,
                                               Long courseId,
                                               Long taskId,
                                               CourseTaskSubmissionQueryBO query,
                                               HttpRequestMeta meta,
                                               String requestPath);

    CourseTaskSubmissionDetailVO getSubmissionDetail(LoginUser actor,
                                                     Long courseId,
                                                     Long taskId,
                                                     Long submissionId,
                                                     HttpRequestMeta meta,
                                                     String requestPath);

    CourseTaskEvaluationVO publishEvaluation(LoginUser actor,
                                             Long courseId,
                                             Long taskId,
                                             Long submissionId,
                                             CourseTaskEvaluationPublishBO bo,
                                             HttpRequestMeta meta,
                                             String requestPath);

    CourseTaskEvaluationVO publishEvaluationInLockedTx(LoginUser actor,
                                                       CourseAccessContext ctx,
                                                       Long courseId,
                                                       Long taskId,
                                                       Long submissionId,
                                                       int score,
                                                       String feedback,
                                                       HttpRequestMeta meta,
                                                       String requestPath);

    CourseTaskEvaluationVO correctEvaluation(LoginUser actor,
                                             Long courseId,
                                             Long taskId,
                                             Long submissionId,
                                             Long evaluationId,
                                             CourseTaskEvaluationCorrectBO bo,
                                             HttpRequestMeta meta,
                                             String requestPath);
}
