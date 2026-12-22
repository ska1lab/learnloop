package cn.learnloop.system.system.mapper;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 角色权限关联表 {@code sys_role_permission} 专用 Mapper。
 */
@Mapper
public interface SysRolePermissionMapper {

    @Insert("""
            INSERT INTO sys_role_permission (role_id, permission_id)
            VALUES (#{roleId}, #{permissionId})
            ON CONFLICT (role_id, permission_id) DO NOTHING
            """)
    int insertIgnore(@Param("roleId") Long roleId, @Param("permissionId") Long permissionId);

    @Delete("DELETE FROM sys_role_permission WHERE role_id = #{roleId} AND permission_id = #{permissionId}")
    int deleteRelation(@Param("roleId") Long roleId, @Param("permissionId") Long permissionId);
}
