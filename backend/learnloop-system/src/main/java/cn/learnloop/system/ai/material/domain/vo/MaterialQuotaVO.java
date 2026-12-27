package cn.learnloop.system.ai.material.domain.vo;

/**
 * 课程资料配额用量与近上限提示（80% 起提示）。
 */
public record MaterialQuotaVO(
        Long quotaBytes,
        Long usedBytes,
        Long remainingBytes,
        boolean nearLimit
) {
}
