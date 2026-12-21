package cn.learnloop.module.infra.service.audit;

import cn.learnloop.framework.common.pojo.PageParam;
import cn.learnloop.framework.common.pojo.PageResult;
import cn.learnloop.module.infra.dal.dataobject.InfraAuditLogDO;

public interface AuditLogService {

    void record(Long userId, String username, String action, String resource,
                Long courseId, String result, String detail, String ip, String userAgent);

    PageResult<InfraAuditLogDO> page(PageParam pageParam, String result, String action);
}
