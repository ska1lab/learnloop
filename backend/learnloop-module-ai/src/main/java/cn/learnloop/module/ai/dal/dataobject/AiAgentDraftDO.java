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
@TableName("ai_agent_draft")
public class AiAgentDraftDO extends BaseDO {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long courseId;
    /** TeacherAgent / StudentAgent */
    private String agentType;
    /** TASK_DRAFT / EVALUATION_DRAFT / LEARNING_SUMMARY / PLAN_ADJUSTMENT */
    private String draftType;
    private Long ownerUserId;
    private Long targetRefId;
    private String title;
    private String draftPayload;
    private String finalPayload;
    private String citationsJson;
    /** DRAFT / CONFIRMED / MODIFIED / REJECTED */
    private String status;
    private Long confirmedBy;
    private LocalDateTime confirmedAt;
}
