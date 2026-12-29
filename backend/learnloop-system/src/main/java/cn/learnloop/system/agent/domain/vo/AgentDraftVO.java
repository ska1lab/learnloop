package cn.learnloop.system.agent.domain.vo;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 助手任务草案预览与依据。
 */
@Data
public class AgentDraftVO {

    private String id;

    private String courseId;

    private String scene;

    private String status;

    private String pointId;

    private String pointName;

    private String pointFullPath;

    private String requirement;

    private String originalTitle;

    private String originalInstructions;

    private String finalTitle;

    private String finalInstructions;

    private Boolean modified;

    private List<AgentEvidenceVO> evidence = new ArrayList<>();

    private String expiresAt;

    private String createTime;

    private String decidedAt;

    private String invalidatedReason;

    private String taskId;

    private String audience;

    private String impact;
}
