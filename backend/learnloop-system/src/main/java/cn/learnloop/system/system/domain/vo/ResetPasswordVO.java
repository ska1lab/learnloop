package cn.learnloop.system.system.domain.vo;

/** 仅供本次成功响应交付，不在字符串表示中暴露凭据。 */
public record ResetPasswordVO(String id, String username, String temporaryPassword) {
    @Override
    public String toString() {
        return "ResetPasswordVO[id=" + id + ", temporaryPassword=[PROTECTED]]";
    }
}
