package cn.learnloop.system.ai.qa.domain.vo;

import lombok.Data;

@Data
public class QaChunkExcerptVO {

    private Integer chunkIndex;
    private Integer unitIndex;
    private String displayLocation;
    private Object location;
    private String snippet;
}
