package cn.learnloop.system.ai.qa.domain.entity;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class RagQaCitation {

    private Long id;
    private Long turnId;
    private Long evidenceId;
    private Integer citationNo;
    private LocalDateTime createTime;
}
