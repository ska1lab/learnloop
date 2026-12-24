package cn.learnloop.system.system.domain.vo;

import lombok.Data;

/**
 * 批量角色编码查询内部行投影。
 */
@Data
public class UserRoleCodeRow {

    private Long userId;
    private String roleCode;
}
