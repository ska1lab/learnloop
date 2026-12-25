package cn.learnloop.system.course.service.team;

import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.team.bo.HandoverLookupBO;
import cn.learnloop.system.course.domain.team.bo.HandoverPageQueryBO;
import cn.learnloop.system.course.domain.team.bo.HandoverTransferBO;
import cn.learnloop.system.course.domain.team.vo.CourseHandoverResultVO;
import cn.learnloop.system.course.domain.team.vo.HandoverTargetLookupVO;
import cn.learnloop.system.course.domain.team.vo.PendingHandoverCourseVO;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;

/**
 * 独立管理员课程负责人异常交接服务（#72）。
 * <p>严格限定独立管理员使用，绝不授予任何教学数据访问权。</p>
 */
public interface ICourseHandoverService {

    PageResult<PendingHandoverCourseVO> pagePendingHandovers(LoginUser actor,
                                                             HandoverPageQueryBO query,
                                                             HttpRequestMeta meta,
                                                             String requestPath);

    HandoverTargetLookupVO lookupHandoverTarget(LoginUser actor,
                                                Long courseId,
                                                HandoverLookupBO bo,
                                                HttpRequestMeta meta,
                                                String requestPath);

    CourseHandoverResultVO executeHandover(LoginUser actor,
                                           Long courseId,
                                           HandoverTransferBO bo,
                                           HttpRequestMeta meta,
                                           String requestPath);
}
