package cn.learnloop.system.ai.qa.domain.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 引用与证据联查行（引用详情与受保护占位共用，不包含任意 chunkId 入参）。
 */
@Data
public class QaCitationRow {

    private Long citationId;
    private Long turnId;
    private Integer citationNo;
    private Long evidenceId;
    private Long courseId;
    private Long conversationId;
    private Long materialId;
    private Long versionId;
    private Long chunkSetId;
    private Long chunkId;
    private Long spaceId;
    private String materialName;
    private Integer versionNo;
    private Integer chunkIndex;
    private Integer unitIndex;
    private String displayLocation;
    private String location;
    private String snippet;
    private LocalDateTime sourcePurgedAt;
}
