package cn.learnloop.system.ai.domain.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 模型类型：对话或向量化。
 */
@Getter
@AllArgsConstructor
public enum AiModelType {

    CHAT("CHAT"),
    EMBEDDING("EMBEDDING");

    private final String code;

    public static AiModelType fromCode(String code) {
        if (code == null) {
            return null;
        }
        for (AiModelType value : values()) {
            if (value.code.equals(code)) {
                return value;
            }
        }
        return null;
    }
}
