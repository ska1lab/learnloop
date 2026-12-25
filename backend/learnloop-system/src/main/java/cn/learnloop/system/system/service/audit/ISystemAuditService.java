package cn.learnloop.system.system.service.audit;

import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.system.domain.bo.AuditLogPageQueryBO;
import cn.learnloop.system.system.domain.vo.AuditLogDetailVO;
import cn.learnloop.system.system.domain.vo.AuditLogSummaryVO;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;

/**
 * 安全审计只读查询服务（严格执行 RBAC + 管理范围三维隔离 + 读取端二次脱敏）。
 */
public interface ISystemAuditService {

    /**
     * 按管理范围先过滤后统计并分页查询安全审计摘要。
     */
    PageResult<AuditLogSummaryVO> pageAuditLogs(LoginUser actor,
                                                AuditLogPageQueryBO query,
                                                HttpRequestMeta meta,
                                                String requestPath);

    /**
     * 按管理范围查询单条安全审计详情（兼管教师对越权或不存在 ID 统一返 403 防探测）。
     */
    AuditLogDetailVO getAuditLogDetail(LoginUser actor,
                                       Long id,
                                       HttpRequestMeta meta,
                                       String requestPath);
}
