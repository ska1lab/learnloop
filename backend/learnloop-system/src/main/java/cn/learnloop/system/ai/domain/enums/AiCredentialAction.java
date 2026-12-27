package cn.learnloop.system.ai.domain.enums;

/**
 * 凭据编辑显式动作。KEEP 沿用旧凭据明文语义但由凭据组件按新版本 AAD 重新加密（应用层不接触明文），REPLACE 加密新凭据，CLEAR 清除为免密本地目标。
 */
public enum AiCredentialAction {
    KEEP,
    REPLACE,
    CLEAR
}
