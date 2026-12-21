package cn.learnloop.module.infra.service.audit;

import cn.learnloop.framework.common.pojo.PageParam;
import cn.learnloop.framework.common.pojo.PageResult;
import cn.learnloop.module.infra.dal.dataobject.InfraAuditLogDO;
import cn.learnloop.module.infra.dal.mapper.InfraAuditLogMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;

public class AuditLogServiceImpl implements AuditLogService {

    private final InfraAuditLogMapper auditLogMapper;

    public AuditLogServiceImpl(InfraAuditLogMapper auditLogMapper) {
        this.auditLogMapper = auditLogMapper;
    }

    @Override
    public void record(Long userId, String username, String action, String resource,
                       Long courseId, String result, String detail, String ip, String userAgent) {
        InfraAuditLogDO logDO = new InfraAuditLogDO();
        logDO.setUserId(userId);
        logDO.setUsername(username == null ? "" : username);
        logDO.setAction(action);
        logDO.setResource(resource == null ? "" : resource);
        logDO.setCourseId(courseId);
        logDO.setResult(result);
        logDO.setDetail(AuditSensitiveDataMasker.mask(detail));
        logDO.setIp(ip == null ? "" : ip);
        logDO.setUserAgent(userAgent == null ? "" : userAgent);
        logDO.setOccurredAt(LocalDateTime.now());
        auditLogMapper.insert(logDO);
    }

    @Override
    public PageResult<InfraAuditLogDO> page(PageParam pageParam, String result, String action) {
        LambdaQueryWrapper<InfraAuditLogDO> wrapper = Wrappers.<InfraAuditLogDO>lambdaQuery()
                .eq(StringUtils.hasText(result), InfraAuditLogDO::getResult, result)
                .eq(StringUtils.hasText(action), InfraAuditLogDO::getAction, action)
                .orderByDesc(InfraAuditLogDO::getOccurredAt);
        Page<InfraAuditLogDO> page = auditLogMapper.selectPage(
                new Page<>(pageParam.getPageNo(), pageParam.getPageSize()), wrapper);
        return new PageResult<>(page.getRecords(), page.getTotal());
    }
}
