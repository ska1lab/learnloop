package cn.learnloop.system.ai.material.domain.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 资料列表联表查询行（资料 + 当前版本 + 当前原件）。
 */
@Data
public class MaterialListRow {

    private Long id;
    private Long courseId;
    private String name;
    private String description;
    private String category;
    private String visibility;
    private Long currentVersionId;
    private Integer version;
    private Boolean deleted;
    private LocalDateTime deletedAt;
    private LocalDateTime purgedAt;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    private Long versionId;
    private Integer versionNo;
    private String originalFileName;
    private String fileFormat;
    private Long sizeBytes;
    private String indexStatus;
    private String hiddenContentStatus;
    private Long hiddenConfirmedBy;
    private LocalDateTime hiddenConfirmedAt;
    private String failureCode;
    private String failureReason;
}
