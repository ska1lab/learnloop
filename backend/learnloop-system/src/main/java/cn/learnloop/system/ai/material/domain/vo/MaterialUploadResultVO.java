package cn.learnloop.system.ai.material.domain.vo;

/**
 * 上传/替换成功响应：资料 ID 与本次创建的版本 ID（十进制字符串）。
 */
public record MaterialUploadResultVO(
        String materialId,
        String versionId
) {
}
