package cn.learnloop.system.ai.service.model;

/**
 * 凭据加密/解密能力不可用（主密钥未配置或密文无法解开）。不携带任何敏感细节。
 */
public class AiCredentialUnavailableException extends RuntimeException {

    public AiCredentialUnavailableException() {
        super("AI credential protection unavailable");
    }
}
