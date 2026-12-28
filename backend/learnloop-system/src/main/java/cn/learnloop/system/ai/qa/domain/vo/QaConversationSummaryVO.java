package cn.learnloop.system.ai.qa.domain.vo;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
public class QaConversationSummaryVO {

    private String id;
    private String title;
    private String scopeType;
    private String scopeKnowledgePointId;
    private List<String> materialIds = new ArrayList<>();
    private Integer turnCount;
    private String lastTurnAt;
    private String createTime;
    private String updateTime;
}
