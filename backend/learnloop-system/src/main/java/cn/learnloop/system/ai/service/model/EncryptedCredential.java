package cn.learnloop.system.ai.service.model;

/**
 * 加密后的模型凭据落库载荷（仅密文、nonce、密钥版本与掩码）。
 */
public record EncryptedCredential(String ciphertext,
                                  String nonce,
                                  String keyVersion,
                                  String mask) {
}
