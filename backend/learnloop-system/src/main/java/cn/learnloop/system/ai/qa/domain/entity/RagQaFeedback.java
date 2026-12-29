package cn.learnloop.system.ai.qa.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 本人问答轮次反馈 {@code rag_qa_feedback}（每轮一条，可修改与撤回）。
 */
@Data
@TableName("rag_qa_feedback")
public class RagQaFeedback {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long courseId;

    private Long conversationId;

    private Long turnId;

    private Long userId;

    private String rating;

    private String reasonCode;

    private String comment;

    private Boolean withdrawn;

    private LocalDateTime withdrawnAt;

    private Integer version;

    private String creator;

    private LocalDateTime createTime;

    private String updater;

    private LocalDateTime updateTime;
}
