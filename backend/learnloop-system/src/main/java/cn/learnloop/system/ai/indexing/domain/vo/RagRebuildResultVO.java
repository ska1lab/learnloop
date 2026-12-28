package cn.learnloop.system.ai.indexing.domain.vo;

import java.util.List;

/**
 * 教师手动重建结果：返回本次新建任务 ID 与暂停/就绪状态。
 */
public record RagRebuildResultVO(
        String scope,
        String state,
        List<String> jobIds
) {
}
