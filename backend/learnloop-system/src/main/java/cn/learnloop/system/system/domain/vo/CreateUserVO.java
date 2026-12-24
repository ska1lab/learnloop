package cn.learnloop.system.system.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * 管理员创建账号成功响应（一次性交付临时密码，仅在创建成功时返回）。
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateUserVO {

    private String id;
    private String username;
    private String temporaryPassword;

    @Override
    public String toString() {
        return "CreateUserVO{id='" + id + "', username='" + username + "', temporaryPassword='[PROTECTED]'}";
    }
}
