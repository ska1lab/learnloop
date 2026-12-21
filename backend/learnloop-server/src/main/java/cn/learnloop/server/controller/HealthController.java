package cn.learnloop.server.controller;

import cn.learnloop.framework.common.pojo.CommonResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Map;

/**
 * 健康检查接口。
 */
@Tag(name = "系统健康检查")
@RestController
@RequestMapping("/api/health")
public class HealthController {

    @Operation(summary = "服务健康状态")
    @GetMapping
    public CommonResult<Map<String, Object>> health() {
        return CommonResult.success(Map.of(
                "status", "UP",
                "service", "learnloop-server",
                "timestamp", Instant.now().toString()
        ));
    }
}
