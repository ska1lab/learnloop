package cn.learnloop.module.ai.dal.dataobject;

import cn.learnloop.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("ai_agent_run_log")
public class AiAgentRunLogDO extends BaseDO {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long courseId;
    private Long userId;
    private String agentType;
    private String toolName;
    private String inputSummary;
    /** SUCCESS / DENIED / FAILED */
    private String resultStatus;
    private String detail;
    private LocalDateTime occurredAt;
}
