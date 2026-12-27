package cn.learnloop.system.ai.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 全局模型运行控制单行表 {@code ai_runtime_control}。
 */
@Data
@TableName("ai_runtime_control")
public class AiRuntimeControl {

    @TableId(type = IdType.INPUT)
    private Long id;

    private Boolean globalDisabled;

    private LocalDateTime disabledAt;

    private Long disabledBy;

    private Integer version;

    private LocalDateTime updatedAt;
}
