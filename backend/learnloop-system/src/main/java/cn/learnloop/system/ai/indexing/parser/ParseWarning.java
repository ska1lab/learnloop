package cn.learnloop.system.ai.indexing.parser;

import java.util.Objects;

/**
 * 非致命解析告警。消息为固定安全说明，不携带原文。
 */
public record ParseWarning(ParseWarningCode code, String message) {

    public ParseWarning {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(message, "message");
    }
}
