package cn.learnloop.system.ai.qa.domain.vo;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
public class QaRetrievalTestVO {

    private String question;
    private String retrievalText;
    private String scopeType;
    private List<String> materialIds = new ArrayList<>();
    private String knowledgePointId;
    private Double threshold;
    private Double topSimilarity;
    private Long durationMs;
    private String status;
    private String refusalReason;
    private Boolean generationSkipped;
    private List<QaRetrievalCandidateVO> candidates = new ArrayList<>();
}
