package cn.learnloop.system.system.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 可分配系统角色视图对象（GET /api/web/system/roles）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RoleVO {

    private String id;
    private String roleCode;
    private String roleName;
    private String description;
}
