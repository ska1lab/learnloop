package cn.learnloop.module.infra.controller;

import cn.learnloop.framework.common.pojo.CommonResult;
import cn.learnloop.framework.common.pojo.PageParam;
import cn.learnloop.framework.common.pojo.PageResult;
import cn.learnloop.module.infra.dal.dataobject.InfraAuditLogDO;
import cn.learnloop.module.infra.service.audit.AuditLogService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.Data;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.List;

@Tag(name = "审计日志管理")
@RestController
@RequestMapping("/api/infra/audit-logs")
public class InfraAuditLogController {

    private final AuditLogService auditLogService;

    public InfraAuditLogController(AuditLogService auditLogService) {
        this.auditLogService = auditLogService;
    }

    @Operation(summary = "分页查询审计日志")
    @GetMapping
    @PreAuthorize("@ss.hasPermission('infra:audit:query')")
    public CommonResult<PageResult<AuditLogRespVO>> page(@Valid PageParam pageParam,
                                                         @RequestParam(value = "result", required = false) String result,
                                                         @RequestParam(value = "action", required = false) String action) {
        PageResult<InfraAuditLogDO> page = auditLogService.page(pageParam, result, action);
        List<AuditLogRespVO> list = page.getList().stream().map(InfraAuditLogController::toResp).toList();
        return CommonResult.success(new PageResult<>(list, page.getTotal()));
    }

    private static AuditLogRespVO toResp(InfraAuditLogDO d) {
        AuditLogRespVO vo = new AuditLogRespVO();
        vo.setId(d.getId());
        vo.setUserId(d.getUserId());
        vo.setUsername(d.getUsername());
        vo.setAction(d.getAction());
        vo.setResource(d.getResource());
        vo.setCourseId(d.getCourseId());
        vo.setResult(d.getResult());
        vo.setDetail(d.getDetail());
        vo.setIp(d.getIp());
        vo.setOccurredAt(d.getOccurredAt());
        return vo;
    }

    @Data
    public static class AuditLogRespVO {
        private Long id;
        private Long userId;
        private String username;
        private String action;
        private String resource;
        private Long courseId;
        private String result;
        private String detail;
        private String ip;
        private LocalDateTime occurredAt;
    }
}
