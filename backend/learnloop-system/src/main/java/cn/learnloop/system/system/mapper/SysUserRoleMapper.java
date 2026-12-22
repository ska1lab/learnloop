package cn.learnloop.system.system.mapper;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 用户角色关联表 {@code sys_user_role} 专用 Mapper（无 BaseEntity，物理增删）。
 */
@Mapper
public interface SysUserRoleMapper {

    @Insert("""
            INSERT INTO sys_user_role (user_id, role_id)
            VALUES (#{userId}, #{roleId})
            ON CONFLICT (user_id, role_id) DO NOTHING
            """)
    int insertIgnore(@Param("userId") Long userId, @Param("roleId") Long roleId);

    @Delete("DELETE FROM sys_user_role WHERE user_id = #{userId} AND role_id = #{roleId}")
    int deleteRelation(@Param("userId") Long userId, @Param("roleId") Long roleId);
}
