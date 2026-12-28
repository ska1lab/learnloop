package cn.learnloop.system.ai.indexing.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 受影响资料版本键（向量空间切换内部使用）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class IndexVersionKey {

    private Long courseId;
    private Long materialId;
    private Long versionId;
}
