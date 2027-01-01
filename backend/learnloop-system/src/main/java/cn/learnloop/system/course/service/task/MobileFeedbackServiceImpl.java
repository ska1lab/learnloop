package cn.learnloop.system.course.service.task;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.task.MobileRecentFeedbackListVO;
import cn.learnloop.system.course.domain.task.MobileRecentFeedbackVO;
import cn.learnloop.system.course.mapper.CourseTaskEvaluationMapper;
import cn.learnloop.system.course.service.access.CourseAccessService;
import cn.learnloop.system.system.domain.entity.SysUser;
import cn.learnloop.system.system.domain.enums.ClientType;
import cn.learnloop.system.system.domain.enums.UserStatus;
import cn.learnloop.system.system.domain.enums.UserType;
import cn.learnloop.system.system.mapper.SysUserMapper;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;

/**
 * Mobile H5 学生首页近期反馈服务实现（M5.5 5C）。
 * <p>仅以当前登录学生会话作用域查询本人已发布评价，不接收 studentId 参数；已退课/移除成员关系后不可见。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MobileFeedbackServiceImpl implements IMobileFeedbackService {

    private final CourseTaskEvaluationMapper evaluationMapper;
    private final CourseAccessService courseAccessService;
    private final SysUserMapper sysUserMapper;

    @Override
    public MobileRecentFeedbackListVO getRecentFeedback(LoginUser actor, HttpRequestMeta meta, String requestPath) {
        requireEnabledStudent(actor, "VIEW_RECENT_FEEDBACK", meta, requestPath);
        try {
            List<MobileRecentFeedbackVO> rows = evaluationMapper.selectRecentFeedbackByStudent(actor.getUserId());
            MobileRecentFeedbackListVO vo = new MobileRecentFeedbackListVO();
            vo.setItems(rows == null ? List.of() : rows);
            return vo;
        } catch (DataAccessException ex) {
            log.error("[mobile-feedback][db error loading recent feedback err={}]", ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    private void requireEnabledStudent(LoginUser actor, String action, HttpRequestMeta meta, String requestPath) {
        if (actor == null || actor.getUserId() == null) {
            courseAccessService.recordAccessDenied(actor, null, null, action,
                    CourseAccessService.REASON_USER_NOT_ELIGIBLE, meta, requestPath, null);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
        SysUser user;
        try {
            user = sysUserMapper.selectById(actor.getUserId());
        } catch (DataAccessException ex) {
            log.error("[mobile-feedback][db error checking user err={}]", ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
        boolean eligible = user != null
                && !Boolean.TRUE.equals(user.getDeleted())
                && UserStatus.ENABLED.getCode().equals(user.getStatus())
                && Objects.equals(actor.getUserType(), user.getUserType())
                && UserType.STUDENT.getCode().equals(user.getUserType())
                && ClientType.MOBILE.getCode().equals(actor.getClientType());
        if (!eligible) {
            courseAccessService.recordAccessDenied(actor, null, null, action,
                    CourseAccessService.REASON_USER_NOT_ELIGIBLE, meta, requestPath, null);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
    }
}
