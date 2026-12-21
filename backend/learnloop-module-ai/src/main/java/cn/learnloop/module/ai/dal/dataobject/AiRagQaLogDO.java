package cn.learnloop.module.ai.dal.dataobject;

import cn.learnloop.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("ai_rag_qa_log")
public class AiRagQaLogDO extends BaseDO {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long courseId;
    private Long userId;
    private String question;
    private String answer;
    private Boolean refused;
    private BigDecimal topScore;
    private String citedChunkIds;
    private String citationsJson;
    private Long latencyMs;
}
